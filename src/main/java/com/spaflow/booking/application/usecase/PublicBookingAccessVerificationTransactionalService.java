package com.spaflow.booking.application.usecase;

import com.spaflow.booking.application.port.out.PublicBookingAccessTokenRepositoryPort;
import com.spaflow.booking.application.port.out.PublicBookingAccessVerificationRepositoryPort;
import com.spaflow.booking.application.port.out.PublicBookingVerifiedContactRepositoryPort;
import com.spaflow.booking.application.port.out.PublicBookingVerifiedContactRepositoryPort.VerifiedContact;
import com.spaflow.booking.domain.model.PublicBookingAccessToken;
import com.spaflow.booking.domain.model.PublicBookingAccessVerification;
import com.spaflow.customer.application.port.out.OtpNotificationOutboxRepositoryPort;
import com.spaflow.customer.application.usecase.OtpCryptoService;
import com.spaflow.customer.application.usecase.OtpPayloadCryptoService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

@Service
public class PublicBookingAccessVerificationTransactionalService {

    private final PublicBookingAccessVerificationRepositoryPort
            verifications;

    private final PublicBookingVerifiedContactRepositoryPort
            contacts;

    private final MatchPublicBookingVerifiedContactUseCase
            matchContact;

    private final PublicBookingAccessTokenRepositoryPort tokens;

    private final OtpNotificationOutboxRepositoryPort outbox;

    private final OtpCryptoService otpCrypto;

    private final OtpPayloadCryptoService payloadCrypto;

    private final PublicBookingAccessTokenCryptoService tokenCrypto;

    private final Clock clock;

    private final Duration otpTtl;

    private final Duration tokenTtl;

    private final Duration resendCooldown;

    public PublicBookingAccessVerificationTransactionalService(
            PublicBookingAccessVerificationRepositoryPort verifications,
            PublicBookingVerifiedContactRepositoryPort contacts,
            MatchPublicBookingVerifiedContactUseCase matchContact,
            PublicBookingAccessTokenRepositoryPort tokens,
            OtpNotificationOutboxRepositoryPort outbox,
            OtpCryptoService otpCrypto,
            OtpPayloadCryptoService payloadCrypto,
            PublicBookingAccessTokenCryptoService tokenCrypto,
            Clock clock,

            @Value("${spaflow.public-booking.verification.otp-ttl:PT5M}")
            Duration otpTtl,

            @Value("${spaflow.public-booking.management.access-token-ttl:PT30M}")
            Duration tokenTtl,

            @Value("${spaflow.public-booking.verification.resend-cooldown:PT60S}")
            Duration resendCooldown
    ) {

        this.verifications = verifications;
        this.contacts = contacts;
        this.matchContact = matchContact;
        this.tokens = tokens;
        this.outbox = outbox;
        this.otpCrypto = otpCrypto;
        this.payloadCrypto = payloadCrypto;
        this.tokenCrypto = tokenCrypto;
        this.clock = clock;

        this.otpTtl = validateDuration(
                otpTtl,
                Duration.ofMinutes(15)
        );

        this.tokenTtl = validateDuration(
                tokenTtl,
                Duration.ofHours(1)
        );

        this.resendCooldown = validateDuration(
                resendCooldown,
                Duration.ofMinutes(15)
        );
    }

    @Transactional
    public StartResult start(
            UUID tenantId,
            UUID bookingId,
            String submittedContact
    ) {

        UUID verificationId = UUID.randomUUID();

        Instant now = clock.instant();

        Instant expiresAt = now.plus(otpTtl);

        StartResult result = new StartResult(
                verificationId,
                expiresAt
        );

        var optional = matchContact.execute(
                tenantId,
                bookingId,
                submittedContact
        );

        // Resposta indistinguível para contato incorreto
        // ou agendamento inexistente.
        if (optional.isEmpty()) {
            return result;
        }

        VerifiedContact contact = optional.get();

        String code = otpCrypto.generateCode();

        String codeHash = otpCrypto.hashCode(
                tenantId,
                verificationId,
                contact.channel().name(),
                code
        );

        verifications.create(
                verificationId,
                contact,
                codeHash,
                now,
                expiresAt
        );

        enqueueOtp(
                verificationId,
                contact,
                code,
                expiresAt
        );

        return result;
    }

    @Transactional
    public boolean resend(
            UUID tenantId,
            UUID bookingId,
            UUID verificationId
    ) {

        var optional = verifications.findForUpdate(
                tenantId,
                bookingId,
                verificationId
        );

        if (optional.isEmpty()) {
            return false;
        }

        PublicBookingAccessVerification verification =
                optional.get();

        Instant now = clock.instant();

        if (!verification.canResendAt(
                now,
                resendCooldown
        )) {
            return false;
        }

        var contactOptional = contacts.find(
                tenantId,
                bookingId
        );

        if (contactOptional.isEmpty()) {
            return false;
        }

        VerifiedContact contact = contactOptional.get();

        if (contact.channel() != verification.channel()) {
            return false;
        }

        String code = generateReplacementCode(
                verification
        );

        String hash = otpCrypto.hashCode(
                tenantId,
                verificationId,
                verification.channel().name(),
                code
        );

        Instant expiresAt = now.plus(otpTtl);

        boolean updated = verifications.replaceCode(
                tenantId,
                bookingId,
                verificationId,
                hash,
                expiresAt,
                now,
                now.minus(resendCooldown)
        );

        if (!updated) {
            return false;
        }

        outbox.cancelPending(
                tenantId,
                verificationId
        );

        enqueueOtp(
                verificationId,
                contact,
                code,
                expiresAt
        );

        return true;
    }

    @Transactional
    public VerifyResult verify(
            UUID tenantId,
            UUID bookingId,
            UUID verificationId,
            String submittedCode
    ) {

        var optional = verifications.findForUpdate(
                tenantId,
                bookingId,
                verificationId
        );

        if (optional.isEmpty()) {
            return VerifyResult.invalid();
        }

        PublicBookingAccessVerification verification =
                optional.get();

        // Obter o horário após adquirir o bloqueio.
        Instant now = clock.instant();

        if (!verification.canVerifyAt(now)) {
            return VerifyResult.invalid();
        }

        boolean valid = otpCrypto.matchesCode(
                tenantId,
                verificationId,
                verification.channel().name(),
                submittedCode,
                verification.codeHash()
        );

        if (!valid) {

            verifications.registerFailedAttempt(
                    tenantId,
                    bookingId,
                    verificationId,
                    now
            );

            return VerifyResult.invalid();
        }

        String rawToken = tokenCrypto.generateToken();

        String tokenHash = tokenCrypto.hashToken(
                rawToken
        );

        Instant tokenExpiresAt = now.plus(tokenTtl);

        boolean consumed =
                verifications.markVerifiedAndConsumed(
                        tenantId,
                        bookingId,
                        verificationId,
                        now
                );

        if (!consumed) {
            return VerifyResult.invalid();
        }

        PublicBookingAccessToken accessToken =
                new PublicBookingAccessToken(
                        UUID.randomUUID(),
                        tenantId,
                        bookingId,
                        tokenHash,
                        now,
                        tokenExpiresAt,
                        null
                );

        tokens.save(accessToken);

        outbox.cancelPending(
                tenantId,
                verificationId
        );

        return new VerifyResult(
                true,
                rawToken,
                tokenExpiresAt
        );
    }

    private void enqueueOtp(
            UUID verificationId,
            VerifiedContact contact,
            String code,
            Instant expiresAt
    ) {

        UUID notificationId = UUID.randomUUID();

        String plaintext =
                code + "\n" + contact.destination();

        String encrypted = payloadCrypto.encrypt(
                contact.tenantId(),
                notificationId,
                plaintext
        );

        outbox.enqueue(
                notificationId,
                contact.tenantId(),
                verificationId,
                contact.channel(),
                encrypted,
                payloadCrypto.keyVersion(),
                expiresAt
        );
    }

    private String generateReplacementCode(
            PublicBookingAccessVerification verification
    ) {

        for (int attempt = 0; attempt < 10; attempt++) {

            String candidate = otpCrypto.generateCode();

            boolean matchesPrevious = otpCrypto.matchesCode(
                    verification.tenantId(),
                    verification.id(),
                    verification.channel().name(),
                    candidate,
                    verification.codeHash()
            );

            if (!matchesPrevious) {
                return candidate;
            }
        }

        throw new IllegalStateException(
                "Não foi possível gerar um novo código OTP."
        );
    }

    private static Duration validateDuration(
            Duration duration,
            Duration maximum
    ) {

        if (duration == null
                || duration.isZero()
                || duration.isNegative()
                || duration.compareTo(maximum) > 0) {

            throw new IllegalArgumentException(
                    "Configuração de duração inválida."
            );
        }

        return duration;
    }

    public record StartResult(
            UUID verificationId,
            Instant expiresAt
    ) {
    }

    public record VerifyResult(
            boolean verified,
            String accessToken,
            Instant expiresAt
    ) {

        public static VerifyResult invalid() {

            return new VerifyResult(
                    false,
                    null,
                    null
            );
        }

        @Override
        public String toString() {

            return "VerifyResult[" +
                    "verified=" + verified +
                    ", accessToken=[REDACTED]" +
                    ", expiresAt=" + expiresAt +
                    "]";
        }
    }
}
