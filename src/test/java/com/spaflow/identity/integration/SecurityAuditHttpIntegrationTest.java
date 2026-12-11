package com.spaflow.identity.integration;

import com.spaflow.identity.application.exception.InvalidCredentialsException;
import com.spaflow.identity.application.exception.SecurityAuditPersistenceException;
import com.spaflow.identity.application.port.out.*;
import com.spaflow.identity.application.usecase.SecurityAuditOutboxWorker;
import com.spaflow.identity.domain.model.*;
import com.spaflow.shared.support.TestJwtKeys;
import com.spaflow.tenant.application.port.out.TenantRepositoryPort;
import com.spaflow.tenant.domain.model.Tenant;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.ObjectMapper;

import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spaflow.security.audit.outbox.scheduler-enabled=false",
        "spaflow.public-booking.verification.outbox.enabled=false"
})
@AutoConfigureMockMvc
@Testcontainers
@DirtiesContext(
        classMode = DirtiesContext.ClassMode.AFTER_CLASS
)
class SecurityAuditHttpIntegrationTest {

    private static final String AUTH = "/api/v1/auth";

    private static final String REFRESH_COOKIE = "spaflow_refresh";

    private static final AtomicInteger FIXTURE_IP_SEQUENCE = new AtomicInteger(0);

    @Container
    static PostgreSQLContainer<?> postgres =
            new PostgreSQLContainer<>("postgres:17")
                    .withDatabaseName("spaflow_test")
                    .withUsername("spaflow_test")
                    .withPassword("spaflow_test");

    @DynamicPropertySource
    static void databaseProperties(
            DynamicPropertyRegistry registry
    ) {

        registry.add(
                "spring.datasource.url",
                postgres::getJdbcUrl
        );

        registry.add(
                "spring.datasource.username",
                postgres::getUsername
        );

        registry.add(
                "spring.datasource.password",
                postgres::getPassword
        );

        TestJwtKeys.register(registry);
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepositoryPort userRepository;

    @Autowired
    private TenantRepositoryPort tenantRepository;

    @Autowired
    private TenantMembershipRepositoryPort membershipRepository;

    @Autowired
    private PasswordHasherPort passwordHasher;

    @Autowired
    private RefreshTokenGeneratorPort tokenGenerator;

    @Autowired
    private RefreshSessionPolicy sessionPolicy;

    @Autowired
    private Clock clock;

    @Autowired
    private SecurityAuditOutboxWorker outboxWorker;

    @MockitoSpyBean
    private AccessTokenPort accessTokenPort;

    @BeforeEach
    void cleanSecurityAuditOutbox() {

        jdbc.update("DELETE FROM security_audit_outbox");
    }

    // ==========================================
    // AUD01 - LOGIN VÁLIDO
    // ==========================================

    @Test
    void shouldPersistSuccessfulLoginAudit() throws Exception {

        Fixture fixture = createFixture();

        login(fixture, fixture.password(), 200);

        assertEvent(
                fixture,
                SecurityAuditEventType.LOGIN_SUCCESS,
                SecurityAuditOutcome.SUCCESS,
                1
        );

        assertEquals(1L, familyCount(fixture));
        assertEquals(1L, sessionCount(fixture));
    }

    // ==========================================
    // AUD02 - LOGIN INVÁLIDO
    // ==========================================

    @Test
    void shouldPersistFailedLoginWithoutCreatingSession()
            throws Exception {

        Fixture fixture = createFixture();

        MvcResult result = login(
                fixture,
                "SenhaIncorreta123!",
                401
        );

        assertInstanceOf(
                InvalidCredentialsException.class,
                result.getResolvedException()
        );

        assertAnonymousEvent(
                fixture,
                SecurityAuditEventType.LOGIN_FAILURE
        );

        assertEquals(0L, familyCount(fixture));
        assertEquals(0L, sessionCount(fixture));
    }

    // ==========================================
    // AUD03 - REFRESH VÁLIDO
    // ==========================================

    @Test
    void shouldPersistSuccessfulRefreshAudit()
            throws Exception {

        Fixture fixture = createFixture();

        Cookie original = loginCookie(fixture);

        MvcResult result = refresh(
                fixture,
                original,
                200
        );

        Cookie replacement = result.getResponse()
                .getCookie(REFRESH_COOKIE);

        assertNotNull(replacement);

        assertTrue(
                !original.getValue()
                        .equals(replacement.getValue()),
                "O refresh token deve ser rotacionado."
        );

        assertEvent(
                fixture,
                SecurityAuditEventType.REFRESH_SUCCESS,
                SecurityAuditOutcome.SUCCESS,
                1
        );

        UUID familyId = familyId(original);

        assertEquals(familyId, familyId(replacement));
        assertEquals(2L, sessionCount(fixture));
        assertEquals(1L, unrevokedSessions(familyId));

        assertEquals(
                Boolean.TRUE,
                jdbc.queryForObject(
                        """
                                SELECT old.revoked_at IS NOT NULL
                                   AND old.replaced_by_session_id = new.id
                                FROM refresh_sessions old
                                JOIN refresh_sessions new
                                  ON new.token_hash = ?
                                WHERE old.token_hash = ?
                                """,
                        Boolean.class,
                        tokenGenerator.hash(replacement.getValue()),
                        tokenGenerator.hash(original.getValue())
                )
        );
    }

    // ==========================================
    // AUD04 - REFRESH DESCONHECIDO
    // ==========================================

    @Test
    void shouldPersistAnonymousRefreshFailure()
            throws Exception {

        Fixture fixture = createFixture();

        Cookie unknown = new Cookie(
                REFRESH_COOKIE,
                tokenGenerator.generate()
        );

        refresh(fixture, unknown, 401);

        assertAnonymousEvent(
                fixture,
                SecurityAuditEventType.REFRESH_FAILURE
        );

        assertEquals(0L, familyCount(fixture));
        assertEquals(0L, sessionCount(fixture));
    }

    // ==========================================
    // AUD05 - REUTILIZAÇÃO DO REFRESH ‘TOKEN’
    // ==========================================

    @Test
    void shouldPersistReuseDetectionAndFamilyRevocation() throws Exception {

        Fixture fixture = createFixture();

        Cookie original = loginCookie(fixture);

        UUID familyId = familyId(original);

        Cookie replacement = refresh(
                fixture,
                original,
                200
        ).getResponse().getCookie(REFRESH_COOKIE);

        assertNotNull(replacement);

        refresh(fixture, original, 401);

        assertEquals(
                "REUSE_DETECTED",
                revocationReason(familyId)
        );

        assertEquals(0L, unrevokedSessions(familyId));

        // A revogação já foi confirmada, mas a auditoria
        // definitiva ainda não foi processada.

        assertEvent(
                fixture,
                SecurityAuditEventType.REFRESH_REUSE_DETECTED,
                SecurityAuditOutcome.FAILURE,
                0
        );

        assertEvent(
                fixture,
                SecurityAuditEventType.SESSION_FAMILY_REVOKED,
                SecurityAuditOutcome.SUCCESS,
                0
        );

        // O ‘token’ substituto também deve ser rejeitado.

        refresh(fixture, replacement, 401);

        // Processar a auditoria de forma controlada.

        processDueOutbox();

        assertEvent(
                fixture,
                SecurityAuditEventType.REFRESH_REUSE_DETECTED,
                SecurityAuditOutcome.FAILURE,
                1
        );

        assertEvent(
                fixture,
                SecurityAuditEventType.SESSION_FAMILY_REVOKED,
                SecurityAuditOutcome.SUCCESS,
                1
        );

        // Uma nova execução não pode duplicar eventos.

        outboxWorker.process();

        assertEvent(
                fixture,
                SecurityAuditEventType.REFRESH_REUSE_DETECTED,
                SecurityAuditOutcome.FAILURE,
                1
        );

        assertEvent(
                fixture,
                SecurityAuditEventType.SESSION_FAMILY_REVOKED,
                SecurityAuditOutcome.SUCCESS,
                1
        );
    }

    // ==========================================
    // AUD06 - SESSÃO EXPIRADA
    // ==========================================

    @Test
    void shouldAuditExpiredRefreshSession()
            throws Exception {

        Fixture fixture = createFixture();

        Cookie cookie = loginCookie(fixture);

        UUID familyId = familyId(cookie);

        Instant now = clock.instant();

        moveSessionDates(
                familyId,
                now.minusSeconds(120),
                now.minusSeconds(60)
        );

        refresh(fixture, cookie, 401);

        assertEvent(
                fixture,
                SecurityAuditEventType.REFRESH_SESSION_EXPIRED,
                SecurityAuditOutcome.FAILURE,
                1
        );

        assertEquals(1L, sessionCount(fixture));

        assertNull(revocationReason(familyId));
    }

    // ==========================================
    // AUD07 - FAMÍLIA EXPIRADA
    // ==========================================

    @Test
    void shouldAuditAbsoluteFamilyExpiration()
            throws Exception {

        Fixture fixture = createFixture();

        Cookie cookie = loginCookie(fixture);

        UUID familyId = familyId(cookie);

        Instant now = clock.instant();

        Instant familyCreatedAt = now
                .minus(sessionPolicy.maximumFamilyTtl())
                .minusSeconds(60);

        moveSessionDates(
                familyId,
                familyCreatedAt,
                familyCreatedAt.plus(
                        sessionPolicy.refreshTokenTtl()
                )
        );

        refresh(fixture, cookie, 401);

        assertEvent(
                fixture,
                SecurityAuditEventType.REFRESH_FAMILY_EXPIRED,
                SecurityAuditOutcome.FAILURE,
                1
        );

        assertEvent(
                fixture,
                SecurityAuditEventType.REFRESH_SESSION_EXPIRED,
                SecurityAuditOutcome.FAILURE,
                0
        );

        assertEquals(1L, sessionCount(fixture));
    }

    // ==========================================
    // AUD08 - LOGOUT VÁLIDO
    // ==========================================

    @Test
    void shouldAuditEffectiveLogout()
            throws Exception {

        Fixture fixture = createFixture();

        Cookie cookie = loginCookie(fixture);

        UUID familyId = familyId(cookie);

        logout(fixture, cookie);

        // A revogação deve estar persistida imediatamente.

        assertEquals(
                "LOGOUT",
                revocationReason(familyId)
        );

        assertEquals(
                0L,
                unrevokedSessions(familyId)
        );

        // A auditoria definitiva ainda não foi entregue.

        assertEvent(
                fixture,
                SecurityAuditEventType.LOGOUT_SUCCESS,
                SecurityAuditOutcome.SUCCESS,
                0
        );

        assertEvent(
                fixture,
                SecurityAuditEventType.SESSION_FAMILY_REVOKED,
                SecurityAuditOutcome.SUCCESS,
                0
        );

        processDueOutbox();

        assertEvent(
                fixture,
                SecurityAuditEventType.LOGOUT_SUCCESS,
                SecurityAuditOutcome.SUCCESS,
                1
        );

        assertEvent(
                fixture,
                SecurityAuditEventType.SESSION_FAMILY_REVOKED,
                SecurityAuditOutcome.SUCCESS,
                1
        );
    }

    @Test
    void shouldNotDuplicateLogoutAudit()
            throws Exception {

        Fixture fixture = createFixture();

        Cookie cookie = loginCookie(fixture);

        UUID familyId = familyId(cookie);

        // Primeiro logout.
        logout(fixture, cookie);

        OffsetDateTime revokedAt = jdbc.queryForObject(
                """
                        SELECT revoked_at
                        FROM refresh_session_families
                        WHERE id = ?
                        """,
                OffsetDateTime.class,
                familyId
        );

        assertNotNull(revokedAt);

        assertEquals(
                "LOGOUT",
                revocationReason(familyId)
        );

        assertEquals(0L, unrevokedSessions(familyId));

        // Segundo logout, antes do processamento da outbox.
        logout(fixture, cookie);

        assertEvent(
                fixture,
                SecurityAuditEventType.LOGOUT_SUCCESS,
                SecurityAuditOutcome.SUCCESS,
                0
        );

        assertEvent(
                fixture,
                SecurityAuditEventType.SESSION_FAMILY_REVOKED,
                SecurityAuditOutcome.SUCCESS,
                0
        );

        // Processamento dos eventos pendentes.
        outboxWorker.process();

        assertEvent(
                fixture,
                SecurityAuditEventType.LOGOUT_SUCCESS,
                SecurityAuditOutcome.SUCCESS,
                1
        );

        assertEvent(
                fixture,
                SecurityAuditEventType.SESSION_FAMILY_REVOKED,
                SecurityAuditOutcome.SUCCESS,
                1
        );

        // Terceiro logout, após o processamento da outbox.
        logout(fixture, cookie);

        // Nova execução não deve duplicar os eventos.
        processDueOutbox();

        assertEvent(
                fixture,
                SecurityAuditEventType.LOGOUT_SUCCESS,
                SecurityAuditOutcome.SUCCESS,
                1
        );

        assertEvent(
                fixture,
                SecurityAuditEventType.SESSION_FAMILY_REVOKED,
                SecurityAuditOutcome.SUCCESS,
                1
        );

        // A data original de revogação deve ser preservada.
        assertEquals(
                revokedAt,
                jdbc.queryForObject(
                        """
                                SELECT revoked_at
                                FROM refresh_session_families
                                WHERE id = ?
                                """,
                        OffsetDateTime.class,
                        familyId
                )
        );

        assertEquals(
                "LOGOUT",
                revocationReason(familyId)
        );

        assertEquals(0L, unrevokedSessions(familyId));
    }

    // ==========================================
    // AUD10 - FALHA NA EMISSÃO DO JWT
    // ==========================================

    @Test
    void shouldRollbackLoginWhenJwtIssuanceFails()
            throws Exception {

        Fixture fixture = createFixture();

        doThrow(
                new IllegalStateException(
                        "Falha simulada na emissão do JWT"
                )
        ).when(accessTokenPort).issue(any());

        assertInfrastructureFailure(
                loginRequest(
                        fixture,
                        fixture.password()
                )
        );

        assertEquals(0L, familyCount(fixture));
        assertEquals(0L, sessionCount(fixture));
        assertEquals(0L, auditCount(fixture));
    }

    // ==========================================
    // AUD11 - FALHA NA PERSISTÊNCIA DA AUDITORIA
    // ==========================================

    // ==========================================
    // AUD11 - LOGOUT RESILIENTE À FALHA DE AUDITORIA
    // ==========================================

    @Test
    void shouldRevokeSessionEvenWhenFinalAuditPersistenceFails() throws Exception {

        Fixture fixture = createFixture();

        Cookie cookie = loginCookie(fixture);

        UUID familyId = familyId(cookie);

        long previousAuditCount = auditCount(fixture);

        rejectLogoutAuditForTenant(fixture.tenantId());

        try {

            // O logout deve funcionar mesmo com a tabela
            // definitiva de auditoria rejeitando os eventos.

            logout(fixture, cookie);

            assertEquals(
                    "LOGOUT",
                    revocationReason(familyId)
            );

            assertEquals(
                    0L,
                    unrevokedSessions(familyId)
            );

            // Os eventos precisam de estar duravelmente
            // registrados antes do processamento.

            assertLogoutOutbox(
                    fixture,
                    "PENDING",
                    0,
                    null
            );

            assertLogoutAudit(fixture, 0);

            assertEquals(
                    previousAuditCount,
                    auditCount(fixture)
            );

            // O worker encontrará uma falha SQL real.

            processDueOutbox();

            assertLogoutOutbox(
                    fixture,
                    "RETRY",
                    1,
                    "AUDIT_PERSISTENCE_FAILURE"
            );

            assertLogoutAudit(fixture, 0);

            // A falha na entrega não pode desfazer
            // uma revogação anteriormente confirmada.

            assertEquals(
                    "LOGOUT",
                    revocationReason(familyId)
            );

            assertEquals(
                    0L,
                    unrevokedSessions(familyId)
            );

            // O refresh ‘token’ revogado deve ser rejeitado.

            refresh(fixture, cookie, 401);

        } finally {

            removeLogoutAuditRejection();
        }
    }

    // ==========================================
    // AUD12 - METADADOS HTTP E CREDENCIAIS
    // ==========================================

    @Test
    void shouldPersistSafeHttpMetadata()
            throws Exception {

        Fixture fixture = createFixture();

        MvcResult result = mockMvc.perform(
                        loginRequest(
                                fixture,
                                fixture.password()
                        ).header(
                                "X-Forwarded-For",
                                "198.51.100.99"
                        )
                )
                .andExpect(status().isOk())
                .andReturn();

        Cookie cookie = result.getResponse()
                .getCookie(REFRESH_COOKIE);

        assertNotNull(cookie);

        String accessToken = objectMapper.readTree(
                result.getResponse().getContentAsString()
        ).get("accessToken").stringValue();

        Map<String, Object> event = jdbc.queryForMap(
                """
                        SELECT
                            user_id,
                            tenant_id,
                            event_type,
                            outcome,
                            host(ip_address) AS ip,
                            user_agent,
                            created_at
                        FROM security_audit_events
                        WHERE user_id = ?
                          AND tenant_id = ?
                          AND event_type = 'LOGIN_SUCCESS'
                        """,
                fixture.userId(),
                fixture.tenantId()
        );

        assertEquals(fixture.userId(), event.get("user_id"));
        assertEquals(fixture.tenantId(), event.get("tenant_id"));
        assertEquals(fixture.ip(), event.get("ip"));
        assertEquals(fixture.userAgent(), event.get("user_agent"));
        assertEquals("SUCCESS", event.get("outcome"));
        assertNotNull(event.get("created_at"));

        assertNotEquals(
                "198.51.100.99",
                event.get("ip"),
                "O header X-Forwarded-For não deve substituir o IP confiável."
        );

        String serializedAudit = jdbc.queryForObject(
                """
                        SELECT row_to_json(a)::text
                        FROM security_audit_events a
                        WHERE user_id = ?
                          AND tenant_id = ?
                          AND event_type = 'LOGIN_SUCCESS'
                        """,
                String.class,
                fixture.userId(),
                fixture.tenantId()
        );

        assertNotNull(serializedAudit);

        for (String secret : List.of(
                fixture.password(),
                fixture.email(),
                cookie.getValue(),
                tokenGenerator.hash(cookie.getValue()),
                accessToken
        )) {

            assertFalse(
                    serializedAudit.contains(secret),
                    "O evento contém informação sensível."
            );
        }
    }

    // ==========================================
    // AUD13 - RECUPERAÇÃO DA AUDITORIA
    // ==========================================

    @Test
    void shouldRecoverLogoutAuditWithoutDuplicatingEvents()
            throws Exception {

        Fixture fixture = createFixture();

        Cookie cookie = loginCookie(fixture);

        UUID familyId = familyId(cookie);

        rejectLogoutAuditForTenant(fixture.tenantId());

        try {

            logout(fixture, cookie);

            assertLogoutOutbox(
                    fixture,
                    "PENDING",
                    0,
                    null
            );

            processDueOutbox();

            assertLogoutOutbox(
                    fixture,
                    "RETRY",
                    1,
                    "AUDIT_PERSISTENCE_FAILURE"
            );

            assertLogoutAudit(fixture, 0);

        } finally {

            removeLogoutAuditRejection();
        }

        // Simula o término do intervalo de backoff.

        makeOutboxDue(fixture);

        processDueOutbox();

        assertLogoutOutbox(
                fixture,
                "PROCESSED",
                2,
                null
        );

        assertLogoutAudit(fixture, 1);

        // Valida a identidade e os dados originais
        // dos dois eventos entregues.

        assertEquals(
                2L,
                count("""
                                SELECT COUNT(*)
                                FROM security_audit_outbox o
                                JOIN security_audit_events a
                                  ON a.id = o.id
                                WHERE o.user_id = ?
                                  AND o.tenant_id = ?
                                  AND o.status = 'PROCESSED'
                                  AND o.processed_at IS NOT NULL
                                  AND o.next_attempt_at IS NULL
                                  AND a.user_id = o.user_id
                                  AND a.tenant_id = o.tenant_id
                                  AND a.event_type = o.event_type
                                  AND a.outcome = o.outcome
                                  AND a.ip_address
                                      IS NOT DISTINCT FROM o.ip_address
                                  AND a.user_agent
                                      IS NOT DISTINCT FROM o.user_agent
                                  AND a.created_at = o.occurred_at
                                """,
                        fixture.userId(),
                        fixture.tenantId()
                )
        );

        // Novas execuções não podem duplicar eventos.

        processDueOutbox();

        logout(fixture, cookie);

        processDueOutbox();

        assertLogoutOutbox(
                fixture,
                "PROCESSED",
                2,
                null
        );

        assertLogoutAudit(fixture, 1);

        assertEquals(
                "LOGOUT",
                revocationReason(familyId)
        );

        assertEquals(
                0L,
                unrevokedSessions(familyId)
        );
    }

    // ==========================================
    // AUD14 - FALHA NO ENFILEIRAMENTO
    // ==========================================

    @Test
    void shouldRollbackRevocationWhenOutboxEnqueueFails()
            throws Exception {

        Fixture fixture = createFixture();

        Cookie cookie = loginCookie(fixture);

        UUID familyId = familyId(cookie);

        long previousAuditCount = auditCount(fixture);

        rejectOutboxForTenant(fixture.tenantId());

        try {

            MvcResult result = mockMvc.perform(
                            withRealCsrf(
                                    request("/logout", fixture)
                                            .cookie(cookie)
                            )
                    )
                    .andExpect(status().isInternalServerError())
                    .andReturn();

            Exception resolvedException =
                    result.getResolvedException();

            assertInstanceOf(
                    SecurityAuditPersistenceException.class,
                    resolvedException
            );

            Throwable cause = resolvedException;

            SQLException sqlException = null;

            while (cause != null) {

                if (cause instanceof SQLException sql) {

                    sqlException = sql;
                    break;
                }

                cause = cause.getCause();
            }

            assertNotNull(
                    sqlException,
                    "Era esperada uma falha real do PostgreSQL."
            );

            assertEquals(
                    "23514",
                    sqlException.getSQLState()
            );

            assertTrue(
                    sqlException.getMessage()
                            .contains("ck_test_reject_outbox")
            );

            var response = objectMapper.readTree(
                    result.getResponse().getContentAsString()
            );

            assertEquals(
                    500,
                    response.get("status").intValue()
            );

            assertEquals(
                    "Não foi possível concluir a operação.",
                    response.get("detail").stringValue()
            );

            assertEquals(
                    "no-store",
                    result.getResponse()
                            .getHeader(HttpHeaders.CACHE_CONTROL)
            );

            String responseBody =
                    result.getResponse().getContentAsString();

            assertFalse(
                    responseBody.contains(
                            "ck_test_reject_outbox"
                    )
            );

            assertFalse(
                    responseBody.contains(cookie.getValue())
            );

            assertFalse(
                    responseBody.contains("23514")
            );

            // A transação inteira deve ser desfeita.

            assertNull(
                    revocationReason(familyId)
            );

            assertEquals(
                    1L,
                    unrevokedSessions(familyId)
            );

            assertEquals(
                    0L,
                    outboxCount(fixture)
            );

            assertEquals(
                    previousAuditCount,
                    auditCount(fixture)
            );

            assertLogoutAudit(fixture, 0);

        } finally {

            removeOutboxRejection();
        }

        // Após a recuperação, o mesmo logout
        // deve ser executado normalmente.

        logout(fixture, cookie);

        assertEquals(
                "LOGOUT",
                revocationReason(familyId)
        );

        assertEquals(
                0L,
                unrevokedSessions(familyId)
        );

        assertLogoutOutbox(
                fixture,
                "PENDING",
                0,
                null
        );

        processDueOutbox();

        assertLogoutOutbox(
                fixture,
                "PROCESSED",
                1,
                null
        );

        assertLogoutAudit(fixture, 1);
    }

    // ==========================================
    // AUD15 - ISOLAMENTO ENTRE TENANTS
    // ==========================================

    @Test
    void shouldIsolateAuditDeliveryFailureBetweenTenants()
            throws Exception {

        Fixture tenantA = createFixture();

        Fixture tenantB = createFixture();

        assertNotEquals(
                tenantA.tenantId(),
                tenantB.tenantId()
        );

        Cookie cookieA = loginCookie(tenantA);

        Cookie cookieB = loginCookie(tenantB);

        UUID familyA = familyId(cookieA);

        UUID familyB = familyId(cookieB);

        rejectLogoutAuditForTenant(
                tenantA.tenantId()
        );

        try {

            logout(tenantA, cookieA);

            logout(tenantB, cookieB);

            assertEquals(
                    "LOGOUT",
                    revocationReason(familyA)
            );

            assertEquals(
                    "LOGOUT",
                    revocationReason(familyB)
            );

            assertEquals(
                    0L,
                    unrevokedSessions(familyA)
            );

            assertEquals(
                    0L,
                    unrevokedSessions(familyB)
            );

            assertLogoutOutbox(
                    tenantA,
                    "PENDING",
                    0,
                    null
            );

            assertLogoutOutbox(
                    tenantB,
                    "PENDING",
                    0,
                    null
            );

            processDueOutbox();

            // Tenant A: falha isolada.

            assertLogoutOutbox(
                    tenantA,
                    "RETRY",
                    1,
                    "AUDIT_PERSISTENCE_FAILURE"
            );

            assertLogoutAudit(tenantA, 0);

            // Tenant B: processamento normal.

            assertLogoutOutbox(
                    tenantB,
                    "PROCESSED",
                    1,
                    null
            );

            assertLogoutAudit(tenantB, 1);

            refresh(tenantA, cookieA, 401);

            refresh(tenantB, cookieB, 401);

        } finally {

            removeLogoutAuditRejection();
        }

        // Recuperação exclusiva dos eventos do tenant A.

        makeOutboxDue(tenantA);

        processDueOutbox();

        assertLogoutOutbox(
                tenantA,
                "PROCESSED",
                2,
                null
        );

        assertLogoutAudit(tenantA, 1);

        // Os eventos do tenant B não podem ser
        // reprocessados durante a recuperação do tenant A.

        assertLogoutOutbox(
                tenantB,
                "PROCESSED",
                1,
                null
        );

        assertLogoutAudit(tenantB, 1);

        assertEquals(
                4L,
                count("""
                                SELECT COUNT(*)
                                FROM security_audit_outbox o
                                JOIN security_audit_events a
                                  ON a.id = o.id
                                WHERE o.tenant_id IN (?, ?)
                                  AND o.tenant_id = a.tenant_id
                                  AND o.user_id = a.user_id
                                  AND o.status = 'PROCESSED'
                                """,
                        tenantA.tenantId(),
                        tenantB.tenantId()
                )
        );
    }

    // ==========================================
    // REQUISIÇÕES HTTP
    // ==========================================

    private MockHttpServletRequestBuilder request(
            String path,
            Fixture fixture
    ) {

        return post(AUTH + path)
                .header(
                        HttpHeaders.USER_AGENT,
                        fixture.userAgent()
                )
                .with(request -> {

                    request.setRemoteAddr(fixture.ip());

                    return request;
                });
    }

    private MockHttpServletRequestBuilder loginRequest(
            Fixture fixture,
            String password
    ) throws Exception {

        String body = objectMapper.writeValueAsString(
                Map.of(
                        "email", fixture.email(),
                        "password", password,
                        "tenantId", fixture.tenantId()
                )
        );

        return withRealCsrf(
                request("/login", fixture)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body)
        );
    }

    private MvcResult login(
            Fixture fixture,
            String password,
            int expectedStatus
    ) throws Exception {

        return mockMvc.perform(
                        loginRequest(fixture, password)
                )
                .andExpect(status().is(expectedStatus))
                .andReturn();
    }

    private Cookie loginCookie(
            Fixture fixture
    ) throws Exception {

        Cookie cookie = login(
                fixture,
                fixture.password(),
                200
        ).getResponse().getCookie(REFRESH_COOKIE);

        assertNotNull(cookie);

        return cookie;
    }

    private MvcResult refresh(
            Fixture fixture,
            Cookie cookie,
            int expectedStatus
    ) throws Exception {

        return mockMvc.perform(
                        withRealCsrf(
                                request("/refresh", fixture)
                                        .cookie(cookie)
                        )
                )
                .andExpect(status().is(expectedStatus))
                .andReturn();
    }

    private void logout(
            Fixture fixture,
            Cookie cookie
    ) throws Exception {

        mockMvc.perform(
                        withRealCsrf(
                                request("/logout", fixture)
                                        .cookie(cookie)
                        )
                )
                .andExpect(status().isNoContent());
    }

    private MockHttpServletRequestBuilder withRealCsrf(
            MockHttpServletRequestBuilder request
    ) throws Exception {

        MvcResult result = mockMvc.perform(
                        get(AUTH + "/csrf")
                )
                .andExpect(status().isOk())
                .andExpect(cookie().exists("XSRF-TOKEN"))
                .andReturn();

        var body = objectMapper.readTree(
                result.getResponse().getContentAsString()
        );

        Cookie csrfCookie = result.getResponse()
                .getCookie("XSRF-TOKEN");

        assertNotNull(csrfCookie);

        return request
                .cookie(csrfCookie)
                .header(
                        body.get("headerName").stringValue(),
                        body.get("token").stringValue()
                );
    }

    // ==========================================
    // FIXTURE
    // ==========================================

    private Fixture createFixture() {

        Tenant tenant = Tenant.create(
                "Spa Auditoria",
                "spa-audit-" + UUID.randomUUID(),
                "America/Sao_Paulo"
        );

        tenantRepository.save(tenant);

        String password = "SenhaForte123!";

        Instant now = clock.instant();

        User user = new User(
                UUID.randomUUID(),
                "audit-" + UUID.randomUUID() + "@spaflow.test",
                passwordHasher.hash(password),
                "Usuário de Auditoria",
                UserStatus.ACTIVE,
                now,
                now,
                now
        );

        userRepository.save(user);

        membershipRepository.save(
                TenantMembership.create(
                        tenant.getId(),
                        user.id(),
                        TenantRole.TENANT_OWNER
                )
        );

        return new Fixture(
                tenant.getId(),
                user.id(),
                user.email(),
                password,
                "SpaFlow-Audit-Test/" + UUID.randomUUID(),
                nextFixtureIp()
        );
    }

    // ==========================================
    // VERIFICAÇÕES NO POSTGRESQL
    // ==========================================

    private void assertEvent(
            Fixture fixture,
            SecurityAuditEventType type,
            SecurityAuditOutcome outcome,
            long expected
    ) {

        assertEquals(
                expected,
                count(
                        """
                                SELECT COUNT(*)
                                FROM security_audit_events
                                WHERE user_id = ?
                                  AND tenant_id = ?
                                  AND event_type = ?
                                  AND outcome = ?
                                  AND user_agent = ?
                                """,
                        fixture.userId(),
                        fixture.tenantId(),
                        type.name(),
                        outcome.name(),
                        fixture.userAgent()
                )
        );
    }

    private void assertAnonymousEvent(
            Fixture fixture,
            SecurityAuditEventType type
    ) {

        assertEquals(
                1L,
                count(
                        """
                                SELECT COUNT(*)
                                FROM security_audit_events
                                WHERE user_id IS NULL
                                  AND tenant_id IS NULL
                                  AND event_type = ?
                                  AND outcome = 'FAILURE'
                                  AND user_agent = ?
                                """,
                        type.name(),
                        fixture.userAgent()
                )
        );

        assertEquals(1L, auditCount(fixture));
    }

    private long familyCount(Fixture fixture) {

        return count(
                """
                        SELECT COUNT(*)
                        FROM refresh_session_families
                        WHERE user_id = ?
                          AND tenant_id = ?
                        """,
                fixture.userId(),
                fixture.tenantId()
        );
    }

    private long sessionCount(Fixture fixture) {

        return count(
                """
                        SELECT COUNT(*)
                        FROM refresh_sessions
                        WHERE user_id = ?
                          AND tenant_id = ?
                        """,
                fixture.userId(),
                fixture.tenantId()
        );
    }

    private long auditCount(Fixture fixture) {

        return count(
                """
                        SELECT COUNT(*)
                        FROM security_audit_events
                        WHERE user_agent = ?
                           OR (user_id = ? AND tenant_id = ?)
                        """,
                fixture.userAgent(),
                fixture.userId(),
                fixture.tenantId()
        );
    }

    private UUID familyId(Cookie cookie) {

        return jdbc.queryForObject(
                """
                        SELECT family_id
                        FROM refresh_sessions
                        WHERE token_hash = ?
                        """,
                UUID.class,
                tokenGenerator.hash(cookie.getValue())
        );
    }

    private long unrevokedSessions(UUID familyId) {

        return count(
                """
                        SELECT COUNT(*)
                        FROM refresh_sessions
                        WHERE family_id = ?
                          AND revoked_at IS NULL
                        """,
                familyId
        );
    }

    private String revocationReason(UUID familyId) {

        return jdbc.queryForObject(
                """
                        SELECT revocation_reason
                        FROM refresh_session_families
                        WHERE id = ?
                        """,
                String.class,
                familyId
        );
    }

    private long count(
            String sql,
            Object... arguments
    ) {

        Long result = jdbc.queryForObject(
                sql,
                Long.class,
                arguments
        );

        assertNotNull(result);

        return result;
    }

    private void moveSessionDates(
            UUID familyId,
            Instant createdAt,
            Instant expiresAt
    ) {

        OffsetDateTime created =
                createdAt.atOffset(ZoneOffset.UTC);

        OffsetDateTime expires =
                expiresAt.atOffset(ZoneOffset.UTC);

        assertEquals(
                1,
                jdbc.update(
                        """
                                UPDATE refresh_session_families
                                SET created_at = ?
                                WHERE id = ?
                                """,
                        created,
                        familyId
                )
        );

        assertEquals(
                1,
                jdbc.update(
                        """
                                UPDATE refresh_sessions
                                SET created_at = ?,
                                    expires_at = ?
                                WHERE family_id = ?
                                """,
                        created,
                        expires,
                        familyId
                )
        );
    }

    private void assertInfrastructureFailure(
            MockHttpServletRequestBuilder request
    ) throws Exception {

        try {

            MvcResult result = mockMvc.perform(request)
                    .andReturn();

            int status = result.getResponse().getStatus();

            assertTrue(
                    status >= 500 && status < 600,
                    "Uma falha de infraestrutura deve resultar em 5xx."
            );

        } catch (ServletException exception) {

            Throwable cause = exception;

            while (cause.getCause() != null) {
                cause = cause.getCause();
            }

            assertInstanceOf(
                    IllegalStateException.class,
                    cause
            );

            assertTrue(
                    cause.getMessage().startsWith("Falha simulada")
            );
        }
    }

    private void rejectLogoutAuditForTenant(UUID tenantId) {

        jdbc.execute("""
                ALTER TABLE security_audit_events
                ADD CONSTRAINT ck_test_reject_logout_audit
                CHECK (
                    tenant_id IS DISTINCT FROM '%s'::uuid
                    OR event_type NOT IN (
                        'LOGOUT_SUCCESS',
                        'SESSION_FAMILY_REVOKED'
                    )
                )
                """.formatted(tenantId));
    }

    private void removeLogoutAuditRejection() {

        jdbc.execute("""
                ALTER TABLE security_audit_events
                DROP CONSTRAINT IF EXISTS
                    ck_test_reject_logout_audit
                """);
    }

    private void rejectOutboxForTenant(UUID tenantId) {

        jdbc.execute("""
                ALTER TABLE security_audit_outbox
                ADD CONSTRAINT ck_test_reject_outbox
                CHECK (
                    tenant_id IS DISTINCT FROM '%s'::uuid
                    OR event_type <> 'LOGOUT_SUCCESS'
                )
                """.formatted(tenantId));
    }

    private void removeOutboxRejection() {

        jdbc.execute("""
                ALTER TABLE security_audit_outbox
                DROP CONSTRAINT IF EXISTS
                    ck_test_reject_outbox
                """);
    }

    private long outboxCount(Fixture fixture) {

        return count("""
                        SELECT COUNT(*)
                        FROM security_audit_outbox
                        WHERE user_id = ?
                          AND tenant_id = ?
                        """,
                fixture.userId(),
                fixture.tenantId()
        );
    }

    private void assertOutboxEvent(
            Fixture fixture,
            SecurityAuditEventType eventType,
            SecurityAuditOutcome outcome,
            String eventStatus,
            int attempts,
            String errorCode,
            long expected
    ) {

        assertEquals(
                expected,
                count("""
                                SELECT COUNT(*)
                                FROM security_audit_outbox
                                WHERE user_id = ?
                                  AND tenant_id = ?
                                  AND event_type = ?
                                  AND outcome = ?
                                  AND status = ?
                                  AND attempts = ?
                                  AND last_error_code
                                      IS NOT DISTINCT FROM CAST(? AS varchar)
                                  AND user_agent = ?
                                """,
                        fixture.userId(),
                        fixture.tenantId(),
                        eventType.name(),
                        outcome.name(),
                        eventStatus,
                        attempts,
                        errorCode,
                        fixture.userAgent()
                ),
                "Estado inesperado da outbox: " + eventType
        );
    }

    private void assertLogoutOutbox(
            Fixture fixture,
            String eventStatus,
            int attempts,
            String errorCode
    ) {

        assertOutboxEvent(
                fixture,
                SecurityAuditEventType.LOGOUT_SUCCESS,
                SecurityAuditOutcome.SUCCESS,
                eventStatus,
                attempts,
                errorCode,
                1
        );

        assertOutboxEvent(
                fixture,
                SecurityAuditEventType.SESSION_FAMILY_REVOKED,
                SecurityAuditOutcome.SUCCESS,
                eventStatus,
                attempts,
                errorCode,
                1
        );

        assertEquals(2L, outboxCount(fixture));
    }

    private void assertLogoutAudit(
            Fixture fixture,
            long expected
    ) {

        assertEvent(
                fixture,
                SecurityAuditEventType.LOGOUT_SUCCESS,
                SecurityAuditOutcome.SUCCESS,
                expected
        );

        assertEvent(
                fixture,
                SecurityAuditEventType.SESSION_FAMILY_REVOKED,
                SecurityAuditOutcome.SUCCESS,
                expected
        );
    }

    private void makeOutboxDue(Fixture fixture) {

        assertEquals(
                2,
                jdbc.update("""
                                UPDATE security_audit_outbox
                                SET next_attempt_at = created_at
                                WHERE user_id = ?
                                  AND tenant_id = ?
                                  AND status = 'RETRY'
                                """,
                        fixture.userId(),
                        fixture.tenantId()
                )
        );
    }

    private void processDueOutbox() {

        for (int execution = 0; execution < 100; execution++) {

            int handled = outboxWorker.process();

            if (handled == 0) {
                return;
            }
        }

        fail("A outbox não esvaziou os eventos elegíveis.");
    }

    private record Fixture(
            UUID tenantId,
            UUID userId,
            String email,
            String password,
            String userAgent,
            String ip
    ) {

        @Override
        public String toString() {

            return "Fixture[" +
                    "tenantId=" + tenantId +
                    ", userId=" + userId +
                    ", ip=" + ip +
                    ", credentials=REDACTED]";
        }
    }

    private static String nextFixtureIp() {

        int sequence = FIXTURE_IP_SEQUENCE.incrementAndGet();

        if (sequence > 131070) {
            throw new IllegalStateException(
                    "Intervalo de IPs das fixtures esgotado."
            );
        }

        int secondOctet = 18 + ((sequence >>> 16) & 1);
        int thirdOctet = (sequence >>> 8) & 255;
        int fourthOctet = sequence & 255;

        return "198."
                + secondOctet
                + "."
                + thirdOctet
                + "."
                + fourthOctet;
    }
}
