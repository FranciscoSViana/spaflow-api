package com.spaflow.tenant.integration;

import com.spaflow.identity.application.port.out.PasswordHasherPort;
import com.spaflow.notification.application.port.out.NotificationPayloadCryptoPort;
import com.spaflow.notification.domain.model.EncryptedNotificationPayload;
import com.spaflow.shared.support.TestJwtKeys;
import com.spaflow.tenant.application.port.in.TenantRegistrationManagementUseCase;
import com.spaflow.tenant.application.port.in.TenantRegistrationManagementUseCase.ManagementException;
import com.spaflow.tenant.application.port.in.TenantRegistrationUseCase;
import com.spaflow.tenant.application.usecase.CurrentPlatformActorPort;
import com.spaflow.tenant.domain.model.EstablishmentSegment;
import com.spaflow.tenant.domain.model.TenantRegistrationData;
import com.spaflow.tenant.domain.model.TenantRegistrationStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

@SpringBootTest(properties = {
        "spaflow.public-booking.verification.outbox.enabled=false",
        "spaflow.security.audit.outbox.scheduler-enabled=false",
        "spaflow.tenant.registration.invitation-scheduler-enabled=false",
        "spaflow.tenant.registration.terms-version=v1",
        "spaflow.security.cors.allowed-origins=http://localhost:4200",
        "spaflow.tenant.registration.public-base-url=http://localhost:4200"
})
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class TenantRegistrationManagementIntegrationTest {

    private static final String KEY_VERSION = "v1";

    private static final String NOTIFICATION_KEY = generateNotificationKey();

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17.7");

    @DynamicPropertySource
    static void configureDatabase(
            DynamicPropertyRegistry registry
    ) {

        registry.add(
                "spring.datasource.url",
                POSTGRES::getJdbcUrl
        );

        registry.add(
                "spring.datasource.username",
                POSTGRES::getUsername
        );

        registry.add(
                "spring.datasource.password",
                POSTGRES::getPassword
        );

        registry.add(
                "spaflow.notification.crypto.active-key-version",
                () -> KEY_VERSION
        );

        registry.add(
                "spaflow.notification.crypto.keys." + KEY_VERSION,
                () -> NOTIFICATION_KEY
        );

        registry.add(
                "spaflow.notification.worker.enabled",
                () -> "false"
        );

        registry.add(
                "spaflow.notification.reconciliation.enabled",
                () -> "false"
        );

        registry.add(
                "spaflow.notification.delivery.email.enabled",
                () -> "false"
        );

        registry.add(
                "spaflow.notification.delivery.sms.enabled",
                () -> "false"
        );

        TestJwtKeys.register(registry);
    }

    @Autowired
    private TenantRegistrationUseCase registrationService;

    @Autowired
    private TenantRegistrationManagementUseCase management;

    @Autowired
    private NotificationPayloadCryptoPort crypto;

    @Autowired
    private PasswordHasherPort passwordHasher;

    @Autowired
    private JdbcTemplate jdbc;

    @MockitoBean
    private CurrentPlatformActorPort currentActor;

    private UUID reviewerId;

    @BeforeEach
    void configureReviewer() {

        reviewerId = createUser(
                UUID.randomUUID() + "@example.com",
                passwordHasher.hash("Homologacao#20261222")
        );

        jdbc.update(
                """
                        INSERT INTO public.platform_access_memberships (
                            user_id,
                            role_id,
                            status
                        )
                        SELECT ?, id, 'ACTIVE'
                        FROM public.access_roles
                        WHERE tenant_id IS NULL
                          AND code = 'PLATFORM_OWNER'
                        """,
                reviewerId
        );

        when(currentActor.requireUserId())
                .thenReturn(reviewerId);
    }

    @Test
    void shouldRejectApprovalBeforeEmailVerification() {

        UUID id = register(randomEmail());

        assertThrows(
                ManagementException.class,
                () -> management.approve(id)
        );

        assertEquals(
                TenantRegistrationStatus.PENDING_EMAIL_VERIFICATION,
                management.find(id).status()
        );

        assertNull(
                management.find(id).approvedTenantId()
        );
    }

    @Test
    void shouldApproveAndProvisionTenantOnlyOnce() {

        UUID id = registerVerified(randomEmail());

        var first = management.approve(id);
        var second = management.approve(id);

        assertEquals(
                TenantRegistrationStatus.APPROVED,
                first.status()
        );

        assertEquals(
                first.approvedTenantId(),
                second.approvedTenantId()
        );

        assertEquals(
                reviewerId,
                first.reviewedByUserId()
        );

        assertEquals(
                1L,
                count(
                        """
                                SELECT COUNT(*)
                                FROM public.tenant_settings
                                WHERE tenant_id = ?
                                """,
                        first.approvedTenantId()
                )
        );

        assertEquals(
                4L,
                count(
                        """
                                SELECT COUNT(*)
                                FROM public.access_roles
                                WHERE tenant_id = ?
                                  AND system_role = TRUE
                                """,
                        first.approvedTenantId()
                )
        );

        assertEquals(
                Boolean.FALSE,
                jdbc.queryForObject(
                        """
                                SELECT public_booking_enabled
                                FROM public.tenant_settings
                                WHERE tenant_id = ?
                                """,
                        Boolean.class,
                        first.approvedTenantId()
                )
        );

        assertEquals(
                1L,
                count(
                        """
                                SELECT COUNT(*)
                                FROM public.tenant_owner_invitations
                                WHERE registration_id = ?
                                """,
                        id
                )
        );
    }

    @Test
    void shouldRejectRequestWithoutCreatingTenant() {

        UUID id = registerVerified(randomEmail());

        var rejected = management.reject(
                id,
                "Dados comerciais precisam de revisão."
        );

        assertEquals(
                TenantRegistrationStatus.REJECTED,
                rejected.status()
        );

        assertEquals(
                "Dados comerciais precisam de revisão.",
                rejected.rejectionReason()
        );

        assertEquals(reviewerId, rejected.reviewedByUserId());

        assertNull(rejected.approvedTenantId());

        assertEquals(
                0L,
                count(
                        """
                                SELECT COUNT(*)
                                FROM public.tenant_owner_invitations
                                WHERE registration_id = ?
                                """,
                        id
                )
        );

        assertThrows(
                ManagementException.class,
                () -> management.approve(id)
        );
    }

    @Test
    void shouldActivateNewOwnerAndConsumeInvitation() {

        String email = randomEmail();

        UUID id = registerVerified(email);

        var approved = management.approve(id);

        String token = invitationToken(id);

        management.activateOwner(
                id,
                token,
                "SenhaSegura#20261222"
        );

        UUID userId = jdbc.queryForObject(
                """
                        SELECT id
                        FROM public.users
                        WHERE email = ?
                          AND status = 'ACTIVE'
                          AND email_verified_at IS NOT NULL
                        """,
                UUID.class,
                email
        );

        assertNotNull(userId);

        assertOwner(approved.approvedTenantId(), userId);

        assertNotNull(
                management.find(id).ownerActivatedAt()
        );

        assertThrows(
                ManagementException.class,
                () -> management.activateOwner(
                        id,
                        token,
                        "SenhaSegura#20261222"
                )
        );

        assertEquals(
                1L,
                count(
                        """
                                SELECT COUNT(*)
                                FROM public.tenant_owner_invitations
                                WHERE registration_id = ?
                                  AND activated_at IS NOT NULL
                                  AND encrypted_payload IS NULL
                                  AND key_version IS NULL
                                """,
                        id
                )
        );
    }

    @Test
    void shouldPreserveExistingUserPassword() {

        String email = randomEmail();

        String password = "SenhaExistente#20261222";

        String originalHash = passwordHasher.hash(password);

        UUID existingUserId = createUser(email, originalHash);

        UUID id = registerVerified(email);

        var approved = management.approve(id);

        String token = invitationToken(id);

        assertThrows(
                ManagementException.class,
                () -> management.activateOwner(
                        id,
                        token,
                        "SenhaIncorreta#20261222"
                )
        );

        management.activateOwner(id, token, password);

        assertEquals(
                originalHash,
                jdbc.queryForObject(
                        """
                                SELECT password_hash
                                FROM public.users
                                WHERE id = ?
                                """,
                        String.class,
                        existingUserId
                )
        );

        assertEquals(
                1L,
                count(
                        """
                                SELECT COUNT(*)
                                FROM public.users
                                WHERE lower(email) = ?
                                """,
                        email
                )
        );

        assertOwner(
                approved.approvedTenantId(),
                existingUserId
        );
    }

    @Test
    void shouldRejectInvalidInvitationWithoutCreatingUser() {

        String email = randomEmail();

        UUID id = registerVerified(email);

        management.approve(id);

        assertThrows(
                ManagementException.class,
                () -> management.activateOwner(
                        id,
                        "A".repeat(43),
                        "SenhaSegura#20261222"
                )
        );

        assertEquals(
                0L,
                count(
                        """
                                SELECT COUNT(*)
                                FROM public.users
                                WHERE email = ?
                                """,
                        email
                )
        );
    }

    @Test
    void shouldRejectExpiredInvitation() {

        UUID id = registerVerified(randomEmail());

        management.approve(id);

        String token = invitationToken(id);

        jdbc.update(
                """
                        UPDATE public.tenant_owner_invitations
                        SET issued_at = now() - interval '2 days',
                            expires_at = now() - interval '1 day'
                        WHERE registration_id = ?
                        """,
                id
        );

        assertThrows(
                ManagementException.class,
                () -> management.activateOwner(
                        id,
                        token,
                        "SenhaSegura#20261222"
                )
        );

        assertNull(
                management.find(id).ownerActivatedAt()
        );
    }

    @Test
    void shouldInvalidatePreviousInvitationAfterResend() {

        UUID id = registerVerified(randomEmail());

        management.approve(id);

        String previousToken = invitationToken(id);

        jdbc.update(
                """
                        UPDATE public.tenant_owner_invitations
                        SET issued_at = now() - interval '2 minutes'
                        WHERE registration_id = ?
                        """,
                id
        );

        management.resendInvitation(id);

        String newToken = invitationToken(id);

        assertNotEquals(previousToken, newToken);

        assertThrows(
                ManagementException.class,
                () -> management.activateOwner(
                        id,
                        previousToken,
                        "SenhaSegura#20261222"
                )
        );

        management.activateOwner(
                id,
                newToken,
                "SenhaSegura#20261222"
        );

        assertNotNull(
                management.find(id).ownerActivatedAt()
        );
    }

    @Test
    void shouldSerializeConcurrentApprovals() throws Exception {

        UUID id = registerVerified(randomEmail());

        try (var executor = Executors.newFixedThreadPool(2)) {

            var first = executor.submit(
                    () -> management.approve(id)
            );

            var second = executor.submit(
                    () -> management.approve(id)
            );

            var a = first.get(30, TimeUnit.SECONDS);
            var b = second.get(30, TimeUnit.SECONDS);

            assertEquals(
                    a.approvedTenantId(),
                    b.approvedTenantId()
            );

            assertEquals(
                    1L,
                    count(
                            """
                                    SELECT COUNT(*)
                                    FROM public.tenant_owner_invitations
                                    WHERE registration_id = ?
                                    """,
                            id
                    )
            );
        }
    }

    @Test
    void shouldFilterPendingReviewRegistrations() {

        UUID id = registerVerified(randomEmail());

        var page = management.list(
                TenantRegistrationStatus.PENDING_REVIEW,
                0,
                100
        );

        assertTrue(
                page.content().stream()
                        .anyMatch(item -> item.id().equals(id))
        );

        assertTrue(
                page.content().stream()
                        .allMatch(item ->
                                item.status()
                                        == TenantRegistrationStatus.PENDING_REVIEW
                        )
        );
    }

    private UUID register(String email) {

        var data = new TenantRegistrationData(
                "Spa de Homologacao",
                "spa-" + UUID.randomUUID(),
                EstablishmentSegment.SPA,
                "Responsavel Teste",
                email,
                "+5511999999999",
                null,
                null,
                "Sao Paulo",
                "SP",
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                "America/Sao_Paulo",
                "v1"
        );

        return registrationService.register(
                UUID.randomUUID(),
                data,
                true
        ).registrationId();
    }

    private UUID registerVerified(String email) {

        UUID registrationId = register(email);

        String body = jdbc.queryForObject(
                """
                        SELECT o.id,
                               o.encrypted_payload,
                               o.key_version
                        FROM public.tenant_registration_outbox o
                        JOIN public.tenant_registration_verifications v
                          ON v.id = o.verification_id
                        WHERE v.registration_id = ?
                        """,
                (rs, row) -> crypto.decrypt(
                        registrationId,
                        rs.getObject("id", UUID.class),
                        new EncryptedNotificationPayload(
                                rs.getString("encrypted_payload"),
                                rs.getString("key_version")
                        )
                ).body(),
                registrationId
        );

        assertTrue(
                registrationService.verifyEmail(
                        extractToken(body, "#token=")
                )
        );

        return registrationId;
    }

    private String invitationToken(UUID registrationId) {

        String body = jdbc.queryForObject(
                """
                        SELECT message_id,
                               encrypted_payload,
                               key_version
                        FROM public.tenant_owner_invitations
                        WHERE registration_id = ?
                        """,
                (rs, row) -> crypto.decrypt(
                        registrationId,
                        rs.getObject("message_id", UUID.class),
                        new EncryptedNotificationPayload(
                                rs.getString("encrypted_payload"),
                                rs.getString("key_version")
                        )
                ).body(),
                registrationId
        );

        return extractToken(body, "&token=");
    }

    private String extractToken(
            String body,
            String prefix
    ) {

        assertNotNull(body);

        int position = body.indexOf(prefix);

        assertTrue(position >= 0);

        int start = position + prefix.length();

        return body.substring(start, start + 43);
    }

    private UUID createUser(
            String email,
            String passwordHash
    ) {

        UUID id = UUID.randomUUID();

        jdbc.update(
                """
                        INSERT INTO public.users (
                            id,
                            email,
                            password_hash,
                            full_name,
                            status,
                            email_verified_at
                        )
                        VALUES (?, ?, ?, 'Usuario Teste', 'ACTIVE', now())
                        """,
                id,
                email,
                passwordHash
        );

        return id;
    }

    private void assertOwner(
            UUID tenantId,
            UUID userId
    ) {

        assertEquals(
                1L,
                count(
                        """
                                SELECT COUNT(*)
                                FROM public.tenant_memberships
                                WHERE tenant_id = ?
                                  AND user_id = ?
                                  AND role = 'TENANT_OWNER'
                                  AND status = 'ACTIVE'
                                """,
                        tenantId,
                        userId
                )
        );

        assertEquals(
                1L,
                count(
                        """
                                SELECT COUNT(*)
                                FROM public.tenant_access_assignments a
                                JOIN public.access_roles r
                                  ON r.id = a.role_id
                                 AND r.tenant_id = a.tenant_id
                                WHERE a.tenant_id = ?
                                  AND a.user_id = ?
                                  AND r.code = 'TENANT_OWNER'
                                """,
                        tenantId,
                        userId
                )
        );
    }

    private long count(String sql, Object... arguments) {

        Long result = jdbc.queryForObject(
                sql,
                Long.class,
                arguments
        );

        return result == null ? 0 : result;
    }

    private String randomEmail() {
        return UUID.randomUUID() + "@example.com";
    }

    private static String generateNotificationKey() {

        byte[] bytes = new byte[32];

        new SecureRandom().nextBytes(bytes);

        return Base64.getEncoder()
                .encodeToString(bytes);
    }
}
