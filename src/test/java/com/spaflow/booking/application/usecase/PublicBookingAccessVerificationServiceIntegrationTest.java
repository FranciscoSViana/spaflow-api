package com.spaflow.booking.application.usecase;

import com.spaflow.booking.application.port.out.PublicBookingAccessTokenRepositoryPort;
import com.spaflow.booking.application.port.out.PublicBookingAccessVerificationRepositoryPort;
import com.spaflow.booking.application.port.out.PublicBookingVerifiedContactRepositoryPort;
import com.spaflow.booking.support.PublicBookingIntegrationTestSupport;
import com.spaflow.customer.application.port.out.OtpNotificationEligibilityPort;
import com.spaflow.customer.application.usecase.OtpPayloadCryptoService;
import com.spaflow.customer.domain.model.VerificationChannel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PublicBookingAccessVerificationServiceIntegrationTest extends PublicBookingIntegrationTestSupport {

    @Autowired
    private PublicBookingAccessVerificationTransactionalService service;

    @Autowired
    private PublicBookingAccessVerificationRepositoryPort verifications;

    @Autowired
    private PublicBookingVerifiedContactRepositoryPort contacts;

    @Autowired
    private PublicBookingAccessTokenRepositoryPort tokens;

    @Autowired
    private PublicBookingAccessTokenCryptoService tokenCrypto;

    @Autowired
    private OtpPayloadCryptoService payloadCrypto;

    @Autowired
    private OtpNotificationEligibilityPort eligibility;

    private TransactionTemplate tx;

    private PublicBookingFixture booking;

    private String destination;

    @BeforeEach
    void setUp() throws Exception {

        tx = new TransactionTemplate(transactionManager);

        booking = createPublicBooking();

        destination = contacts.find(
                booking.tenantId(),
                booking.bookingId()
        ).orElseThrow().destination();
    }

    @Test
    void shouldCreateManagementChallengeAndEncryptedOutbox() {

        var result = start();

        var verification = tx.execute(status ->
                verifications.find(
                        booking.tenantId(),
                        booking.bookingId(),
                        result.verificationId()
                ).orElseThrow()
        );

        assertThat(verification).isNotNull();

        assertThat(verification.bookingId())
                .isEqualTo(booking.bookingId());

        assertThat(verification.channel())
                .isEqualTo(VerificationChannel.EMAIL);

        assertThat(verification.attempts()).isZero();

        assertThat(verification.consumedAt()).isNull();

        OutboxEntry entry = readOutbox(
                result.verificationId()
        );

        String plaintext = decrypt(entry);

        String[] parts = plaintext.split("\n", -1);

        assertThat(parts).hasSize(2);

        assertThat(parts[0]).matches("[0-9]{6}");

        assertThat(parts[1]).isEqualTo(destination);

        assertThat(entry.encryptedPayload())
                .doesNotContain(destination);

        assertThat(verification.codeHash())
                .isEqualTo(
                        otpCrypto.hashCode(
                                booking.tenantId(),
                                result.verificationId(),
                                "EMAIL",
                                parts[0]
                        )
                );
    }

    @Test
    void shouldNotPersistChallengeForIncorrectContact() {

        var result = service.start(
                booking.tenantId(),
                booking.bookingId(),
                "incorrect@example.test"
        );

        assertThat(result.verificationId()).isNotNull();

        assertThat(countVerifications(
                result.verificationId()
        )).isZero();

        assertThat(countNotifications(
                result.verificationId()
        )).isZero();
    }

    @Test
    void shouldNotPersistChallengeForUnknownBooking() {

        var result = service.start(
                booking.tenantId(),
                UUID.randomUUID(),
                destination
        );

        assertThat(result.verificationId()).isNotNull();

        assertThat(countVerifications(
                result.verificationId()
        )).isZero();

        assertThat(countNotifications(
                result.verificationId()
        )).isZero();
    }

    @Test
    void shouldIssueCredentialAndConsumeChallenge() {

        var challenge = start();

        String code = readCode(
                challenge.verificationId()
        );

        var result = service.verify(
                booking.tenantId(),
                booking.bookingId(),
                challenge.verificationId(),
                code
        );

        assertThat(result.verified()).isTrue();

        assertThat(result.accessToken())
                .matches("[A-Za-z0-9_-]{43}");

        String tokenHash = tokenCrypto.hashToken(
                result.accessToken()
        );

        var token = tx.execute(status ->
                tokens.find(
                        booking.tenantId(),
                        booking.bookingId(),
                        tokenHash
                ).orElseThrow()
        );

        assertThat(token.tokenHash())
                .isEqualTo(tokenHash)
                .isNotEqualTo(result.accessToken());

        assertThat(token.expiresAt())
                .isAfter(Instant.now());

        var verification = tx.execute(status ->
                verifications.find(
                        booking.tenantId(),
                        booking.bookingId(),
                        challenge.verificationId()
                ).orElseThrow()
        );

        assertThat(verification.consumedAt())
                .isNotNull();

        assertThat(verification.verifiedAt())
                .isEqualTo(verification.consumedAt());

        assertThat(countTokens()).isEqualTo(1);
    }

    @Test
    void shouldNotIssueCredentialTwice() {

        var challenge = start();

        String code = readCode(
                challenge.verificationId()
        );

        var first = service.verify(
                booking.tenantId(),
                booking.bookingId(),
                challenge.verificationId(),
                code
        );

        var second = service.verify(
                booking.tenantId(),
                booking.bookingId(),
                challenge.verificationId(),
                code
        );

        assertThat(first.verified()).isTrue();

        assertThat(second.verified()).isFalse();

        assertThat(second.accessToken()).isNull();

        assertThat(countTokens()).isEqualTo(1);
    }

    @Test
    void shouldCommitFailedAttempts() {

        var challenge = start();

        String validCode = readCode(
                challenge.verificationId()
        );

        String invalidCode = "000000".equals(validCode)
                ? "111111"
                : "000000";

        for (int attempt = 0; attempt < 5; attempt++) {

            var result = service.verify(
                    booking.tenantId(),
                    booking.bookingId(),
                    challenge.verificationId(),
                    invalidCode
            );

            assertThat(result.verified()).isFalse();
        }

        var verification = tx.execute(status ->
                verifications.find(
                        booking.tenantId(),
                        booking.bookingId(),
                        challenge.verificationId()
                ).orElseThrow()
        );

        assertThat(verification.attempts())
                .isEqualTo(5);

        var blocked = service.verify(
                booking.tenantId(),
                booking.bookingId(),
                challenge.verificationId(),
                validCode
        );

        assertThat(blocked.verified()).isFalse();

        assertThat(countTokens()).isZero();
    }

    @Test
    void shouldRollbackConsumptionWhenTokenPersistenceFails() {

        var challenge = start();

        UUID verificationId = challenge.verificationId();

        String code = readCode(verificationId);

        String constraintName =
                "ck_test_forced_access_token_failure";

        assertThat(countTokens()).isZero();

        assertThat(countNotifications(verificationId))
                .isEqualTo(1);

        // Impede a emissão de credenciais exclusivamente
        // para o agendamento utilizado neste teste.
        jdbc.execute("""
                ALTER TABLE public_booking_access_tokens
                ADD CONSTRAINT %s
                CHECK (booking_id <> '%s'::uuid)
                """.formatted(
                constraintName,
                booking.bookingId()
        ));

        try {

            assertThatThrownBy(() ->
                    service.verify(
                            booking.tenantId(),
                            booking.bookingId(),
                            verificationId,
                            code
                    )
            )
                    .isInstanceOf(
                            DataIntegrityViolationException.class
                    )
                    .hasStackTraceContaining(constraintName);

            // A transação anterior deve ter sido revertida.
            var verification = tx.execute(status ->
                    verifications.find(
                            booking.tenantId(),
                            booking.bookingId(),
                            verificationId
                    ).orElseThrow()
            );

            assertThat(verification).isNotNull();

            assertThat(verification.verifiedAt())
                    .as("O OTP não deve permanecer verificado")
                    .isNull();

            assertThat(verification.consumedAt())
                    .as("O consumo do OTP deve sofrer rollback")
                    .isNull();

            assertThat(verification.attempts())
                    .as("Uma falha interna não deve penalizar o cliente")
                    .isZero();

            assertThat(countTokens())
                    .as("Nenhuma credencial deve ser persistida")
                    .isZero();

            // Confirma que a notificação permanece pendente.
            assertThat(readOutbox(verificationId))
                    .isNotNull();

        } finally {

            // Restaura o schema do banco de testes,
            // mesmo quando alguma assertion falhar.
            jdbc.execute("""
                    ALTER TABLE public_booking_access_tokens
                    DROP CONSTRAINT IF EXISTS %s
                    """.formatted(constraintName));
        }

        // Simula a recuperação da infraestrutura.
        // O mesmo OTP deve continuar utilizável.
        var recovered = service.verify(
                booking.tenantId(),
                booking.bookingId(),
                verificationId,
                code
        );

        assertThat(recovered.verified())
                .as("O OTP deve funcionar após a recuperação")
                .isTrue();

        assertThat(recovered.accessToken())
                .matches("[A-Za-z0-9_-]{43}");

        assertThat(countTokens())
                .isEqualTo(1);

        var consumed = tx.execute(status ->
                verifications.find(
                        booking.tenantId(),
                        booking.bookingId(),
                        verificationId
                ).orElseThrow()
        );

        assertThat(consumed).isNotNull();

        assertThat(consumed.verifiedAt()).isNotNull();

        assertThat(consumed.consumedAt()).isNotNull();
    }

    @Test
    void shouldRejectVerificationFromAnotherTenant() {

        var challenge = start();

        String code = readCode(
                challenge.verificationId()
        );

        var result = service.verify(
                UUID.randomUUID(),
                booking.bookingId(),
                challenge.verificationId(),
                code
        );

        assertThat(result.verified()).isFalse();

        assertThat(countTokens()).isZero();
    }

    @Test
    void shouldRejectVerificationFromAnotherBooking() {

        var challenge = start();

        String code = readCode(
                challenge.verificationId()
        );

        var result = service.verify(
                booking.tenantId(),
                UUID.randomUUID(),
                challenge.verificationId(),
                code
        );

        assertThat(result.verified()).isFalse();

        assertThat(countTokens()).isZero();
    }

    @Test
    void shouldRejectImmediateResend() {

        var challenge = start();

        assertThat(service.resend(
                booking.tenantId(),
                booking.bookingId(),
                challenge.verificationId()
        )).isFalse();

        assertThat(countNotifications(
                challenge.verificationId()
        )).isEqualTo(1);
    }

    @Test
    void shouldReplaceCodeAfterCooldown() {

        var challenge = start();

        UUID verificationId = challenge.verificationId();

        String previousCode = readCode(verificationId);

        allowResend(verificationId);

        boolean resent = service.resend(
                booking.tenantId(),
                booking.bookingId(),
                verificationId
        );

        assertThat(resent)
                .as("O reenvio deve ser permitido após o cooldown")
                .isTrue();

        String newCode = readCode(verificationId);

        assertThat(newCode)
                .as("O novo OTP deve ser diferente do anterior")
                .isNotEqualTo(previousCode);

        var afterResend = tx.execute(status ->
                verifications.find(
                        booking.tenantId(),
                        booking.bookingId(),
                        verificationId
                ).orElseThrow()
        );

        assertThat(afterResend).isNotNull();

        assertThat(afterResend.resendCount())
                .as("Quantidade de reenvios")
                .isEqualTo(1);

        assertThat(afterResend.attempts())
                .as("Tentativas após o reenvio")
                .isZero();

        assertThat(afterResend.consumedAt()).isNull();

        assertThat(afterResend.verifiedAt()).isNull();

        assertThat(afterResend.expiresAt())
                .as("O novo desafio não deve estar expirado")
                .isAfter(Instant.now());

        String expectedHash = otpCrypto.hashCode(
                booking.tenantId(),
                verificationId,
                afterResend.channel().name(),
                newCode
        );

        assertThat(afterResend.codeHash()
                .equals(expectedHash))
                .as("O hash persistido deve corresponder ao novo OTP")
                .isTrue();

        var invalid = service.verify(
                booking.tenantId(),
                booking.bookingId(),
                verificationId,
                previousCode
        );

        assertThat(invalid.verified())
                .as("O código anterior deve ser rejeitado")
                .isFalse();

        var afterInvalidAttempt = tx.execute(status ->
                verifications.find(
                        booking.tenantId(),
                        booking.bookingId(),
                        verificationId
                ).orElseThrow()
        );

        assertThat(afterInvalidAttempt).isNotNull();

        assertThat(afterInvalidAttempt.attempts())
                .as("O código anterior deve contabilizar uma tentativa")
                .isEqualTo(1);

        assertThat(afterInvalidAttempt.consumedAt())
                .isNull();

        var valid = service.verify(
                booking.tenantId(),
                booking.bookingId(),
                verificationId,
                newCode
        );

        assertThat(valid.verified())
                .as("O novo código deve ser aceito")
                .isTrue();

        assertThat(valid.accessToken())
                .isNotNull();

        assertThat(countTokens())
                .as("Deve existir exatamente uma credencial")
                .isEqualTo(1);
    }

    @Test
    void shouldAllowManagementNotificationDelivery() {

        var challenge = start();

        OutboxEntry entry = readOutbox(
                challenge.verificationId()
        );

        String code = decrypt(entry).split("\n", -1)[0];

        String codeHash = otpCrypto.hashCode(
                booking.tenantId(),
                challenge.verificationId(),
                "EMAIL",
                code
        );

        UUID claimToken = claim(entry.id());

        assertThat(eligibility.isEligible(
                entry.id(),
                booking.tenantId(),
                challenge.verificationId(),
                claimToken,
                VerificationChannel.EMAIL,
                codeHash,
                destination
        )).isTrue();
    }

    @Test
    void shouldRejectDeliveryWithIncorrectClaimToken() {

        var challenge = start();

        OutboxEntry entry = readOutbox(
                challenge.verificationId()
        );

        String code = decrypt(entry).split("\n", -1)[0];

        String codeHash = otpCrypto.hashCode(
                booking.tenantId(),
                challenge.verificationId(),
                "EMAIL",
                code
        );

        claim(entry.id());

        assertThat(eligibility.isEligible(
                entry.id(),
                booking.tenantId(),
                challenge.verificationId(),
                UUID.randomUUID(),
                VerificationChannel.EMAIL,
                codeHash,
                destination
        )).isFalse();
    }

    @Test
    void shouldRejectDeliveryToDifferentDestination() {

        var challenge = start();

        OutboxEntry entry = readOutbox(
                challenge.verificationId()
        );

        String code = decrypt(entry).split("\n", -1)[0];

        String codeHash = otpCrypto.hashCode(
                booking.tenantId(),
                challenge.verificationId(),
                "EMAIL",
                code
        );

        UUID claimToken = claim(entry.id());

        assertThat(eligibility.isEligible(
                entry.id(),
                booking.tenantId(),
                challenge.verificationId(),
                claimToken,
                VerificationChannel.EMAIL,
                codeHash,
                "another@example.test"
        )).isFalse();
    }

    @Test
    void shouldRejectDeliveryAfterChallengeConsumption() {

        var challenge = start();

        OutboxEntry entry = readOutbox(
                challenge.verificationId()
        );

        String code = decrypt(entry).split("\n", -1)[0];

        String codeHash = otpCrypto.hashCode(
                booking.tenantId(),
                challenge.verificationId(),
                "EMAIL",
                code
        );

        UUID claimToken = claim(entry.id());

        var result = service.verify(
                booking.tenantId(),
                booking.bookingId(),
                challenge.verificationId(),
                code
        );

        assertThat(result.verified()).isTrue();

        assertThat(eligibility.isEligible(
                entry.id(),
                booking.tenantId(),
                challenge.verificationId(),
                claimToken,
                VerificationChannel.EMAIL,
                codeHash,
                destination
        )).isFalse();
    }

    @Test
    void shouldRejectOldNotificationAfterResend() {

        var challenge = start();

        OutboxEntry oldEntry = readOutbox(
                challenge.verificationId()
        );

        String oldCode = decrypt(oldEntry)
                .split("\n", -1)[0];

        String oldHash = otpCrypto.hashCode(
                booking.tenantId(),
                challenge.verificationId(),
                "EMAIL",
                oldCode
        );

        UUID oldClaim = claim(oldEntry.id());

        allowResend(challenge.verificationId());

        assertThat(service.resend(
                booking.tenantId(),
                booking.bookingId(),
                challenge.verificationId()
        )).isTrue();

        assertThat(eligibility.isEligible(
                oldEntry.id(),
                booking.tenantId(),
                challenge.verificationId(),
                oldClaim,
                VerificationChannel.EMAIL,
                oldHash,
                destination
        )).isFalse();

        OutboxEntry newEntry = readOutbox(
                challenge.verificationId()
        );

        assertThat(newEntry.id())
                .isNotEqualTo(oldEntry.id());

        String newCode = decrypt(newEntry)
                .split("\n", -1)[0];

        String newHash = otpCrypto.hashCode(
                booking.tenantId(),
                challenge.verificationId(),
                "EMAIL",
                newCode
        );

        UUID newClaim = claim(newEntry.id());

        assertThat(eligibility.isEligible(
                newEntry.id(),
                booking.tenantId(),
                challenge.verificationId(),
                newClaim,
                VerificationChannel.EMAIL,
                newHash,
                destination
        )).isTrue();
    }

    private PublicBookingAccessVerificationTransactionalService
            .StartResult start() {

        return service.start(
                booking.tenantId(),
                booking.bookingId(),
                destination
        );
    }

    private OutboxEntry readOutbox(UUID verificationId) {

        return jdbc.queryForObject(
                """
                        SELECT id, encrypted_payload
                        FROM otp_notification_outbox
                        WHERE tenant_id = ?
                          AND verification_id = ?
                          AND status = 'PENDING'
                        ORDER BY created_at DESC, id DESC
                        LIMIT 1
                        """,
                (rs, rowNum) -> new OutboxEntry(
                        rs.getObject("id", UUID.class),
                        rs.getString("encrypted_payload")
                ),
                booking.tenantId(),
                verificationId
        );
    }

    private String decrypt(OutboxEntry entry) {

        return payloadCrypto.decrypt(
                booking.tenantId(),
                entry.id(),
                entry.encryptedPayload()
        );
    }

    private String readCode(UUID verificationId) {

        return decrypt(readOutbox(verificationId))
                .split("\n", -1)[0];
    }

    private void allowResend(UUID verificationId) {

        int updated = jdbc.update(
                """
                        UPDATE public_customer_verifications
                        SET created_at = ?,
                            last_sent_at = ?
                        WHERE tenant_id = ?
                          AND id = ?
                          AND purpose = 'BOOKING_MANAGEMENT'
                        """,
                Timestamp.from(
                        Instant.now().minusSeconds(120)
                ),
                Timestamp.from(
                        Instant.now().minusSeconds(61)
                ),
                booking.tenantId(),
                verificationId
        );

        assertThat(updated).isEqualTo(1);
    }

    private UUID claim(UUID notificationId) {

        UUID claimToken = UUID.randomUUID();

        int updated = jdbc.update(
                """
                        UPDATE otp_notification_outbox
                        SET status = 'PROCESSING',
                            claim_token = ?,
                            locked_until =
                                clock_timestamp() + INTERVAL '30 seconds',
                            attempts = attempts + 1
                        WHERE tenant_id = ?
                          AND id = ?
                          AND status = 'PENDING'
                        """,
                claimToken,
                booking.tenantId(),
                notificationId
        );

        assertThat(updated).isEqualTo(1);

        return claimToken;
    }

    private int countTokens() {

        return jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                        FROM public_booking_access_tokens
                        WHERE tenant_id = ?
                          AND booking_id = ?
                        """,
                Integer.class,
                booking.tenantId(),
                booking.bookingId()
        );
    }

    private int countVerifications(UUID verificationId) {

        return jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                        FROM public_customer_verifications
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                Integer.class,
                booking.tenantId(),
                verificationId
        );
    }

    private int countNotifications(UUID verificationId) {

        return jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                        FROM otp_notification_outbox
                        WHERE tenant_id = ?
                          AND verification_id = ?
                        """,
                Integer.class,
                booking.tenantId(),
                verificationId
        );
    }

    private record OutboxEntry(
            UUID id,
            String encryptedPayload
    ) {

        @Override
        public String toString() {

            return "OutboxEntry[id=" + id +
                    ", encryptedPayload=[REDACTED]]";
        }
    }
}
