package com.spaflow.customer.adapter.out.persistence;

import com.spaflow.customer.application.port.out.CustomerVerificationRepositoryPort;
import com.spaflow.customer.application.port.out.OtpNotificationDispatchPort;
import com.spaflow.customer.application.port.out.OtpNotificationOutboxRepositoryPort;
import com.spaflow.customer.domain.model.OtpNotification;
import com.spaflow.customer.domain.model.VerificationChannel;
import com.spaflow.shared.support.TestJwtKeys;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
@SpringBootTest(properties = {
        "spaflow.booking.expiration.enabled=false",
        "spaflow.public-booking.verification.outbox.enabled=false"
})
@DirtiesContext(
        classMode = DirtiesContext.ClassMode.AFTER_CLASS
)
class JdbcOtpNotificationDispatchAdapterIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17");

    @DynamicPropertySource
    static void configureDatabase(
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
    private JdbcTemplate jdbc;

    @Autowired
    private CustomerVerificationRepositoryPort verificationRepository;

    @Autowired
    private OtpNotificationOutboxRepositoryPort outbox;

    @Autowired
    private OtpNotificationDispatchPort dispatch;

    private UUID tenantId;
    private UUID verificationId;
    private UUID notificationId;

    private static final Duration LEASE =
            Duration.ofSeconds(30);

    @BeforeEach
    void setUp() {
        tenantId = UUID.randomUUID();
        verificationId = UUID.randomUUID();
        notificationId = UUID.randomUUID();

        insertTenant();

        verificationRepository.create(
                verificationId,
                tenantId,
                "Cliente Teste",
                "cliente@example.com",
                "+5511999999999",
                VerificationChannel.EMAIL,
                "a".repeat(64),
                Instant.now().plusSeconds(300)
        );

        outbox.enqueue(
                notificationId,
                tenantId,
                verificationId,
                VerificationChannel.EMAIL,
                "encrypted-test-payload",
                "v1",
                Instant.now().plusSeconds(300)
        );
    }

    private void insertTenant() {
        jdbc.update(
                """
                        INSERT INTO tenants (
                            id, name, slug, status,
                            created_at, updated_at
                        )
                        VALUES (?, ?, ?, 'ACTIVE', now(), now())
                        """,
                tenantId,
                "Spa Teste",
                "spa-" + tenantId
        );
    }

    @AfterEach
    void cleanUp() {
        jdbc.update(
                """
                        DELETE FROM otp_notification_outbox
                        WHERE tenant_id = ?
                        """,
                tenantId
        );

        jdbc.update(
                """
                        DELETE FROM public_customer_verifications
                        WHERE tenant_id = ?
                        """,
                tenantId
        );

        jdbc.update(
                "DELETE FROM tenants WHERE id = ?",
                tenantId
        );
    }

    private String status() {
        return jdbc.queryForObject(
                """
                        SELECT status
                        FROM otp_notification_outbox
                        WHERE id = ?
                        """,
                String.class,
                notificationId
        );
    }

    private int attempts() {
        return jdbc.queryForObject(
                """
                        SELECT attempts
                        FROM otp_notification_outbox
                        WHERE id = ?
                        """,
                Integer.class,
                notificationId
        );
    }

    private OtpNotification claimOne() {
        List<OtpNotification> result =
                dispatch.claim(1, LEASE);

        assertEquals(1, result.size());
        assertEquals(notificationId, result.getFirst().id());

        return result.getFirst();
    }

    private void expireLease() {
        jdbc.update(
                """
                        UPDATE otp_notification_outbox
                        SET locked_until =
                            clock_timestamp() - INTERVAL '1 second'
                        WHERE id = ?
                        """,
                notificationId
        );
    }

    private void expireNotification() {
        jdbc.update(
                """
                        UPDATE otp_notification_outbox
                        SET expires_at =
                            clock_timestamp() - INTERVAL '1 second'
                        WHERE id = ?
                        """,
                notificationId
        );
    }

    private void exhaustAttempts() {
        jdbc.update(
                """
                        UPDATE otp_notification_outbox
                        SET attempts = max_attempts
                        WHERE id = ?
                        """,
                notificationId
        );
    }

    private void assertLockReleased() {
        Boolean released = jdbc.queryForObject(
                """
                        SELECT claim_token IS NULL
                           AND locked_until IS NULL
                        FROM otp_notification_outbox
                        WHERE id = ?
                        """,
                Boolean.class,
                notificationId
        );

        assertEquals(Boolean.TRUE, released);
    }

    // CT01 — Claim de notificação pendente

    @Test
    void shouldClaimPendingNotification() {
        OtpNotification notification = claimOne();

        assertEquals("PROCESSING", status());
        assertEquals(1, attempts());
        assertEquals(1, notification.attempts());

        assertNotNull(notification.claimToken());
        assertNotNull(notification.lockedUntil());

        assertTrue(
                notification.lockedUntil()
                        .isAfter(Instant.now())
        );
    }

    // CT02 — Não selecionar OTP expirado

    @Test
    void shouldNotClaimExpiredNotification() {
        expireNotification();

        assertTrue(dispatch.claim(1, LEASE).isEmpty());
        assertEquals("PENDING", status());
        assertEquals(0, attempts());
    }

    // CT03 — Não selecionar retentativa futura

    @Test
    void shouldNotClaimFutureNotification() {
        jdbc.update(
                """
                        UPDATE otp_notification_outbox
                        SET next_attempt_at =
                            clock_timestamp() + INTERVAL '1 minute'
                        WHERE id = ?
                        """,
                notificationId
        );

        assertTrue(dispatch.claim(1, LEASE).isEmpty());
        assertEquals("PENDING", status());
    }

    // CT04 — Concorrência entre dois workers

    @Test
    void shouldAllowOnlyOneConcurrentClaim()
            throws Exception {

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

        Callable<List<OtpNotification>> task = () -> {
            ready.countDown();

            if (!start.await(5, TimeUnit.SECONDS)) {
                throw new IllegalStateException(
                        "Timeout aguardando início"
                );
            }

            return dispatch.claim(1, LEASE);
        };

        try {
            Future<List<OtpNotification>> first =
                    executor.submit(task);

            Future<List<OtpNotification>> second =
                    executor.submit(task);

            assertTrue(
                    ready.await(5, TimeUnit.SECONDS)
            );

            start.countDown();

            List<OtpNotification> firstResult =
                    first.get(10, TimeUnit.SECONDS);

            List<OtpNotification> secondResult =
                    second.get(10, TimeUnit.SECONDS);

            assertEquals(
                    1,
                    firstResult.size() + secondResult.size()
            );

            assertEquals("PROCESSING", status());
            assertEquals(1, attempts());

        } finally {
            start.countDown();
            executor.shutdownNow();

            assertTrue(
                    executor.awaitTermination(
                            10, TimeUnit.SECONDS
                    )
            );
        }
    }

    // CT05 — Finalização com token válido

    @Test
    void shouldMarkNotificationAsSent() {
        OtpNotification notification = claimOne();

        assertTrue(
                dispatch.markSent(
                        notification.id(),
                        notification.claimToken()
                )
        );

        assertEquals("SENT", status());
        assertLockReleased();

        Boolean sentAtPresent = jdbc.queryForObject(
                """
                        SELECT sent_at IS NOT NULL
                        FROM otp_notification_outbox
                        WHERE id = ?
                        """,
                Boolean.class,
                notificationId
        );

        assertEquals(Boolean.TRUE, sentAtPresent);
    }

    // CT06 — Token de processamento incorreto

    @Test
    void shouldRejectInvalidClaimToken() {
        claimOne();

        assertFalse(
                dispatch.markSent(
                        notificationId,
                        UUID.randomUUID()
                )
        );

        assertEquals("PROCESSING", status());
    }

    // CT07 — Lease expirado

    @Test
    void shouldRejectExpiredLease() {
        OtpNotification notification = claimOne();

        expireLease();

        assertFalse(
                dispatch.markSent(
                        notification.id(),
                        notification.claimToken()
                )
        );

        assertEquals("PROCESSING", status());
    }

    // CT08 — Agendamento de nova tentativa

    @Test
    void shouldScheduleRetry() {
        OtpNotification notification = claimOne();

        assertTrue(
                dispatch.scheduleRetry(
                        notification.id(),
                        notification.claimToken(),
                        Instant.now().plusSeconds(10),
                        "PROVIDER_UNAVAILABLE"
                )
        );

        assertEquals("PENDING", status());
        assertEquals(1, attempts());
        assertLockReleased();

        assertTrue(dispatch.claim(1, LEASE).isEmpty());
    }

    // CT09 — Tentativas esgotadas

    @Test
    void shouldFailWhenAttemptsAreExhausted() {
        OtpNotification notification = claimOne();

        exhaustAttempts();

        assertTrue(
                dispatch.scheduleRetry(
                        notification.id(),
                        notification.claimToken(),
                        Instant.now().plusSeconds(10),
                        "PROVIDER_UNAVAILABLE"
                )
        );

        assertEquals("FAILED", status());
        assertLockReleased();
    }

    // CT10 — Recuperação de processamento abandonado

    @Test
    void shouldRecoverExpiredClaim() {
        claimOne();

        expireLease();

        assertEquals(
                1,
                dispatch.recoverExpiredClaims()
        );

        assertEquals("PENDING", status());
        assertEquals(1, attempts());
        assertLockReleased();
    }

    // CT11 — Recuperação sem tentativas disponíveis

    @Test
    void shouldFailAbandonedExhaustedNotification() {
        claimOne();

        exhaustAttempts();
        expireLease();

        assertEquals(
                1,
                dispatch.recoverExpiredClaims()
        );

        assertEquals("FAILED", status());
        assertLockReleased();
    }

    // CT12 — Cancelamento de OTP expirado

    @Test
    void shouldCancelExpiredNotification() {
        expireNotification();

        assertEquals(
                1,
                dispatch.cancelExpiredNotifications()
        );

        assertEquals("CANCELLED", status());
        assertLockReleased();
    }

    // CT13 — Worker antigo perde propriedade

    @Test
    void shouldRejectOldWorkerAfterNewClaim() {
        OtpNotification first = claimOne();

        expireLease();

        assertEquals(
                1,
                dispatch.recoverExpiredClaims()
        );

        OtpNotification second = claimOne();

        assertNotEquals(
                first.claimToken(),
                second.claimToken()
        );

        assertEquals(2, attempts());

        assertFalse(
                dispatch.markSent(
                        first.id(),
                        first.claimToken()
                )
        );

        assertTrue(
                dispatch.markSent(
                        second.id(),
                        second.claimToken()
                )
        );

        assertEquals("SENT", status());
    }

    // CT14 — Constraint de processamento

    @Test
    void shouldRejectProcessingWithoutClaimToken() {
        assertThrows(
                DataIntegrityViolationException.class,
                () -> jdbc.update(
                        """
                                UPDATE otp_notification_outbox
                                SET status = 'PROCESSING'
                                WHERE id = ?
                                """,
                        notificationId
                )
        );

        assertEquals("PENDING", status());
    }

    // CT15 — Retry posterior à expiração

    @Test
    void shouldCancelRetryBeyondExpiration() {
        OtpNotification notification = claimOne();

        assertTrue(
                dispatch.scheduleRetry(
                        notification.id(),
                        notification.claimToken(),
                        notification.expiresAt()
                                .plusSeconds(10),
                        "PROVIDER_UNAVAILABLE"
                )
        );

        assertEquals("CANCELLED", status());
        assertLockReleased();
    }
}
