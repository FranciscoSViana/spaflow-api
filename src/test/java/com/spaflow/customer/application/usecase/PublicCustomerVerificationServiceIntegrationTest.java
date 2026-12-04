package com.spaflow.customer.application.usecase;

import com.spaflow.customer.application.port.out
        .OtpNotificationOutboxRepositoryPort;
import com.spaflow.customer.domain.model.VerificationChannel;
import com.spaflow.shared.support.RateLimitTestSupport;
import com.spaflow.shared.support.TestJwtKeys;
import com.spaflow.tenant.application.usecase.FindPublicTenantUseCase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.Base64;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@Testcontainers
@SpringBootTest(properties = {
        "spaflow.public-booking.verification.outbox.enabled=false",
        "spaflow.public-booking.verification.resend-cooldown=PT60S",
        "spaflow.public-booking.verification.otp-ttl=PT5M",
        "spaflow.public-booking.verification.token-ttl=PT10M"
})
@DirtiesContext(
        classMode = DirtiesContext.ClassMode.AFTER_CLASS
)
class PublicCustomerVerificationServiceIntegrationTest {

    private static final String SLUG = "spa-atomicidade";
    private static final String OTHER_SLUG = "spa-outro";

    private static final String EMAIL = "cliente@example.com";
    private static final String PHONE = "+5511999999999";

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {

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
                "spaflow.public-booking.verification.hmac-secret-base64",
                () -> testKey((byte) 1)
        );

        registry.add(
                "spaflow.public-booking.verification.outbox-key-base64",
                () -> testKey((byte) 2)
        );

        RateLimitTestSupport.registerOtpTestProperties(registry);

        TestJwtKeys.register(registry);
    }

    private static String testKey(byte value) {

        byte[] bytes = new byte[32];

        java.util.Arrays.fill(bytes, value);

        return Base64.getEncoder().encodeToString(bytes);
    }

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PublicCustomerVerificationService service;

    @MockitoBean
    private FindPublicTenantUseCase tenantFinder;

    @MockitoSpyBean
    private OtpNotificationOutboxRepositoryPort outbox;

    @MockitoSpyBean
    private OtpPayloadCryptoService payloadCrypto;

    @MockitoSpyBean
    private OtpCryptoService crypto;

    private UUID tenantId;
    private UUID otherTenantId;

    @BeforeEach
    void setUp() {

        jdbc.update("DELETE FROM otp_notification_outbox");
        jdbc.update("DELETE FROM public_customer_verifications");
        jdbc.execute("DELETE FROM rate_limit_counters");

        tenantId = createTenant();
        otherTenantId = createTenant();

        when(tenantFinder.execute(SLUG))
                .thenReturn(publicTenant(tenantId, SLUG));

        when(tenantFinder.execute(OTHER_SLUG))
                .thenReturn(publicTenant(otherTenantId, OTHER_SLUG));
    }

    private UUID createTenant() {

        UUID id = UUID.randomUUID();

        jdbc.update("""
                        INSERT INTO tenants (id, name, slug)
                        VALUES (?, ?, ?)
                        """,
                id,
                "Spa Integration Test",
                "spa-test-" + id
        );

        return id;
    }

    private FindPublicTenantUseCase.PublicTenant publicTenant(
            UUID id,
            String slug
    ) {

        return new FindPublicTenantUseCase.PublicTenant(
                id,
                slug,
                "Spa Test",
                null,
                null,
                null,
                "America/Sao_Paulo"
        );
    }

    private PublicCustomerVerificationService.StartResult start() {

        return service.start(
                SLUG,
                new PublicCustomerVerificationService.StartCommand(
                        "Cliente Teste",
                        EMAIL,
                        PHONE,
                        VerificationChannel.EMAIL
                )
        );
    }

    private Map<String, Object> verification(UUID id) {

        return jdbc.queryForMap("""
                        SELECT *
                        FROM public_customer_verifications
                        WHERE id = ?
                          AND tenant_id = ?
                        """,
                id,
                tenantId
        );
    }

    private Map<String, Object> pendingNotification(UUID id) {

        return jdbc.queryForMap("""
                        SELECT *
                        FROM otp_notification_outbox
                        WHERE verification_id = ?
                          AND tenant_id = ?
                          AND status = 'PENDING'
                        """,
                id,
                tenantId
        );
    }

    private long verificationCount() {

        return jdbc.queryForObject("""
                        SELECT COUNT(*)
                        FROM public_customer_verifications
                        WHERE tenant_id = ?
                        """,
                Long.class,
                tenantId
        );
    }

    private long notificationCount() {

        return jdbc.queryForObject("""
                        SELECT COUNT(*)
                        FROM otp_notification_outbox
                        WHERE tenant_id = ?
                        """,
                Long.class,
                tenantId
        );
    }

    private long notificationCount(UUID id, String status) {

        return jdbc.queryForObject("""
                        SELECT COUNT(*)
                        FROM otp_notification_outbox
                        WHERE verification_id = ?
                          AND tenant_id = ?
                          AND status = ?
                        """,
                Long.class,
                id,
                tenantId,
                status
        );
    }

    private String currentCode(UUID id) {

        var notification = pendingNotification(id);

        String plaintext = payloadCrypto.decrypt(
                tenantId,
                (UUID) notification.get("id"),
                (String) notification.get("encrypted_payload")
        );

        return plaintext.split("\n", 2)[0];
    }

    private void allowResend(UUID id) {

        jdbc.update("""
                        UPDATE public_customer_verifications
                        SET last_sent_at =
                            clock_timestamp() - INTERVAL '120 seconds'
                        WHERE id = ?
                          AND tenant_id = ?
                        """,
                id,
                tenantId
        );
    }

    private void failOutboxEnqueue() {

        doThrow(
                new DataAccessResourceFailureException(
                        "Simulated outbox failure"
                )
        )
                .when(outbox)
                .enqueue(
                        any(UUID.class),
                        any(UUID.class),
                        any(UUID.class),
                        any(VerificationChannel.class),
                        anyString(),
                        anyString(),
                        any(java.time.Instant.class)
                );
    }

    // CT01 — Commit do desafio e do outbox

    @Test
    void shouldPersistVerificationAndOutboxAtomically() {

        var result = start();

        assertThat(result.verificationId()).isNotNull();
        assertThat(result.channel()).isEqualTo(
                VerificationChannel.EMAIL
        );

        assertThat(verificationCount()).isEqualTo(1);
        assertThat(notificationCount()).isEqualTo(1);

        var verification = verification(result.verificationId());
        var notification = pendingNotification(result.verificationId());

        assertThat(verification.get("tenant_id"))
                .isEqualTo(tenantId);

        assertThat(verification.get("email"))
                .isEqualTo(EMAIL);

        assertThat(verification.get("email_code_hash"))
                .isNotNull();

        assertThat(verification.get("sms_code_hash"))
                .isNull();

        assertThat(notification.get("verification_id"))
                .isEqualTo(result.verificationId());

        assertThat(notification.get("status"))
                .isEqualTo("PENDING");
    }

    // CT02 — Rollback quando o outbox falha

    @Test
    void shouldRollbackVerificationWhenOutboxFails() {

        failOutboxEnqueue();

        assertThatThrownBy(this::start)
                .isInstanceOf(
                        DataAccessResourceFailureException.class
                )
                .hasMessageContaining(
                        "Simulated outbox failure"
                );

        assertThat(verificationCount()).isZero();
        assertThat(notificationCount()).isZero();
    }

    // CT03 — Rollback quando a criptografia falha

    @Test
    void shouldRollbackVerificationWhenEncryptionFails() {

        doThrow(new IllegalStateException("Simulated crypto failure"))
                .when(payloadCrypto)
                .encrypt(
                        any(UUID.class),
                        any(UUID.class),
                        anyString()
                );

        assertThatThrownBy(this::start)
                .isInstanceOf(IllegalStateException.class);

        assertThat(verificationCount()).isZero();
        assertThat(notificationCount()).isZero();
    }

    // CT04 — Reenvio válido

    @Test
    void shouldReplaceCodeAndCancelPreviousNotification() {

        doReturn("123456", "654321")
                .when(crypto)
                .generateCode();

        UUID id = start().verificationId();

        Object previousHash =
                verification(id).get("email_code_hash");

        UUID previousNotificationId =
                (UUID) pendingNotification(id).get("id");

        allowResend(id);

        assertThat(service.resend(SLUG, id)).isTrue();

        var updated = verification(id);

        assertThat(updated.get("email_code_hash"))
                .isNotEqualTo(previousHash);

        assertThat(updated.get("resend_count"))
                .isEqualTo(1);

        assertThat(updated.get("attempts"))
                .isEqualTo(0);

        assertThat(notificationCount(id, "CANCELLED"))
                .isEqualTo(1);

        assertThat(notificationCount(id, "PENDING"))
                .isEqualTo(1);

        assertThat(pendingNotification(id).get("id"))
                .isNotEqualTo(previousNotificationId);

        assertThat(currentCode(id)).isEqualTo("654321");
    }

    // CT05 — Rollback do reenvio

    @Test
    void shouldRollbackResendWhenOutboxFails() {

        UUID id = start().verificationId();

        allowResend(id);

        var previousVerification = verification(id);
        var previousNotification = pendingNotification(id);

        failOutboxEnqueue();

        assertThatThrownBy(
                () -> service.resend(SLUG, id)
        )
                .isInstanceOf(
                        DataAccessResourceFailureException.class
                )
                .hasMessageContaining(
                        "Simulated outbox failure"
                );

        assertThat(verification(id))
                .isEqualTo(previousVerification);

        assertThat(pendingNotification(id))
                .isEqualTo(previousNotification);

        assertThat(notificationCount())
                .isEqualTo(1);

        assertThat(notificationCount(id, "CANCELLED"))
                .isZero();
    }

    // CT06 — Cooldown

    @Test
    void shouldRejectResendDuringCooldown() {

        UUID id = start().verificationId();

        var previous = verification(id);

        assertThat(service.resend(SLUG, id)).isFalse();

        assertThat(verification(id)).isEqualTo(previous);

        assertThat(notificationCount()).isEqualTo(1);
    }

    // CT07 — Limite de reenvios

    @Test
    void shouldRejectResendAfterMaximumResends() {

        UUID id = start().verificationId();

        for (int i = 0; i < 3; i++) {

            allowResend(id);

            assertThat(service.resend(SLUG, id))
                    .isTrue();
        }

        allowResend(id);

        assertThat(service.resend(SLUG, id)).isFalse();

        assertThat(verification(id).get("resend_count"))
                .isEqualTo(3);

        assertThat(notificationCount(id, "CANCELLED"))
                .isEqualTo(3);

        assertThat(notificationCount(id, "PENDING"))
                .isEqualTo(1);
    }

    // CT08 — Emissão e persistência segura do token

    @Test
    void shouldIssueVerificationToken() {

        UUID id = start().verificationId();

        String code = currentCode(id);

        var result = service.verify(SLUG, id, code);

        assertThat(result.verified()).isTrue();

        assertThat(result.verificationToken())
                .isNotBlank();

        assertThat(result.tokenExpiresAt())
                .isNotNull();

        var persisted = verification(id);

        assertThat(persisted.get("email_verified_at"))
                .isNotNull();

        assertThat(persisted.get("sms_verified_at"))
                .isNull();

        assertThat(persisted.get("verification_token_hash"))
                .isEqualTo(
                        crypto.hashToken(
                                result.verificationToken()
                        )
                )
                .isNotEqualTo(result.verificationToken());
    }

    // CT09 — Cancelamento do outbox após verificação

    @Test
    void shouldCancelPendingNotificationAfterVerification() {

        UUID id = start().verificationId();

        assertThat(service.verify(
                SLUG,
                id,
                currentCode(id)
        ).verified()).isTrue();

        assertThat(notificationCount(id, "PENDING"))
                .isZero();

        assertThat(notificationCount(id, "CANCELLED"))
                .isEqualTo(1);
    }

    // CT10 — Commit de tentativa inválida

    @Test
    void shouldCommitFailedVerificationAttempt() {

        UUID id = start().verificationId();

        String code = currentCode(id);

        String invalidCode = code.equals("000000")
                ? "111111"
                : "000000";

        var result = service.verify(
                SLUG,
                id,
                invalidCode
        );

        assertThat(result.verified()).isFalse();

        assertThat(result.verificationToken()).isNull();

        assertThat(verification(id).get("attempts"))
                .isEqualTo(1);

        assertThat(notificationCount(id, "PENDING"))
                .isEqualTo(1);
    }

    // CT11 — Isolamento entre tenants

    @Test
    void shouldRejectVerificationFromAnotherTenant() {

        UUID id = start().verificationId();

        String code = currentCode(id);

        var previous = verification(id);

        assertThat(service.verify(
                OTHER_SLUG,
                id,
                code
        ).verified()).isFalse();

        assertThat(service.resend(OTHER_SLUG, id))
                .isFalse();

        assertThat(verification(id)).isEqualTo(previous);

        assertThat(notificationCount()).isEqualTo(1);
    }

    // CT12 — Reenvios concorrentes

    @Test
    void shouldAllowOnlyOneConcurrentResend() throws Exception {

        UUID id = start().verificationId();

        allowResend(id);

        long successes = concurrentSuccesses(
                () -> service.resend(SLUG, id)
        );

        assertThat(successes).isEqualTo(1);

        assertThat(verification(id).get("resend_count"))
                .isEqualTo(1);

        assertThat(notificationCount(id, "PENDING"))
                .isEqualTo(1);

        assertThat(notificationCount(id, "CANCELLED"))
                .isEqualTo(1);
    }

    // CT13 — Verificações concorrentes

    @Test
    void shouldIssueOnlyOneTokenDuringConcurrentVerification()
            throws Exception {

        UUID id = start().verificationId();

        String code = currentCode(id);

        long successes = concurrentSuccesses(
                () -> service.verify(SLUG, id, code).verified()
        );

        assertThat(successes).isEqualTo(1);

        assertThat(verification(id).get("verification_token_hash"))
                .isNotNull();

        assertThat(notificationCount(id, "PENDING"))
                .isZero();
    }

    // CT14 — Proteção criptográfica do payload

    @Test
    void shouldPersistEncryptedPayloadInsteadOfPlaintext() {

        UUID id = start().verificationId();

        var notification = pendingNotification(id);

        String encrypted =
                (String) notification.get("encrypted_payload");

        UUID notificationId =
                (UUID) notification.get("id");

        String plaintext = payloadCrypto.decrypt(
                tenantId,
                notificationId,
                encrypted
        );

        String[] parts = plaintext.split("\n", 2);

        assertThat(parts).hasSize(2);

        assertThat(parts[0]).matches("\\d{6}");

        assertThat(parts[1]).isEqualTo(EMAIL);

        assertThat(encrypted)
                .isNotEqualTo(plaintext)
                .doesNotContain(EMAIL);

        assertThat(verification(id).get("email_code_hash"))
                .isEqualTo(
                        crypto.hashCode(
                                tenantId,
                                id,
                                VerificationChannel.EMAIL.name(),
                                parts[0]
                        )
                )
                .isNotEqualTo(parts[0]);
    }

    // CT15 — Rollback da verificação quando cancelamento falha

    @Test
    void shouldRollbackTokenWhenOutboxCancellationFails() {

        UUID id = start().verificationId();

        String code = currentCode(id);

        var previous = verification(id);

        doThrow(
                new DataAccessResourceFailureException(
                        "Cancellation failure"
                )
        )
                .when(outbox)
                .cancelPending(tenantId, id);

        assertThatThrownBy(
                () -> service.verify(SLUG, id, code)
        )
                .isInstanceOf(
                        DataAccessResourceFailureException.class
                )
                .hasMessageContaining(
                        "Cancellation failure"
                );

        assertThat(verification(id))
                .isEqualTo(previous);

        assertThat(notificationCount(id, "PENDING"))
                .isEqualTo(1);
    }

    // CT16 — Falha real de constraint no PostgreSQL

    @Test
    void shouldRollbackVerificationOnDatabaseConstraintViolation() {

        // O payload vazio viola ck_otp_outbox_payload.
        doReturn("")
                .when(payloadCrypto)
                .encrypt(
                        any(UUID.class),
                        any(UUID.class),
                        anyString()
                );

        assertThatThrownBy(this::start)
                .isInstanceOf(
                        org.springframework.dao.DataIntegrityViolationException.class
                );

        assertThat(verificationCount()).isZero();
        assertThat(notificationCount()).isZero();
    }

    // CT17 — Evitar repetição do OTP durante o reenvio

    @Test
    void shouldGenerateDifferentCodeWhenResendRepeatsPreviousOtp() {

        doReturn(
                "123456",
                "123456",
                "654321"
        )
                .when(crypto)
                .generateCode();

        UUID verificationId =
                start().verificationId();

        assertThat(currentCode(verificationId))
                .isEqualTo("123456");

        allowResend(verificationId);

        assertThat(
                service.resend(SLUG, verificationId)
        ).isTrue();

        assertThat(currentCode(verificationId))
                .isEqualTo("654321");

        verify(crypto, times(3))
                .generateCode();

        assertThat(verification(verificationId))
                .containsEntry("resend_count", 1)
                .containsEntry("attempts", 0);

        assertThat(
                notificationCount(
                        verificationId,
                        "CANCELLED"
                )
        ).isEqualTo(1);

        assertThat(
                notificationCount(
                        verificationId,
                        "PENDING"
                )
        ).isEqualTo(1);

        var invalidResult = service.verify(
                SLUG,
                verificationId,
                "123456"
        );

        assertThat(invalidResult.verified())
                .isFalse();

        var validResult = service.verify(
                SLUG,
                verificationId,
                "654321"
        );

        assertThat(validResult.verified())
                .isTrue();

        assertThat(validResult.verificationToken())
                .isNotBlank();
    }

    @Test
    void shouldRejectResendAfterSuccessfulVerification() {

        UUID id = start().verificationId();

        String code = currentCode(id);

        var result = service.verify(
                SLUG,
                id,
                code
        );

        assertThat(result.verified()).isTrue();

        assertThat(result.verificationToken())
                .isNotBlank();

        // Elimina o cooldown como motivo da rejeição.
        allowResend(id);

        var previous = verification(id);

        long previousNotifications =
                notificationCount();

        boolean accepted = service.resend(
                SLUG,
                id
        );

        assertThat(accepted).isFalse();

        assertThat(verification(id))
                .isEqualTo(previous);

        assertThat(notificationCount())
                .isEqualTo(previousNotifications);

        assertThat(notificationCount(id, "PENDING"))
                .isZero();

        assertThat(notificationCount(id, "CANCELLED"))
                .isEqualTo(1);
    }

    @Test
    void shouldRejectCorrectOtpAfterExpiration() {

        UUID id = start().verificationId();

        String code = currentCode(id);

        // Simula uma verificacao criada ha dez minutos,
        // com validade original de cinco minutos.
        int updated = jdbc.update("""
                        UPDATE public_customer_verifications
                        SET created_at =
                                statement_timestamp()
                                - INTERVAL '10 minutes',
                            last_sent_at =
                                statement_timestamp()
                                - INTERVAL '10 minutes',
                            expires_at =
                                statement_timestamp()
                                - INTERVAL '5 minutes'
                        WHERE id = ?
                          AND tenant_id = ?
                        """,
                id,
                tenantId
        );

        assertThat(updated).isEqualTo(1);

        // Confirma que a verificacao esta expirada
        // sem violar a integridade temporal.
        Boolean expired = jdbc.queryForObject("""
                        SELECT expires_at <= clock_timestamp()
                           AND expires_at > created_at
                        FROM public_customer_verifications
                        WHERE id = ?
                          AND tenant_id = ?
                        """,
                Boolean.class,
                id,
                tenantId
        );

        assertThat(expired).isTrue();

        var previous = verification(id);

        // Executa a verificacao com o codigo correto,
        // mas fora do prazo de validade.
        var result = service.verify(
                SLUG,
                id,
                code
        );

        assertThat(result.verified())
                .isFalse();

        assertThat(result.verificationToken())
                .isNull();

        assertThat(result.tokenExpiresAt())
                .isNull();

        var persisted = verification(id);

        // Nenhuma alteracao indevida deve ocorrer.
        assertThat(persisted)
                .isEqualTo(previous);

        assertThat(persisted.get("email_verified_at"))
                .isNull();

        assertThat(persisted.get("verification_token_hash"))
                .isNull();

        assertThat(persisted.get("token_expires_at"))
                .isNull();

        assertThat(persisted.get("consumed_at"))
                .isNull();

        assertThat(persisted.get("attempts"))
                .isEqualTo(0);
    }

    @Test
    void shouldSerializeConcurrentVerificationAndResend()
            throws Exception {

        UUID id = start().verificationId();

        String originalCode = currentCode(id);

        allowResend(id);

        var executor = Executors.newFixedThreadPool(2);

        var ready = new CountDownLatch(2);

        var startSignal = new CountDownLatch(1);

        try {

            var verificationFuture = executor.submit(() -> {

                ready.countDown();

                if (!startSignal.await(
                        10,
                        TimeUnit.SECONDS
                )) {

                    throw new IllegalStateException(
                            "Timeout aguardando verificação"
                    );
                }

                return service.verify(
                        SLUG,
                        id,
                        originalCode
                );
            });

            var resendFuture = executor.submit(() -> {

                ready.countDown();

                if (!startSignal.await(
                        10,
                        TimeUnit.SECONDS
                )) {

                    throw new IllegalStateException(
                            "Timeout aguardando reenvio"
                    );
                }

                return service.resend(
                        SLUG,
                        id
                );
            });

            assertThat(
                    ready.await(10, TimeUnit.SECONDS)
            ).isTrue();

            startSignal.countDown();

            var verificationResult =
                    verificationFuture.get(
                            20,
                            TimeUnit.SECONDS
                    );

            boolean resendAccepted =
                    resendFuture.get(
                            20,
                            TimeUnit.SECONDS
                    );

            boolean verified =
                    verificationResult.verified();

            // Exatamente uma operação deve vencer.
            assertThat(verified ^ resendAccepted)
                    .isTrue();

            var persisted = verification(id);

            if (verified) {

                assertThat(
                        verificationResult.verificationToken()
                ).isNotBlank();

                assertThat(
                        persisted.get("verification_token_hash")
                ).isEqualTo(
                        crypto.hashToken(
                                verificationResult.verificationToken()
                        )
                );

                assertThat(
                        persisted.get("email_verified_at")
                ).isNotNull();

                assertThat(
                        persisted.get("resend_count")
                ).isEqualTo(0);

                assertThat(
                        notificationCount(id, "PENDING")
                ).isZero();

                assertThat(
                        notificationCount(id, "CANCELLED")
                ).isEqualTo(1);

            } else {

                assertThat(resendAccepted)
                        .isTrue();

                assertThat(
                        verificationResult.verificationToken()
                ).isNull();

                assertThat(
                        persisted.get("verification_token_hash")
                ).isNull();

                assertThat(
                        persisted.get("email_verified_at")
                ).isNull();

                assertThat(
                        persisted.get("resend_count")
                ).isEqualTo(1);

                assertThat(
                        persisted.get("attempts")
                ).isEqualTo(1);

                assertThat(
                        notificationCount(id, "PENDING")
                ).isEqualTo(1);

                assertThat(
                        notificationCount(id, "CANCELLED")
                ).isEqualTo(1);

                String replacementCode =
                        currentCode(id);

                assertThat(replacementCode)
                        .isNotEqualTo(originalCode);

                var replacementResult =
                        service.verify(
                                SLUG,
                                id,
                                replacementCode
                        );

                assertThat(
                        replacementResult.verified()
                ).isTrue();

                assertThat(
                        replacementResult.verificationToken()
                ).isNotBlank();

                assertThat(
                        notificationCount(id, "PENDING")
                ).isZero();
            }

        } finally {

            startSignal.countDown();

            executor.shutdownNow();
        }
    }

    private long concurrentSuccesses(Callable<Boolean> operation) throws Exception {

        var executor = Executors.newFixedThreadPool(2);

        var ready = new CountDownLatch(2);
        var startSignal = new CountDownLatch(1);

        Callable<Boolean> task = () -> {

            ready.countDown();

            if (!startSignal.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException(
                        "Timeout aguardando início"
                );
            }

            return operation.call();
        };

        try {

            var first = executor.submit(task);
            var second = executor.submit(task);

            assertThat(
                    ready.await(10, TimeUnit.SECONDS)
            ).isTrue();

            startSignal.countDown();

            boolean firstResult =
                    first.get(20, TimeUnit.SECONDS);

            boolean secondResult =
                    second.get(20, TimeUnit.SECONDS);

            return (firstResult ? 1 : 0)
                    + (secondResult ? 1 : 0);

        } finally {

            startSignal.countDown();

            executor.shutdownNow();
        }
    }
}