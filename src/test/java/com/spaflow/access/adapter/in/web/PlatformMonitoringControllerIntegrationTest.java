package com.spaflow.access.adapter.in.web;

import com.spaflow.shared.support.TestAuthentication;
import com.spaflow.shared.support.TestJwtKeys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
@Transactional
@DirtiesContext(
        classMode = DirtiesContext.ClassMode.AFTER_CLASS
)
class PlatformMonitoringControllerIntegrationTest {

    private static final String DASHBOARD =
            "/api/v1/platform/dashboard/tenants";

    private static final String AUDIT =
            "/api/v1/platform/audit/events";

    private static final Instant FROM =
            Instant.parse("2026-01-01T00:00:00Z");

    private static final Instant TO =
            Instant.parse("2026-01-08T00:00:00Z");

    @Container
    static final PostgreSQLContainer<?> postgres =
            new PostgreSQLContainer<>("postgres:17")
                    .withDatabaseName("spaflow_monitoring_test")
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

    private UUID platformOwnerId;

    private UUID platformAdminId;

    private UUID tenantOwnerId;

    private UUID customerId;

    private UUID tenantA;

    private UUID tenantB;

    private UUID accessEventId;

    private UUID securityEventId;

    private UUID historicalEventId;

    @BeforeEach
    void setUp() {

        platformOwnerId = createUser();

        platformAdminId = createUser();

        tenantOwnerId = createUser();

        customerId = createUser();

        createPlatformMembership(
                platformOwnerId,
                "PLATFORM_OWNER"
        );

        createPlatformMembership(
                platformAdminId,
                "PLATFORM_ADMIN"
        );

        tenantA = createTenant("ACTIVE");

        tenantB = createTenant("TRIAL");

        jdbc.update(
                """
                        INSERT INTO tenant_memberships (
                            id,
                            tenant_id,
                            user_id,
                            role,
                            status
                        )
                        VALUES (?, ?, ?, 'TENANT_OWNER', 'ACTIVE')
                        """,
                UUID.randomUUID(),
                tenantA,
                tenantOwnerId
        );

        accessEventId = insertAccessEvent(
                platformOwnerId,
                tenantOwnerId,
                tenantA,
                "MONITORING_TEST_ACCESS",
                FROM.plusSeconds(60)
        );

        securityEventId = insertSecurityEvent(
                tenantOwnerId,
                tenantB,
                "MONITORING_TEST_SECURITY",
                "FAILURE",
                FROM.plusSeconds(120)
        );

        historicalEventId = insertAccessEvent(
                null,
                null,
                null,
                "MONITORING_TEST_HISTORICAL",
                FROM.plusSeconds(180)
        );
    }

    // =====================================================
    // AUTENTICACAO E AUTORIZACAO HTTP
    // =====================================================

    @ParameterizedTest
    @ValueSource(strings = {
            DASHBOARD,
            AUDIT
    })
    void shouldAllowActivePlatformOwner(
            String endpoint
    ) throws Exception {

        mockMvc.perform(
                        query(endpoint)
                                .with(platformOwner())
                )
                .andExpect(status().isOk())
                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL,
                        containsString("no-store")
                ));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            DASHBOARD,
            AUDIT
    })
    void shouldRejectUnauthenticatedRequests(
            String endpoint
    ) throws Exception {

        mockMvc.perform(query(endpoint))
                .andExpect(status().isUnauthorized());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            DASHBOARD,
            AUDIT
    })
    void shouldRejectTenantOwner(
            String endpoint
    ) throws Exception {

        mockMvc.perform(
                        query(endpoint)
                                .with(
                                        TestAuthentication.tenant(
                                                tenantOwnerId,
                                                tenantA,
                                                "TENANT_OWNER"
                                        )
                                )
                )
                .andExpect(status().isForbidden());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            DASHBOARD,
            AUDIT
    })
    void shouldRejectCustomer(
            String endpoint
    ) throws Exception {

        mockMvc.perform(
                        query(endpoint)
                                .with(jwt().jwt(token -> token
                                        .subject(customerId.toString())
                                        .claim("context", "CUSTOMER")
                                        .claim("role", "CUSTOMER")
                                ))
                )
                .andExpect(status().isForbidden());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            DASHBOARD,
            AUDIT
    })
    void shouldRejectPlatformAdmin(
            String endpoint
    ) throws Exception {

        mockMvc.perform(
                        query(endpoint)
                                .with(platformToken(
                                        platformAdminId,
                                        "PLATFORM_ADMIN"
                                ))
                )
                .andExpect(status().isForbidden());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            DASHBOARD,
            AUDIT
    })
    void shouldRejectForgedOwnerRole(
            String endpoint
    ) throws Exception {

        mockMvc.perform(
                        query(endpoint)
                                .with(platformToken(
                                        platformAdminId,
                                        "PLATFORM_OWNER"
                                ))
                )
                .andExpect(status().isForbidden());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            DASHBOARD,
            AUDIT
    })
    void shouldRejectUnknownPlatformOwner(
            String endpoint
    ) throws Exception {

        mockMvc.perform(
                        query(endpoint)
                                .with(platformToken(
                                        UUID.randomUUID(),
                                        "PLATFORM_OWNER"
                                ))
                )
                .andExpect(status().isForbidden());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            DASHBOARD,
            AUDIT
    })
    void shouldRejectSuspendedPlatformMembership(
            String endpoint
    ) throws Exception {

        jdbc.update(
                """
                        UPDATE platform_access_memberships
                        SET status = 'SUSPENDED'
                        WHERE user_id = ?
                        """,
                platformOwnerId
        );

        mockMvc.perform(
                        query(endpoint)
                                .with(platformOwner())
                )
                .andExpect(status().isForbidden());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            DASHBOARD,
            AUDIT
    })
    void shouldRejectBlockedPlatformOwner(
            String endpoint
    ) throws Exception {

        jdbc.update(
                """
                        UPDATE users
                        SET status = 'BLOCKED'
                        WHERE id = ?
                        """,
                platformOwnerId
        );

        mockMvc.perform(
                        query(endpoint)
                                .with(platformOwner())
                )
                .andExpect(status().isForbidden());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            DASHBOARD,
            AUDIT
    })
    void shouldRejectUnverifiedPlatformOwner(
            String endpoint
    ) throws Exception {

        jdbc.update(
                """
                        UPDATE users
                        SET email_verified_at = NULL
                        WHERE id = ?
                        """,
                platformOwnerId
        );

        mockMvc.perform(
                        query(endpoint)
                                .with(platformOwner())
                )
                .andExpect(status().isForbidden());
    }

    @ParameterizedTest
    @CsvSource({
            "POST, /api/v1/platform/dashboard/tenants",
            "PUT, /api/v1/platform/dashboard/tenants",
            "PATCH, /api/v1/platform/dashboard/tenants",
            "DELETE, /api/v1/platform/dashboard/tenants",
            "HEAD, /api/v1/platform/dashboard/tenants",
            "POST, /api/v1/platform/audit/events",
            "PUT, /api/v1/platform/audit/events",
            "PATCH, /api/v1/platform/audit/events",
            "DELETE, /api/v1/platform/audit/events",
            "HEAD, /api/v1/platform/audit/events"
    })
    void shouldRejectUnsupportedMethods(
            String method,
            String endpoint
    ) throws Exception {

        mockMvc.perform(
                        request(
                                HttpMethod.valueOf(method),
                                endpoint
                        ).with(platformOwner())
                )
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldRejectUnregisteredPlatformEndpoint()
            throws Exception {

        mockMvc.perform(
                        get("/api/v1/platform/monitoring/unknown")
                                .with(platformOwner())
                )
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldAuthorizeBeforeValidatingAuditFilters()
            throws Exception {

        mockMvc.perform(
                        get(AUDIT)
                                .with(platformToken(
                                        platformAdminId,
                                        "PLATFORM_ADMIN"
                                ))
                )
                .andExpect(status().isForbidden());
    }

    // =====================================================
    // DASHBOARD - INTEGRACAO POSTGRESQL
    // =====================================================

    @Test
    void shouldCountTenantsByAllStatuses()
            throws Exception {

        createTenant("SUSPENDED");

        createTenant("CANCELLED");

        long active = countTenants("ACTIVE");

        long trial = countTenants("TRIAL");

        long suspended = countTenants("SUSPENDED");

        long cancelled = countTenants("CANCELLED");

        mockMvc.perform(
                        get(DASHBOARD)
                                .with(platformOwner())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(active))
                .andExpect(jsonPath("$.trial").value(trial))
                .andExpect(jsonPath("$.suspended").value(suspended))
                .andExpect(jsonPath("$.cancelled").value(cancelled))
                .andExpect(jsonPath("$.total").value(
                        active + trial + suspended + cancelled
                ));
    }

    @Test
    void shouldReflectTenantStatusChanges()
            throws Exception {

        long activeBefore = countTenants("ACTIVE");

        long suspendedBefore = countTenants("SUSPENDED");

        jdbc.update(
                """
                        UPDATE tenants
                        SET status = 'SUSPENDED'
                        WHERE id = ?
                        """,
                tenantA
        );

        mockMvc.perform(
                        get(DASHBOARD)
                                .with(platformOwner())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active")
                        .value(activeBefore - 1))
                .andExpect(jsonPath("$.suspended")
                        .value(suspendedBefore + 1));
    }

    @Test
    void shouldNotExposeTenantPersonalInformation()
            throws Exception {

        mockMvc.perform(
                        get(DASHBOARD)
                                .with(platformOwner())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").doesNotExist())
                .andExpect(jsonPath("$.email").doesNotExist())
                .andExpect(jsonPath("$.passwordHash").doesNotExist())
                .andExpect(jsonPath("$.tenantId").doesNotExist());
    }

    // =====================================================
    // AUDITORIA - INTEGRACAO POSTGRESQL
    // =====================================================

    @Test
    void shouldCombineAccessAndSecurityEvents()
            throws Exception {

        mockMvc.perform(
                        auditQuery()
                                .param("size", "100")
                                .with(platformOwner())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].id",
                        hasItem(accessEventId.toString())))
                .andExpect(jsonPath("$.content[*].id",
                        hasItem(securityEventId.toString())))
                .andExpect(jsonPath("$.content[*].id",
                        hasItem(historicalEventId.toString())));
    }

    @Test
    void shouldFilterAccessEvents()
            throws Exception {

        mockMvc.perform(
                        auditQuery()
                                .param("source", "ACCESS")
                                .with(platformOwner())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].id",
                        hasItem(accessEventId.toString())))
                .andExpect(jsonPath("$.content[*].source",
                        not(hasItem("SECURITY"))));
    }

    @Test
    void shouldFilterSecurityEvents()
            throws Exception {

        mockMvc.perform(
                        auditQuery()
                                .param("source", "SECURITY")
                                .with(platformOwner())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].id",
                        hasItem(securityEventId.toString())))
                .andExpect(jsonPath("$.content[*].source",
                        not(hasItem("ACCESS"))));
    }

    @Test
    void shouldFilterByTenant()
            throws Exception {

        mockMvc.perform(
                        auditQuery()
                                .param("tenantId", tenantA.toString())
                                .with(platformOwner())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].id",
                        hasItem(accessEventId.toString())))
                .andExpect(jsonPath("$.content[*].id",
                        not(hasItem(securityEventId.toString()))))
                .andExpect(jsonPath("$.content[*].id",
                        not(hasItem(historicalEventId.toString()))));
    }

    @Test
    void shouldFilterByAssociatedUser()
            throws Exception {

        mockMvc.perform(
                        auditQuery()
                                .param(
                                        "actorUserId",
                                        tenantOwnerId.toString()
                                )
                                .with(platformOwner())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].id",
                        hasItem(securityEventId.toString())))
                .andExpect(jsonPath("$.content[*].id",
                        not(hasItem(accessEventId.toString()))));
    }

    @Test
    void shouldFilterByExactAction()
            throws Exception {

        mockMvc.perform(
                        auditQuery()
                                .param(
                                        "action",
                                        "MONITORING_TEST_ACCESS"
                                )
                                .with(platformOwner())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id")
                        .value(accessEventId.toString()));
    }

    @Test
    void shouldCombineAllOptionalFilters()
            throws Exception {

        mockMvc.perform(
                        auditQuery()
                                .param("source", "ACCESS")
                                .param("tenantId", tenantA.toString())
                                .param(
                                        "actorUserId",
                                        platformOwnerId.toString()
                                )
                                .param(
                                        "action",
                                        "MONITORING_TEST_ACCESS"
                                )
                                .with(platformOwner())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id")
                        .value(accessEventId.toString()));
    }

    @Test
    void shouldReturnEmptyResultForNonMatchingFilters()
            throws Exception {

        mockMvc.perform(
                        auditQuery()
                                .param("source", "SECURITY")
                                .param(
                                        "action",
                                        "MONITORING_TEST_ACCESS"
                                )
                                .with(platformOwner())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isEmpty())
                .andExpect(jsonPath("$.totalElements").value(0))
                .andExpect(jsonPath("$.totalPages").value(0));
    }

    @Test
    void shouldPreserveHistoricalEventsWithoutReferences()
            throws Exception {

        mockMvc.perform(
                        auditQuery()
                                .param(
                                        "action",
                                        "MONITORING_TEST_HISTORICAL"
                                )
                                .with(platformOwner())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id")
                        .value(historicalEventId.toString()))
                .andExpect(jsonPath("$.content[0].actorUserId")
                        .value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.content[0].targetUserId")
                        .value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.content[0].tenantId")
                        .value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.content[0].actorIdentity").value(nullValue()))
                .andExpect(jsonPath("$.content[0].targetIdentity").value(nullValue()))
                .andExpect(jsonPath("$.content[0].tenantIdentity").value(nullValue()));
    }

    @Test
    void shouldReturnSecurityOutcome()
            throws Exception {

        mockMvc.perform(
                        auditQuery()
                                .param(
                                        "action",
                                        "MONITORING_TEST_SECURITY"
                                )
                                .with(platformOwner())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].source")
                        .value("SECURITY"))
                .andExpect(jsonPath("$.content[0].outcome")
                        .value("FAILURE"))
                .andExpect(jsonPath("$.content[0].actorUserId")
                        .value(tenantOwnerId.toString()))
                .andExpect(jsonPath("$.content[0].actorIdentity.recordNumber").value(jdbc.queryForObject(
                        "SELECT record_number::text FROM users WHERE id = ?", String.class, tenantOwnerId)))
                .andExpect(jsonPath("$.content[0].actorIdentity.name").value(jdbc.queryForObject(
                        "SELECT full_name FROM users WHERE id = ?", String.class, tenantOwnerId)))
                .andExpect(jsonPath("$.content[0].tenantIdentity.recordNumber").value(jdbc.queryForObject(
                        "SELECT record_number::text FROM tenants WHERE id = ?", String.class, tenantB)))
                .andExpect(jsonPath("$.content[0].tenantIdentity.name").value(jdbc.queryForObject(
                        "SELECT name FROM tenants WHERE id = ?", String.class, tenantB)));
    }

    @Test
    void shouldReturnNullOutcomeForAccessEvents()
            throws Exception {

        mockMvc.perform(
                        auditQuery()
                                .param(
                                        "action",
                                        "MONITORING_TEST_ACCESS"
                                )
                                .with(platformOwner())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].outcome")
                        .value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.content[0].actorIdentity.name").value(jdbc.queryForObject(
                        "SELECT full_name FROM users WHERE id = ?", String.class, platformOwnerId)))
                .andExpect(jsonPath("$.content[0].targetIdentity.recordNumber").value(jdbc.queryForObject(
                        "SELECT record_number::text FROM users WHERE id = ?", String.class, tenantOwnerId)))
                .andExpect(jsonPath("$.content[0].targetIdentity.name").value(jdbc.queryForObject(
                        "SELECT full_name FROM users WHERE id = ?", String.class, tenantOwnerId)));
    }

    @Test
    void shouldNotExposeSensitiveAuditDetails()
            throws Exception {

        mockMvc.perform(
                        auditQuery()
                                .param(
                                        "action",
                                        "MONITORING_TEST_SECURITY"
                                )
                                .with(platformOwner())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].ipAddress")
                        .doesNotExist())
                .andExpect(jsonPath("$.content[0].userAgent")
                        .doesNotExist())
                .andExpect(jsonPath("$.content[0].details")
                        .doesNotExist())
                .andExpect(jsonPath("$.content[0].passwordHash")
                        .doesNotExist());
    }

    @Test
    void shouldIncludeStartAndExcludeEndOfPeriod()
            throws Exception {

        String action = "MONITORING_TEST_BOUNDARY";

        UUID included = insertAccessEvent(
                null,
                null,
                null,
                action,
                FROM
        );

        insertAccessEvent(
                null,
                null,
                null,
                action,
                FROM.minusSeconds(1)
        );

        insertAccessEvent(
                null,
                null,
                null,
                action,
                TO
        );

        mockMvc.perform(
                        auditQuery()
                                .param("action", action)
                                .with(platformOwner())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id")
                        .value(included.toString()));
    }

    @Test
    void shouldOrderEventsByCreationTimeDescending()
            throws Exception {

        String action = "MONITORING_TEST_ORDER";

        UUID oldest = insertAccessEvent(
                null,
                null,
                null,
                action,
                FROM.plusSeconds(1)
        );

        UUID newest = insertAccessEvent(
                null,
                null,
                null,
                action,
                FROM.plusSeconds(2)
        );

        mockMvc.perform(
                        auditQuery()
                                .param("action", action)
                                .with(platformOwner())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id")
                        .value(newest.toString()))
                .andExpect(jsonPath("$.content[1].id")
                        .value(oldest.toString()));
    }

    @Test
    void shouldOrderEqualTimestampsBySource()
            throws Exception {

        String action = "MONITORING_TEST_SOURCE_ORDER";

        Instant timestamp = FROM.plusSeconds(300);

        UUID security = insertSecurityEvent(
                null,
                null,
                action,
                "SUCCESS",
                timestamp
        );

        UUID access = insertAccessEvent(
                null,
                null,
                null,
                action,
                timestamp
        );

        mockMvc.perform(
                        auditQuery()
                                .param("action", action)
                                .with(platformOwner())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id")
                        .value(access.toString()))
                .andExpect(jsonPath("$.content[1].id")
                        .value(security.toString()));
    }

    @Test
    void shouldOrderEqualSourceAndTimestampById()
            throws Exception {

        String action = "MONITORING_TEST_ID_ORDER";

        Instant timestamp = FROM.plusSeconds(300);

        insertAccessEvent(
                null,
                null,
                null,
                action,
                timestamp
        );

        insertAccessEvent(
                null,
                null,
                null,
                action,
                timestamp
        );

        var expected = jdbc.queryForList(
                """
                        SELECT id
                        FROM access_audit_events
                        WHERE action = ?
                        ORDER BY id DESC
                        """,
                UUID.class,
                action
        );

        mockMvc.perform(
                        auditQuery()
                                .param("action", action)
                                .with(platformOwner())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id")
                        .value(expected.get(0).toString()))
                .andExpect(jsonPath("$.content[1].id")
                        .value(expected.get(1).toString()));
    }

    @Test
    void shouldPaginateEventsWithConsistentTotals()
            throws Exception {

        String action = "MONITORING_TEST_PAGINATION";

        UUID oldest = insertAccessEvent(
                null,
                null,
                null,
                action,
                FROM.plusSeconds(10)
        );

        UUID middle = insertAccessEvent(
                null,
                null,
                null,
                action,
                FROM.plusSeconds(20)
        );

        UUID newest = insertAccessEvent(
                null,
                null,
                null,
                action,
                FROM.plusSeconds(30)
        );

        mockMvc.perform(
                        auditQuery()
                                .param("action", action)
                                .param("page", "0")
                                .param("size", "2")
                                .with(platformOwner())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.content[0].id")
                        .value(newest.toString()))
                .andExpect(jsonPath("$.content[1].id")
                        .value(middle.toString()));

        mockMvc.perform(
                        auditQuery()
                                .param("action", action)
                                .param("page", "1")
                                .param("size", "2")
                                .with(platformOwner())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].id")
                        .value(oldest.toString()));
    }

    @Test
    void shouldReturnEmptyPageBeyondLastResult()
            throws Exception {

        mockMvc.perform(
                        auditQuery()
                                .param(
                                        "action",
                                        "MONITORING_TEST_ACCESS"
                                )
                                .param("page", "100")
                                .param("size", "20")
                                .with(platformOwner())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(100))
                .andExpect(jsonPath("$.content").isEmpty())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.totalPages").value(1));
    }

    // =====================================================
    // VALIDACAO DOS PARAMETROS HTTP
    // =====================================================

    @Test
    void shouldRejectMissingPeriod()
            throws Exception {

        mockMvc.perform(
                        get(AUDIT)
                                .with(platformOwner())
                )
                .andExpect(status().isBadRequest());
    }

    @Test
    void shouldRejectInvalidTimestamp()
            throws Exception {

        mockMvc.perform(
                        get(AUDIT)
                                .param("from", "invalid")
                                .param("to", TO.toString())
                                .with(platformOwner())
                )
                .andExpect(status().isBadRequest());
    }

    @Test
    void shouldRejectReversedPeriod()
            throws Exception {

        mockMvc.perform(
                        get(AUDIT)
                                .param("from", TO.toString())
                                .param("to", FROM.toString())
                                .with(platformOwner())
                )
                .andExpect(status().isBadRequest());
    }

    @Test
    void shouldRejectEqualPeriodBoundaries()
            throws Exception {

        mockMvc.perform(
                        get(AUDIT)
                                .param("from", FROM.toString())
                                .param("to", FROM.toString())
                                .with(platformOwner())
                )
                .andExpect(status().isBadRequest());
    }

    @Test
    void shouldRejectPeriodAboveNinetyDays()
            throws Exception {

        mockMvc.perform(
                        get(AUDIT)
                                .param("from", FROM.toString())
                                .param(
                                        "to",
                                        FROM.plusSeconds(
                                                91L * 86400
                                        ).toString()
                                )
                                .with(platformOwner())
                )
                .andExpect(status().isBadRequest());
    }

    @ParameterizedTest
    @CsvSource({
            "page, -1",
            "page, 10001",
            "page, invalid",
            "size, 0",
            "size, -1",
            "size, 101",
            "size, invalid",
            "source, UNKNOWN",
            "tenantId, invalid",
            "actorUserId, invalid",
            "action, lowercase"
    })
    void shouldRejectInvalidQueryParameters(
            String parameter,
            String value
    ) throws Exception {

        mockMvc.perform(
                        auditQuery()
                                .param(parameter, value)
                                .with(platformOwner())
                )
                .andExpect(status().isBadRequest());
    }

    @Test
    void shouldRejectSqlInjectionInActionFilter()
            throws Exception {

        long before = countAccessEvents();

        mockMvc.perform(
                        auditQuery()
                                .param(
                                        "action",
                                        "' OR 1=1 --"
                                )
                                .with(platformOwner())
                )
                .andExpect(status().isBadRequest());

        assertEquals(
                before,
                countAccessEvents()
        );
    }

    @Test
    void shouldAcceptMaximumAllowedPageSize()
            throws Exception {

        mockMvc.perform(
                        auditQuery()
                                .param("size", "100")
                                .with(platformOwner())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.size").value(100));
    }

    @Test
    void shouldAcceptMaximumAllowedPage()
            throws Exception {

        mockMvc.perform(
                        auditQuery()
                                .param("page", "10000")
                                .with(platformOwner())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(10000));
    }

    // =====================================================
    // SUPORTE AOS TESTES
    // =====================================================

    private MockHttpServletRequestBuilder query(
            String endpoint
    ) {

        if (AUDIT.equals(endpoint)) {

            return auditQuery();
        }

        return get(endpoint);
    }

    private MockHttpServletRequestBuilder auditQuery() {

        return get(AUDIT)
                .param("from", FROM.toString())
                .param("to", TO.toString());
    }

    private RequestPostProcessor platformOwner() {

        return platformToken(
                platformOwnerId,
                "PLATFORM_OWNER"
        );
    }

    private RequestPostProcessor platformToken(
            UUID userId,
            String role
    ) {

        return jwt().jwt(token -> token
                .subject(userId.toString())
                .claim("context", "PLATFORM")
                .claim("role", role)
        );
    }

    private UUID createUser() {

        UUID id = UUID.randomUUID();

        jdbc.update(
                """
                        INSERT INTO users (
                            id,
                            email,
                            password_hash,
                            full_name,
                            status,
                            email_verified_at
                        )
                        VALUES (?, ?, ?, ?, 'ACTIVE', now())
                        """,
                id,
                "monitoring-" + id + "@spaflow.test",
                "hash-ficticio-apenas-para-teste",
                "Monitoring Test " + id
        );

        return id;
    }

    private UUID createTenant(
            String status
    ) {

        UUID id = UUID.randomUUID();

        jdbc.update(
                """
                        INSERT INTO tenants (
                            id,
                            name,
                            slug,
                            status,
                            timezone
                        )
                        VALUES (?, ?, ?, ?, ?)
                        """,
                id,
                "Monitoring Test " + id,
                "monitoring-" + id,
                status,
                "America/Sao_Paulo"
        );

        return id;
    }

    private void createPlatformMembership(
            UUID userId,
            String role
    ) {

        UUID roleId = jdbc.queryForObject(
                """
                        SELECT id
                        FROM access_roles
                        WHERE tenant_id IS NULL
                          AND code = ?
                        """,
                UUID.class,
                role
        );

        jdbc.update(
                """
                        INSERT INTO platform_access_memberships (
                            user_id,
                            role_id,
                            status
                        )
                        VALUES (?, ?, 'ACTIVE')
                        """,
                userId,
                roleId
        );
    }

    private UUID insertAccessEvent(
            UUID actorUserId,
            UUID targetUserId,
            UUID tenantId,
            String action,
            Instant createdAt
    ) {

        UUID id = UUID.randomUUID();

        jdbc.update(
                """
                        INSERT INTO access_audit_events (
                            id,
                            actor_user_id,
                            target_user_id,
                            tenant_id,
                            action,
                            details,
                            created_at
                        )
                        VALUES (?, ?, ?, ?, ?, '{}'::jsonb, ?)
                        """,
                id,
                actorUserId,
                targetUserId,
                tenantId,
                action,
                OffsetDateTime.ofInstant(
                        createdAt,
                        ZoneOffset.UTC
                )
        );

        return id;
    }

    private UUID insertSecurityEvent(
            UUID userId,
            UUID tenantId,
            String eventType,
            String outcome,
            Instant createdAt
    ) {

        UUID id = UUID.randomUUID();

        jdbc.update(
                """
                        INSERT INTO security_audit_events (
                            id,
                            user_id,
                            tenant_id,
                            event_type,
                            outcome,
                            ip_address,
                            user_agent,
                            created_at
                        )
                        VALUES (?, ?, ?, ?, ?, '192.0.2.10'::inet, ?, ?)
                        """,
                id,
                userId,
                tenantId,
                eventType,
                outcome,
                "Monitoring integration test",
                OffsetDateTime.ofInstant(
                        createdAt,
                        ZoneOffset.UTC
                )
        );

        return id;
    }

    private long countTenants(
            String status
    ) {

        Long count = jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                        FROM tenants
                        WHERE status = ?
                        """,
                Long.class,
                status
        );

        return count == null ? 0 : count;
    }

    private long countAccessEvents() {

        Long count = jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                        FROM access_audit_events
                        """,
                Long.class
        );

        return count == null ? 0 : count;
    }
}
