package com.spaflow.customer.integration.otp;

import com.spaflow.customer.adapter.in.scheduler.OtpNotificationScheduler;
import com.spaflow.customer.domain.model.VerificationChannel;
import com.spaflow.customer.integration.otp.support.OtpIntegrationTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
@SpringBootTest(properties = {
        "spaflow.public-booking.verification.outbox.scheduler-enabled=false"
})
@DirtiesContext(
        classMode = DirtiesContext.ClassMode.AFTER_CLASS
)
class OtpEndToEndIntegrationTest
        extends OtpIntegrationTestSupport {

    // CT01 — Solicitação OTP por e-mail

    @Test
    void shouldPersistEmailVerificationAndOutbox()
            throws Exception {

        assertSchedulerDisabled();

        var result = start(
                VerificationChannel.EMAIL
        );

        assertPending(
                result.verificationId(),
                VerificationChannel.EMAIL
        );

        mailpit.assertNoMessages();

        sms.assertRequestCount(0);
    }

    // CT02 — Entrega SMTP

    @Test
    void shouldDeliverEmailOtpThroughWorker()
            throws Exception {

        var result = start(
                VerificationChannel.EMAIL
        );

        worker.process();

        String code = mailpit.awaitOtp(EMAIL);

        assertDelivered(
                result.verificationId(),
                VerificationChannel.EMAIL,
                code
        );

        sms.assertRequestCount(0);
    }

    // CT03 — Verificação do OTP recebido por e-mail

    @Test
    void shouldVerifyOtpReceivedByEmail()
            throws Exception {

        var result = start(
                VerificationChannel.EMAIL
        );

        worker.process();

        String code = mailpit.awaitOtp(EMAIL);

        assertDelivered(
                result.verificationId(),
                VerificationChannel.EMAIL,
                code
        );

        assertVerified(
                result.verificationId(),
                VerificationChannel.EMAIL,
                code
        );

        sms.assertRequestCount(0);
    }

    // CT04 — Solicitação OTP por SMS

    @Test
    void shouldPersistSmsVerificationAndOutbox()
            throws Exception {

        assertSchedulerDisabled();

        var result = start(
                VerificationChannel.SMS
        );

        assertPending(
                result.verificationId(),
                VerificationChannel.SMS
        );

        mailpit.assertNoMessages();

        sms.assertRequestCount(0);
    }

    // CT05 — Entrega HTTP SMS

    @Test
    void shouldDeliverSmsOtpThroughWorker()
            throws Exception {

        var result = start(
                VerificationChannel.SMS
        );

        worker.process();

        String code = sms.receivedOtp(PHONE);

        assertDelivered(
                result.verificationId(),
                VerificationChannel.SMS,
                code
        );

        mailpit.assertNoMessages();
    }

    // CT06 — Verificação do OTP recebido por SMS

    @Test
    void shouldVerifyOtpReceivedBySms()
            throws Exception {

        var result = start(
                VerificationChannel.SMS
        );

        worker.process();

        String code = sms.receivedOtp(PHONE);

        assertDelivered(
                result.verificationId(),
                VerificationChannel.SMS,
                code
        );

        assertVerified(
                result.verificationId(),
                VerificationChannel.SMS,
                code
        );

        mailpit.assertNoMessages();
    }

    // CT07 — Indisponibilidade temporária do provedor

    @Test
    void shouldScheduleRetryWhenSmsProviderIsUnavailable()
            throws Exception {

        sms.reset();
        sms.stubResponse(503, null);

        var result = start(VerificationChannel.SMS);

        UUID verificationId = result.verificationId();

        Instant beforeProcessing = Instant.now();

        worker.process();

        Instant afterProcessing = Instant.now();

        assertRetryScheduled(
                verificationId,
                1,
                "SMS_PROVIDER_UNAVAILABLE",
                beforeProcessing.plusSeconds(5),
                afterProcessing.plusSeconds(5)
        );

        sms.assertRequestCount(1);

        mailpit.assertNoMessages();

        assertNotVerified(verificationId);
    }

    // CT08 — Retry-After do provedor

    @Test
    void shouldRespectProviderRetryAfter()
            throws Exception {

        sms.reset();
        sms.stubResponse(429, "30");

        var result = start(VerificationChannel.SMS);

        UUID verificationId = result.verificationId();

        Instant beforeProcessing = Instant.now();

        worker.process();

        Instant afterProcessing = Instant.now();

        assertRetryScheduled(
                verificationId,
                1,
                "SMS_RATE_LIMITED",
                beforeProcessing.plusSeconds(30),
                afterProcessing.plusSeconds(30)
        );

        sms.assertRequestCount(1);

        // Uma nova execução imediata não deve enviar
        // novamente antes do horário programado.

        worker.process();

        sms.assertRequestCount(1);

        assertThat(notification(verificationId))
                .containsEntry("status", "PENDING")
                .containsEntry("attempts", 1);

        mailpit.assertNoMessages();

        assertNotVerified(verificationId);
    }

    // CT09 — Recuperação após indisponibilidade

    @Test
    void shouldDeliverSmsAfterProviderRecovers()
            throws Exception {

        sms.reset();
        sms.stubResponse(503, null);

        var result = start(VerificationChannel.SMS);

        UUID verificationId = result.verificationId();

        var original = notification(verificationId);

        UUID notificationId = (UUID) original.get("id");

        String encryptedPayload =
                (String) original.get("encrypted_payload");

        worker.process();

        assertThat(notification(verificationId))
                .containsEntry("status", "PENDING")
                .containsEntry("attempts", 1)
                .containsEntry(
                        "last_error_code",
                        "SMS_PROVIDER_UNAVAILABLE"
                );

        sms.assertRequestCount(1);

        // Simula a recuperação do provedor.

        sms.reset();
        sms.stubAccepted();

        // Antecipamos o horário do retry exclusivamente
        // no banco descartável de testes.

        makeRetryDue(verificationId);

        worker.process();

        String code = sms.receivedOtp(PHONE);

        var delivered = notification(verificationId);

        assertThat(delivered)
                .containsEntry("id", notificationId)
                .containsEntry("status", "SENT")
                .containsEntry("attempts", 2)
                .containsEntry(
                        "encrypted_payload",
                        encryptedPayload
                );

        assertThat(delivered.get("sent_at"))
                .isNotNull();

        assertThat(delivered.get("last_error_code"))
                .isNull();

        assertThat(delivered.get("claim_token"))
                .isNull();

        assertThat(delivered.get("locked_until"))
                .isNull();

        // O código entregue após o retry deve continuar válido.

        assertVerified(
                verificationId,
                VerificationChannel.SMS,
                code
        );

        // Não pode reenviar uma notificação já concluída.

        worker.process();

        sms.assertRequestCount(1);

        mailpit.assertNoMessages();
    }

    // CT10 — Rejeição permanente do provedor

    @Test
    void shouldFailPermanentlyWhenSmsProviderRejectsRequest()
            throws Exception {

        sms.reset();
        sms.stubResponse(400, null);

        var result = start(VerificationChannel.SMS);

        UUID verificationId = result.verificationId();

        worker.process();

        assertTerminalNotification(
                verificationId,
                "FAILED",
                1,
                "SMS_INVALID_REQUEST"
        );

        sms.assertRequestCount(1);

        // Mesmo com o provedor recuperado,
        // uma notificação FAILED não deve ser reenviada.

        sms.reset();
        sms.stubAccepted();

        worker.process();

        sms.assertRequestCount(0);

        assertTerminalNotification(
                verificationId,
                "FAILED",
                1,
                "SMS_INVALID_REQUEST"
        );

        mailpit.assertNoMessages();

        assertNotVerified(verificationId);
    }

    // CT11 — Notificação expirada antes do envio

    @Test
    void shouldCancelExpiredNotificationWithoutSending()
            throws Exception {

        var result = start(VerificationChannel.SMS);

        UUID verificationId = result.verificationId();

        expireNotification(verificationId);

        worker.process();

        assertTerminalNotification(
                verificationId,
                "CANCELLED",
                0,
                "OTP_EXPIRED"
        );

        sms.assertRequestCount(0);

        mailpit.assertNoMessages();

        assertNotVerified(verificationId);

        // Uma nova execução também não deve enviar.

        worker.process();

        sms.assertRequestCount(0);

        assertTerminalNotification(
                verificationId,
                "CANCELLED",
                0,
                "OTP_EXPIRED"
        );
    }

    // CT12 — Limite máximo de tentativas

    @Test
    void shouldStopRetryingAfterMaximumAttempts()
            throws Exception {

        sms.reset();
        sms.stubResponse(503, null);

        var result = start(VerificationChannel.SMS);

        UUID verificationId = result.verificationId();

        var original = notification(verificationId);

        int maxAttempts =
                ((Number) original.get("max_attempts"))
                        .intValue();

        assertThat(maxAttempts).isEqualTo(5);

        for (int attempt = 1;
             attempt <= maxAttempts;
             attempt++) {

            if (attempt > 1) {

                makeRetryDue(verificationId);
            }

            worker.process();

            sms.assertRequestCount(attempt);

            var current = notification(verificationId);

            assertThat(current)
                    .containsEntry("attempts", attempt);

            if (attempt < maxAttempts) {

                assertThat(current)
                        .containsEntry("status", "PENDING")
                        .containsEntry(
                                "last_error_code",
                                "SMS_PROVIDER_UNAVAILABLE"
                        );

                assertThat(current.get("claim_token"))
                        .isNull();

                assertThat(current.get("locked_until"))
                        .isNull();
            }
        }

        assertTerminalNotification(
                verificationId,
                "FAILED",
                maxAttempts,
                "SMS_PROVIDER_UNAVAILABLE"
        );

        // A sexta execução não pode gerar nova requisição.

        worker.process();

        sms.assertRequestCount(maxAttempts);

        assertTerminalNotification(
                verificationId,
                "FAILED",
                maxAttempts,
                "SMS_PROVIDER_UNAVAILABLE"
        );

        mailpit.assertNoMessages();

        assertNotVerified(verificationId);
    }

    // CT13 — Impedir reutilização do OTP

    @Test
    void shouldRejectAlreadyVerifiedOtp()
            throws Exception {

        UUID verificationId =
                start(VerificationChannel.SMS)
                        .verificationId();

        worker.process();

        String code = sms.receivedOtp(PHONE);

        assertDelivered(
                verificationId,
                VerificationChannel.SMS,
                code
        );

        assertVerified(
                verificationId,
                VerificationChannel.SMS,
                code
        );

        var previousVerification =
                verification(verificationId);

        var previousNotification =
                notification(verificationId);

        var replay = service.verify(
                SLUG,
                verificationId,
                code
        );

        assertThat(replay.verified()).isFalse();

        assertThat(replay.verificationToken())
                .isNull();

        assertThat(replay.tokenExpiresAt())
                .isNull();

        assertThat(verification(verificationId))
                .isEqualTo(previousVerification);

        assertThat(notification(verificationId))
                .isEqualTo(previousNotification);

        worker.process();

        sms.assertRequestCount(1);

        mailpit.assertNoMessages();
    }

    // CT14 — Bloqueio por excesso de tentativas

    @Test
    void shouldRejectCorrectOtpAfterMaximumFailedAttempts()
            throws Exception {

        UUID verificationId =
                start(VerificationChannel.SMS)
                        .verificationId();

        worker.process();

        String correctCode = sms.receivedOtp(PHONE);

        String incorrectCode =
                correctCode.equals("000000")
                        ? "111111"
                        : "000000";

        for (int attempt = 1; attempt <= 5; attempt++) {

            var result = service.verify(
                    SLUG,
                    verificationId,
                    incorrectCode
            );

            assertThat(result.verified())
                    .isFalse();

            assertThat(result.verificationToken())
                    .isNull();

            assertThat(result.tokenExpiresAt())
                    .isNull();

            assertThat(verification(verificationId))
                    .containsEntry("attempts", attempt);
        }

        var blockedVerification =
                verification(verificationId);

        // Mesmo o código correto deve ser rejeitado.

        var blockedResult = service.verify(
                SLUG,
                verificationId,
                correctCode
        );

        assertThat(blockedResult.verified())
                .isFalse();

        assertThat(blockedResult.verificationToken())
                .isNull();

        assertThat(blockedResult.tokenExpiresAt())
                .isNull();

        assertThat(verification(verificationId))
                .isEqualTo(blockedVerification);

        assertThat(blockedVerification)
                .containsEntry("attempts", 5);

        assertThat(
                blockedVerification.get("sms_verified_at")
        ).isNull();

        assertThat(
                blockedVerification.get("email_verified_at")
        ).isNull();

        assertThat(
                blockedVerification.get("verification_token_hash")
        ).isNull();

        assertThat(
                blockedVerification.get("token_expires_at")
        ).isNull();

        assertThat(
                blockedVerification.get("consumed_at")
        ).isNull();

        worker.process();

        sms.assertRequestCount(1);

        mailpit.assertNoMessages();
    }

    // CT15 — Invalidar OTP anterior após reenvio

    @Test
    void shouldInvalidatePreviousOtpAfterResend()
            throws Exception {

        UUID verificationId =
                start(VerificationChannel.SMS)
                        .verificationId();

        worker.process();

        String previousCode =
                sms.receivedOtp(PHONE);

        var previousNotification =
                notification(verificationId);

        UUID previousNotificationId =
                (UUID) previousNotification.get("id");

        Object previousHash =
                verification(verificationId)
                        .get("sms_code_hash");

        // Simula o término do cooldown no banco de testes.

        allowSecurityTestResend(verificationId);

        assertThat(
                service.resend(SLUG, verificationId)
        ).isTrue();

        var updatedVerification =
                verification(verificationId);

        assertThat(updatedVerification)
                .containsEntry("resend_count", 1)
                .containsEntry("attempts", 0);

        assertThat(
                updatedVerification.get("sms_code_hash")
        ).isNotEqualTo(previousHash);

        var replacementNotification =
                notification(verificationId);

        assertThat(replacementNotification)
                .containsEntry("status", "PENDING")
                .containsEntry("attempts", 0);

        assertThat(replacementNotification.get("id"))
                .isNotEqualTo(previousNotificationId);

        // A notificação anterior já entregue permanece SENT.

        String previousStatus = jdbc.queryForObject("""
                        SELECT status
                        FROM otp_notification_outbox
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                String.class,
                tenantId,
                previousNotificationId
        );

        assertThat(previousStatus).isEqualTo("SENT");

        sms.reset();
        sms.stubAccepted();

        worker.process();

        String replacementCode =
                sms.receivedOtp(PHONE);

        assertThat(replacementCode)
                .isNotEqualTo(previousCode);

        assertDelivered(
                verificationId,
                VerificationChannel.SMS,
                replacementCode
        );

        // O código anterior não pode mais ser utilizado.

        var previousResult = service.verify(
                SLUG,
                verificationId,
                previousCode
        );

        assertThat(previousResult.verified())
                .isFalse();

        assertThat(previousResult.verificationToken())
                .isNull();

        assertThat(verification(verificationId))
                .containsEntry("attempts", 1);

        // O novo código deve continuar válido.

        assertVerified(
                verificationId,
                VerificationChannel.SMS,
                replacementCode
        );

        worker.process();

        sms.assertRequestCount(1);

        mailpit.assertNoMessages();
    }

    // CT16 — Adulteração do payload criptografado

    @Test
    void shouldRejectTamperedEncryptedPayload()
            throws Exception {

        UUID verificationId =
                start(VerificationChannel.SMS)
                        .verificationId();

        var originalNotification =
                notification(verificationId);

        UUID notificationId =
                (UUID) originalNotification.get("id");

        String encryptedPayload =
                (String) originalNotification
                        .get("encrypted_payload");

        byte[] decodedPayload =
                Base64.getDecoder()
                        .decode(encryptedPayload);

        // Altera um bit da tag de autenticação GCM.

        decodedPayload[decodedPayload.length - 1]
                ^= 0x01;

        String tamperedPayload =
                Base64.getEncoder()
                        .encodeToString(decodedPayload);

        assertThat(tamperedPayload)
                .isNotEqualTo(encryptedPayload);

        replaceEncryptedPayload(
                notificationId,
                tamperedPayload
        );

        worker.process();

        assertTerminalNotification(
                verificationId,
                "FAILED",
                1,
                "DECRYPTION_FAILED"
        );

        assertNotVerified(verificationId);

        sms.assertRequestCount(0);

        mailpit.assertNoMessages();

        // Falha criptográfica não deve gerar retry.

        worker.process();

        sms.assertRequestCount(0);

        assertTerminalNotification(
                verificationId,
                "FAILED",
                1,
                "DECRYPTION_FAILED"
        );
    }

    // CT17 — Impedir reutilização de ciphertext

    @Test
    void shouldRejectEncryptedPayloadFromAnotherNotification()
            throws Exception {

        UUID sourceVerificationId =
                start(VerificationChannel.SMS)
                        .verificationId();

        worker.process();

        String sourceCode =
                sms.receivedOtp(PHONE);

        assertDelivered(
                sourceVerificationId,
                VerificationChannel.SMS,
                sourceCode
        );

        var sourceNotification =
                notification(sourceVerificationId);

        UUID sourceNotificationId =
                (UUID) sourceNotification.get("id");

        String sourcePayload =
                (String) sourceNotification
                        .get("encrypted_payload");

        // Limpa somente o histórico do provedor simulado.

        sms.reset();
        sms.stubAccepted();

        UUID targetVerificationId =
                start(VerificationChannel.SMS)
                        .verificationId();

        var targetNotification =
                notification(targetVerificationId);

        UUID targetNotificationId =
                (UUID) targetNotification.get("id");

        assertThat(targetNotificationId)
                .isNotEqualTo(sourceNotificationId);

        assertThat(targetVerificationId)
                .isNotEqualTo(sourceVerificationId);

        // Copia um ciphertext válido para outra notificação.

        replaceEncryptedPayload(
                targetNotificationId,
                sourcePayload
        );

        worker.process();

        assertTerminalNotification(
                targetVerificationId,
                "FAILED",
                1,
                "DECRYPTION_FAILED"
        );

        assertNotVerified(targetVerificationId);

        assertThat(notification(sourceVerificationId))
                .isEqualTo(sourceNotification);

        sms.assertRequestCount(0);

        mailpit.assertNoMessages();

        // O desafio original permanece válido.

        assertVerified(
                sourceVerificationId,
                VerificationChannel.SMS,
                sourceCode
        );

        worker.process();

        sms.assertRequestCount(0);
    }

    // CT18 — Isolamento entre estabelecimentos

    @Test
    void shouldRejectOtpVerificationFromAnotherTenant()
            throws Exception {

        String otherSlug =
                "spa-otp-other-" + UUID.randomUUID();

        UUID otherTenantId =
                createTenant(otherSlug);

        assertThat(otherTenantId)
                .isNotEqualTo(tenantId);

        UUID verificationId =
                start(VerificationChannel.SMS)
                        .verificationId();

        worker.process();

        String code = sms.receivedOtp(PHONE);

        assertDelivered(
                verificationId,
                VerificationChannel.SMS,
                code
        );

        // Remove o cooldown para garantir que a rejeição
        // do reenvio não seja causada pelo tempo de espera.

        allowSecurityTestResend(verificationId);

        var previousVerification =
                verification(verificationId);

        var previousNotification =
                notification(verificationId);

        var unauthorizedResult = service.verify(
                otherSlug,
                verificationId,
                code
        );

        assertThat(unauthorizedResult.verified())
                .isFalse();

        assertThat(unauthorizedResult.verificationToken())
                .isNull();

        assertThat(unauthorizedResult.tokenExpiresAt())
                .isNull();

        assertThat(
                service.resend(otherSlug, verificationId)
        ).isFalse();

        assertThat(verification(verificationId))
                .isEqualTo(previousVerification);

        assertThat(notification(verificationId))
                .isEqualTo(previousNotification);

        Long unauthorizedNotifications =
                jdbc.queryForObject("""
                                SELECT COUNT(*)
                                FROM otp_notification_outbox
                                WHERE tenant_id = ?
                                """,
                        Long.class,
                        otherTenantId
                );

        assertThat(unauthorizedNotifications)
                .isZero();

        // O estabelecimento legítimo continua autorizado.

        assertVerified(
                verificationId,
                VerificationChannel.SMS,
                code
        );

        worker.process();

        sms.assertRequestCount(1);

        mailpit.assertNoMessages();
    }

    private void allowSecurityTestResend(
            UUID verificationId
    ) {

        int updated = jdbc.update("""
                        UPDATE public_customer_verifications
                        SET last_sent_at =
                            clock_timestamp() - INTERVAL '120 seconds'
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                tenantId,
                verificationId
        );

        assertThat(updated).isEqualTo(1);
    }

    private void replaceEncryptedPayload(
            UUID notificationId,
            String encryptedPayload
    ) {

        int updated = jdbc.update("""
                        UPDATE otp_notification_outbox
                        SET encrypted_payload = ?
                        WHERE tenant_id = ?
                          AND id = ?
                          AND status = 'PENDING'
                        """,
                encryptedPayload,
                tenantId,
                notificationId
        );

        assertThat(updated).isEqualTo(1);
    }

    private void assertTerminalNotification(
            UUID verificationId,
            String status,
            int attempts,
            String errorCode
    ) {

        var notification = notification(verificationId);

        assertThat(notification)
                .containsEntry("status", status)
                .containsEntry("attempts", attempts)
                .containsEntry("last_error_code", errorCode);

        assertThat(notification.get("claim_token"))
                .isNull();

        assertThat(notification.get("locked_until"))
                .isNull();

        assertThat(notification.get("sent_at"))
                .isNull();
    }

    private void makeRetryDue(UUID verificationId) {

        int updated = jdbc.update("""
                        UPDATE otp_notification_outbox
                        SET next_attempt_at = clock_timestamp()
                        WHERE tenant_id = ?
                          AND verification_id = ?
                          AND status = 'PENDING'
                          AND expires_at > clock_timestamp()
                        """,
                tenantId,
                verificationId
        );

        assertThat(updated).isEqualTo(1);
    }

    private void expireNotification(UUID verificationId) {

        int updated = jdbc.update("""
                        UPDATE otp_notification_outbox
                        SET created_at =
                                clock_timestamp() - INTERVAL '10 minutes',
                            expires_at =
                                clock_timestamp() - INTERVAL '1 minute',
                            next_attempt_at =
                                clock_timestamp() - INTERVAL '2 minutes'
                        WHERE tenant_id = ?
                          AND verification_id = ?
                          AND status = 'PENDING'
                        """,
                tenantId,
                verificationId
        );

        assertThat(updated).isEqualTo(1);
    }

    private void assertNotVerified(UUID verificationId) {

        var verification = verification(verificationId);

        assertThat(verification.get("email_verified_at"))
                .isNull();

        assertThat(verification.get("sms_verified_at"))
                .isNull();

        assertThat(verification.get("verification_token_hash"))
                .isNull();

        assertThat(verification.get("token_expires_at"))
                .isNull();

        assertThat(verification.get("consumed_at"))
                .isNull();

        assertThat(verification)
                .containsEntry("attempts", 0);
    }

    private void assertRetryScheduled(
            UUID verificationId,
            int attempts,
            String errorCode,
            Instant earliestRetry,
            Instant latestRetry
    ) {

        var notification = notification(verificationId);

        assertThat(notification)
                .containsEntry("status", "PENDING")
                .containsEntry("attempts", attempts)
                .containsEntry("last_error_code", errorCode);

        assertThat(notification.get("claim_token"))
                .isNull();

        assertThat(notification.get("locked_until"))
                .isNull();

        assertThat(notification.get("sent_at"))
                .isNull();

        Timestamp nextAttempt = jdbc.queryForObject("""
                        SELECT next_attempt_at
                        FROM otp_notification_outbox
                        WHERE tenant_id = ?
                          AND verification_id = ?
                        """,
                Timestamp.class,
                tenantId,
                verificationId
        );

        assertThat(nextAttempt).isNotNull();

        Instant nextAttemptAt = nextAttempt.toInstant();

        // Tolerância para a precisão temporal do PostgreSQL.

        assertThat(nextAttemptAt)
                .isAfterOrEqualTo(
                        earliestRetry.minusMillis(10)
                )
                .isBeforeOrEqualTo(
                        latestRetry.plusMillis(10)
                );
    }

    private void assertSchedulerDisabled() {

        assertThat(
                context.getBeansOfType(
                        OtpNotificationScheduler.class
                )
        ).isEmpty();

        assertThat(worker).isNotNull();
    }

    private void assertPending(
            UUID verificationId,
            VerificationChannel channel
    ) {

        var verification = verification(verificationId);

        assertThat(verification)
                .containsEntry("tenant_id", tenantId)
                .containsEntry(
                        "verification_channel",
                        channel.name()
                )
                .containsEntry("attempts", 0)
                .containsEntry("resend_count", 0);

        assertThat(
                verification.get("verification_token_hash")
        ).isNull();

        assertThat(
                verification.get("email_verified_at")
        ).isNull();

        assertThat(
                verification.get("sms_verified_at")
        ).isNull();

        String selectedHash =
                channel == VerificationChannel.EMAIL
                        ? "email_code_hash"
                        : "sms_code_hash";

        String unselectedHash =
                channel == VerificationChannel.EMAIL
                        ? "sms_code_hash"
                        : "email_code_hash";

        assertThat(
                (String) verification.get(selectedHash)
        ).matches("[a-f0-9]{64}");

        assertThat(
                verification.get(unselectedHash)
        ).isNull();

        var notification = notification(verificationId);

        assertThat(notification)
                .containsEntry("tenant_id", tenantId)
                .containsEntry(
                        "verification_id",
                        verificationId
                )
                .containsEntry("channel", channel.name())
                .containsEntry("status", "PENDING")
                .containsEntry("attempts", 0)
                .containsEntry(
                        "encryption_key_version",
                        "v1"
                );

        assertThat(
                notification.get("claim_token")
        ).isNull();

        assertThat(
                notification.get("locked_until")
        ).isNull();

        assertThat(
                notification.get("sent_at")
        ).isNull();

        assertThat(
                (String) notification.get("encrypted_payload")
        )
                .isNotBlank()
                .doesNotContain(EMAIL)
                .doesNotContain(PHONE);

        Long count = jdbc.queryForObject("""
                        SELECT COUNT(*)
                        FROM otp_notification_outbox
                        WHERE tenant_id = ?
                          AND verification_id = ?
                        """,
                Long.class,
                tenantId,
                verificationId
        );

        assertThat(count).isEqualTo(1L);
    }

    private void assertDelivered(
            UUID verificationId,
            VerificationChannel channel,
            String code
    ) {

        assertThat(code).matches("[0-9]{6}");

        var notification = notification(verificationId);

        assertThat(notification)
                .containsEntry("status", "SENT")
                .containsEntry("attempts", 1);

        assertThat(
                notification.get("sent_at")
        ).isNotNull();

        assertThat(
                notification.get("claim_token")
        ).isNull();

        assertThat(
                notification.get("locked_until")
        ).isNull();

        assertThat(
                notification.get("last_error_code")
        ).isNull();

        var verification = verification(verificationId);

        String hashColumn =
                channel == VerificationChannel.EMAIL
                        ? "email_code_hash"
                        : "sms_code_hash";

        String storedHash =
                (String) verification.get(hashColumn);

        assertThat(
                crypto.matchesCode(
                        tenantId,
                        verificationId,
                        channel.name(),
                        code,
                        storedHash
                )
        ).isTrue();
    }

    private void assertVerified(
            UUID verificationId,
            VerificationChannel channel,
            String code
    ) {

        var result = service.verify(
                SLUG,
                verificationId,
                code
        );

        assertThat(result.verified()).isTrue();

        assertThat(result.verificationToken())
                .isNotBlank()
                .matches("[A-Za-z0-9_-]{43}");

        assertThat(result.tokenExpiresAt())
                .isAfter(Instant.now());

        var verification = verification(verificationId);

        String verifiedColumn =
                channel == VerificationChannel.EMAIL
                        ? "email_verified_at"
                        : "sms_verified_at";

        String unverifiedColumn =
                channel == VerificationChannel.EMAIL
                        ? "sms_verified_at"
                        : "email_verified_at";

        assertThat(
                verification.get(verifiedColumn)
        ).isNotNull();

        assertThat(
                verification.get(unverifiedColumn)
        ).isNull();

        String storedTokenHash =
                (String) verification.get(
                        "verification_token_hash"
                );

        assertThat(storedTokenHash)
                .matches("[a-f0-9]{64}")
                .isNotEqualTo(result.verificationToken())
                .isEqualTo(
                        crypto.hashToken(
                                result.verificationToken()
                        )
                );

        assertThat(
                verification.get("token_expires_at")
        ).isNotNull();

        assertThat(
                verification.get("consumed_at")
        ).isNull();

        assertThat(
                notification(verificationId)
        ).containsEntry("status", "SENT");
    }
}
