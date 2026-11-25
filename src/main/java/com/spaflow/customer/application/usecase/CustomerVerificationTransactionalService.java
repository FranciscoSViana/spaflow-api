package com.spaflow.customer.application.usecase;

import com.spaflow.customer.application.port.out.CustomerVerificationRepositoryPort;
import com.spaflow.customer.application.port.out.OtpNotificationOutboxRepositoryPort;
import com.spaflow.customer.domain.model.VerificationChannel;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static com.spaflow.customer.application.usecase
        .PublicCustomerVerificationService.StartResult;
import static com.spaflow.customer.application.usecase
        .PublicCustomerVerificationService.VerifyResult;

@Service
public class CustomerVerificationTransactionalService {

    private static final int MAX_ATTEMPTS = 5;
    private static final int MAX_RESENDS = 3;

    private final CustomerVerificationRepositoryPort repository;
    private final OtpCryptoService crypto;
    private final OtpNotificationOutboxRepositoryPort outbox;
    private final OtpPayloadCryptoService payloadCrypto;

    private final Duration otpTtl;
    private final Duration tokenTtl;
    private final Duration resendCooldown;

    public CustomerVerificationTransactionalService(
            CustomerVerificationRepositoryPort repository,
            OtpCryptoService crypto,
            OtpNotificationOutboxRepositoryPort outbox,
            OtpPayloadCryptoService payloadCrypto,

            @Value("${spaflow.public-booking.verification.otp-ttl:PT5M}")
            Duration otpTtl,

            @Value("${spaflow.public-booking.verification.token-ttl:PT10M}")
            Duration tokenTtl,

            @Value("${spaflow.public-booking.verification.resend-cooldown:PT60S}")
            Duration resendCooldown
    ) {

        this.repository = repository;
        this.crypto = crypto;
        this.outbox = outbox;
        this.payloadCrypto = payloadCrypto;
        this.otpTtl = otpTtl;
        this.tokenTtl = tokenTtl;
        this.resendCooldown = resendCooldown;
    }

    @Transactional
    public StartResult start(
            UUID tenantId,
            String fullName,
            String email,
            String phone,
            VerificationChannel channel
    ) {

        UUID verificationId = UUID.randomUUID();

        Instant expiresAt = Instant.now().plus(otpTtl);

        String code = crypto.generateCode();

        String codeHash = crypto.hashCode(
                tenantId,
                verificationId,
                channel.name(),
                code
        );

        repository.create(
                verificationId,
                tenantId,
                fullName,
                email,
                phone,
                channel,
                codeHash,
                expiresAt
        );

        enqueueOtp(
                tenantId,
                verificationId,
                channel,
                destination(channel, email, phone),
                code,
                expiresAt
        );

        return new StartResult(
                verificationId,
                channel,
                expiresAt
        );
    }

    @Transactional
    public VerifyResult verify(
            UUID tenantId,
            UUID verificationId,
            String submittedCode
    ) {

        var optional = repository.findForUpdate(
                tenantId,
                verificationId
        );

        if (optional.isEmpty()) {
            return VerifyResult.invalid();
        }

        var verification = optional.get();

        Instant now = Instant.now();

        if (verification.consumedAt() != null
                || verification.verifiedAt() != null
                || verification.tokenHash() != null
                || !verification.expiresAt().isAfter(now)
                || verification.attempts() >= MAX_ATTEMPTS) {

            return VerifyResult.invalid();
        }

        boolean valid = crypto.matchesCode(
                tenantId,
                verificationId,
                verification.channel().name(),
                submittedCode,
                verification.codeHash()
        );

        if (!valid) {

            repository.registerFailedAttempt(
                    tenantId,
                    verificationId,
                    MAX_ATTEMPTS
            );

            return VerifyResult.invalid();
        }

        String token = crypto.generateToken();

        String tokenHash = crypto.hashToken(token);

        Instant tokenExpiresAt = now.plus(tokenTtl);

        boolean updated = repository.markVerified(
                tenantId,
                verificationId,
                verification.channel(),
                now,
                tokenHash,
                tokenExpiresAt
        );

        if (!updated) {
            return VerifyResult.invalid();
        }

        outbox.cancelPending(
                tenantId,
                verificationId
        );

        return new VerifyResult(
                true,
                token,
                tokenExpiresAt
        );
    }

    @Transactional
    public boolean resend(
            UUID tenantId,
            UUID verificationId
    ) {

        var optional = repository.findForUpdate(
                tenantId,
                verificationId
        );

        if (optional.isEmpty()) {
            return false;
        }

        var verification = optional.get();

        Instant now = Instant.now();

        if (!canResend(verification, now)) {
            return false;
        }

        String code = generateReplacementCode(
                verification
        );

        String hash = crypto.hashCode(
                tenantId,
                verificationId,
                verification.channel().name(),
                code
        );

        Instant expiresAt = now.plus(otpTtl);

        boolean updated = repository.replaceCode(
                tenantId,
                verificationId,
                verification.channel(),
                hash,
                expiresAt,
                now,
                MAX_RESENDS,
                now.minus(resendCooldown)
        );

        if (!updated) {
            return false;
        }

        String destination = destination(
                verification.channel(),
                verification.email(),
                verification.phone()
        );

        outbox.cancelPending(
                tenantId,
                verificationId
        );

        enqueueOtp(
                tenantId,
                verificationId,
                verification.channel(),
                destination,
                code,
                expiresAt
        );

        return true;
    }

    boolean canResend(
            CustomerVerificationRepositoryPort.Verification verification,
            Instant now
    ) {

        return verification.consumedAt() == null
                && verification.verifiedAt() == null
                && verification.tokenHash() == null
                && verification.resendCount() < MAX_RESENDS
                && !verification.lastSentAt()
                .plus(resendCooldown)
                .isAfter(now);
    }

    private String destination(
            VerificationChannel channel,
            String email,
            String phone
    ) {

        return channel == VerificationChannel.EMAIL
                ? email
                : phone;
    }

    private void enqueueOtp(
            UUID tenantId,
            UUID verificationId,
            VerificationChannel channel,
            String destination,
            String code,
            Instant expiresAt
    ) {

        UUID notificationId = UUID.randomUUID();

        String plaintext = code + "\n" + destination;

        String encrypted = payloadCrypto.encrypt(
                tenantId,
                notificationId,
                plaintext
        );

        outbox.enqueue(
                notificationId,
                tenantId,
                verificationId,
                channel,
                encrypted,
                payloadCrypto.keyVersion(),
                expiresAt
        );
    }

    private String generateReplacementCode(
            CustomerVerificationRepositoryPort.Verification verification
    ) {

        for (int attempt = 0; attempt < 10; attempt++) {

            String candidate = crypto.generateCode();

            boolean matchesPreviousCode = crypto.matchesCode(
                    verification.tenantId(),
                    verification.id(),
                    verification.channel().name(),
                    candidate,
                    verification.codeHash()
            );

            if (!matchesPreviousCode) {
                return candidate;
            }
        }

        throw new IllegalStateException(
                "Não foi possível gerar um novo código OTP."
        );
    }
}
