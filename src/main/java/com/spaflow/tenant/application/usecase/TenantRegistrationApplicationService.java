package com.spaflow.tenant.application.usecase;

import com.spaflow.notification.application.port.out.NotificationPayloadCryptoPort;
import com.spaflow.tenant.application.port.in.TenantRegistrationUseCase;
import com.spaflow.tenant.application.port.out.TenantRegistrationOutboxPort;
import com.spaflow.tenant.application.port.out.TenantRegistrationRepositoryPort;
import com.spaflow.tenant.domain.model.TenantRegistration;
import com.spaflow.tenant.domain.model.TenantRegistrationData;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;
import java.util.UUID;

@Service
public class TenantRegistrationApplicationService
        implements TenantRegistrationUseCase {

    private final TenantRegistrationRepositoryPort repository;

    private final TenantRegistrationOutboxPort outbox;

    private final TenantRegistrationTokenService tokens;

    private final TenantRegistrationVerificationMailFactory mailFactory;

    private final NotificationPayloadCryptoPort crypto;

    private final String currentTermsVersion;

    public TenantRegistrationApplicationService(
            TenantRegistrationRepositoryPort repository,
            TenantRegistrationOutboxPort outbox,
            TenantRegistrationTokenService tokens,
            TenantRegistrationVerificationMailFactory mailFactory,
            NotificationPayloadCryptoPort crypto,
            @Value("${spaflow.tenant.registration.terms-version:v1}")
            String currentTermsVersion
    ) {

        this.repository = repository;

        this.outbox = outbox;

        this.tokens = tokens;

        this.mailFactory = mailFactory;

        this.crypto = crypto;

        this.currentTermsVersion =
                currentTermsVersion;
    }

    @Override
    @Transactional
    public SubmissionResult register(
            UUID idempotencyKey,
            TenantRegistrationData data,
            boolean termsAccepted
    ) {

        Objects.requireNonNull(idempotencyKey);

        Objects.requireNonNull(data);

        if (!termsAccepted
                || !currentTermsVersion.equals(
                data.termsVersion()
        )) {

            throw new IllegalArgumentException(
                    "Aceite dos termos vigentes obrigatorio."
            );
        }

        TenantRegistration registration =
                TenantRegistration.create(
                        idempotencyKey,
                        data
                );

        if (!repository.insert(registration)) {

            TenantRegistration existing =
                    repository.findByIdempotencyKey(
                            idempotencyKey
                    ).orElseThrow(
                            IllegalStateException::new
                    );

            if (!existing.matches(data)) {

                throw new IdempotencyConflictException();
            }

            return new SubmissionResult(
                    existing.id(),
                    true
            );
        }

        issueVerification(registration);

        return new SubmissionResult(
                registration.id(),
                false
        );
    }

    @Override
    @Transactional
    public boolean verifyEmail(
            String rawToken
    ) {

        if (rawToken == null
                || !rawToken.matches(
                "[A-Za-z0-9_-]{43}"
        )) {

            return false;
        }

        String tokenHash =
                tokens.hash(rawToken);

        var registrationId =
                repository.findRegistrationIdByTokenHash(
                        tokenHash
                );

        if (registrationId.isEmpty()) {

            return false;
        }

        var registration =
                repository.findByIdForUpdate(
                        registrationId.orElseThrow()
                );

        if (registration.isEmpty()
                || !registration.orElseThrow()
                .canVerifyEmail()) {

            return false;
        }

        var consumedAt =
                repository.consumeVerification(
                        registration.orElseThrow().id(),
                        tokenHash
                );

        if (consumedAt.isEmpty()) {

            return false;
        }

        boolean verified =
                repository.markEmailVerified(
                        registration.orElseThrow().id(),
                        consumedAt.orElseThrow()
                );

        if (!verified) {

            throw new IllegalStateException(
                    "Falha na confirmacao da solicitacao."
            );
        }

        return true;
    }

    @Override
    @Transactional
    public void resendVerification(
            UUID registrationId,
            String ownerEmail
    ) {

        Objects.requireNonNull(registrationId);

        String normalizedEmail =
                TenantRegistrationData.normalizeEmail(
                        ownerEmail
                );

        var candidate =
                repository.findByIdForUpdate(
                        registrationId
                );

        if (candidate.isEmpty()) {

            return;
        }

        TenantRegistration registration =
                candidate.orElseThrow();

        if (!registration.canVerifyEmail()
                || !registration.data()
                .ownerEmail()
                .equals(normalizedEmail)) {

            return;
        }

        repository.revokeOutstandingVerifications(
                registration.id()
        );

        issueVerification(registration);
    }

    private void issueVerification(
            TenantRegistration registration
    ) {

        var issuedToken =
                tokens.issue(
                        repository.databaseNow()
                );

        UUID verificationId =
                UUID.randomUUID();

        UUID messageId =
                UUID.randomUUID();

        repository.insertVerification(
                verificationId,
                registration.id(),
                issuedToken.tokenHash(),
                issuedToken.createdAt(),
                issuedToken.expiresAt()
        );

        var message =
                mailFactory.create(
                        registration,
                        issuedToken.rawToken()
                );

        var encryptedPayload =
                crypto.encrypt(
                        registration.id(),
                        messageId,
                        message
                );

        outbox.enqueue(
                messageId,
                verificationId,
                encryptedPayload
        );
    }
}
