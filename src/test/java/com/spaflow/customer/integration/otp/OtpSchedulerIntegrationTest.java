package com.spaflow.customer.integration.otp;

import com.spaflow.customer.adapter.in.scheduler.OtpNotificationScheduler;
import com.spaflow.customer.domain.model.VerificationChannel;
import com.spaflow.customer.integration.otp.support.OtpIntegrationTestSupport;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@Testcontainers
@SpringBootTest(properties = {
        "spaflow.public-booking.verification.outbox.scheduler-enabled=true",
        "spaflow.public-booking.verification.outbox.delay-ms=250"
})
@DirtiesContext(
        classMode = DirtiesContext.ClassMode.AFTER_CLASS
)
class OtpSchedulerIntegrationTest
        extends OtpIntegrationTestSupport {

    private static final Duration TIMEOUT =
            Duration.ofSeconds(20);

    private static final Duration POLL_INTERVAL =
            Duration.ofMillis(250);

    // CT01 — Envio automático por e-mail

    @Test
    void shouldAutomaticallyDeliverEmailOtp()
            throws Exception {

        assertSchedulerEnabled();

        UUID verificationId =
                start(VerificationChannel.EMAIL)
                        .verificationId();

        // Não chamar worker.process().

        awaitSent(verificationId);

        String code = mailpit.awaitOtp(EMAIL);

        assertThat(code).matches("[0-9]{6}");

        assertSentNotification(verificationId);

        assertValidDeliveredCode(
                verificationId,
                VerificationChannel.EMAIL,
                code
        );

        assertThat(
                mailpit.messages()
                        .path("total")
                        .asInt(-1)
        ).isEqualTo(1);

        sms.assertRequestCount(0);
    }

    // CT02 — Envio automático por SMS

    @Test
    void shouldAutomaticallyDeliverSmsOtp()
            throws Exception {

        assertSchedulerEnabled();

        UUID verificationId =
                start(VerificationChannel.SMS)
                        .verificationId();

        // Não chamar worker.process().

        awaitSent(verificationId);

        String code = sms.receivedOtp(PHONE);

        assertThat(code).matches("[0-9]{6}");

        assertSentNotification(verificationId);

        assertValidDeliveredCode(
                verificationId,
                VerificationChannel.SMS,
                code
        );

        sms.assertRequestCount(1);

        mailpit.assertNoMessages();
    }

    // CT03 — Não reenviar notificações SENT

    @Test
    void shouldNotRedeliverAlreadySentNotification()
            throws Exception {

        assertSchedulerEnabled();

        UUID verificationId =
                start(VerificationChannel.SMS)
                        .verificationId();

        awaitSent(verificationId);

        assertSentNotification(verificationId);

        var originalNotification =
                notification(verificationId);

        sms.assertRequestCount(1);

        // Mantém a condição válida durante vários
        // intervalos de execução do scheduler.

        await()
                .pollInterval(POLL_INTERVAL)
                .during(Duration.ofSeconds(2))
                .atMost(Duration.ofSeconds(10))
                .untilAsserted(() -> {

                    assertThat(
                            notification(verificationId)
                    ).isEqualTo(originalNotification);

                    sms.assertRequestCount(1);
                });

        // Cria outro desafio para comprovar que
        // o processamento automático continua ativo.

        UUID secondVerificationId =
                start(VerificationChannel.SMS)
                        .verificationId();

        awaitSent(secondVerificationId);

        assertSentNotification(secondVerificationId);

        assertThat(notification(verificationId))
                .isEqualTo(originalNotification);

        sms.assertRequestCount(2);

        mailpit.assertNoMessages();
    }

    private void assertSchedulerEnabled() {

        assertThat(
                context.getBeansOfType(
                        OtpNotificationScheduler.class
                )
        ).hasSize(1);

        assertThat(worker).isNotNull();
    }

    private void awaitSent(UUID verificationId) {

        await()
                .atMost(TIMEOUT)
                .pollInterval(POLL_INTERVAL)
                .untilAsserted(() -> {

                    assertThat(
                            notification(verificationId)
                    ).containsEntry("status", "SENT");
                });
    }

    private void assertSentNotification(
            UUID verificationId
    ) {

        var notification =
                notification(verificationId);

        assertThat(notification)
                .containsEntry("status", "SENT")
                .containsEntry("attempts", 1)
                .containsEntry("tenant_id", tenantId)
                .containsEntry(
                        "verification_id",
                        verificationId
                );

        assertThat(notification.get("sent_at"))
                .isNotNull();

        assertThat(notification.get("claim_token"))
                .isNull();

        assertThat(notification.get("locked_until"))
                .isNull();

        assertThat(notification.get("last_error_code"))
                .isNull();
    }

    private void assertValidDeliveredCode(
            UUID verificationId,
            VerificationChannel channel,
            String code
    ) {

        var persisted =
                verification(verificationId);

        String hashColumn =
                channel == VerificationChannel.EMAIL
                        ? "email_code_hash"
                        : "sms_code_hash";

        String storedHash =
                (String) persisted.get(hashColumn);

        assertThat(
                crypto.matchesCode(
                        tenantId,
                        verificationId,
                        channel.name(),
                        code,
                        storedHash
                )
        ).isTrue();

        var result = service.verify(
                SLUG,
                verificationId,
                code
        );

        assertThat(result.verified())
                .isTrue();

        assertThat(result.verificationToken())
                .isNotBlank();

        assertThat(
                verification(verificationId)
                        .get("verification_token_hash")
        ).isEqualTo(
                crypto.hashToken(
                        result.verificationToken()
                )
        );
    }
}
