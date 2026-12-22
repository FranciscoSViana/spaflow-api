package com.spaflow.tenant.application.port.in;

import com.spaflow.tenant.domain.model.TenantRegistrationData;

import java.util.UUID;

public interface TenantRegistrationUseCase {

    RegistrationAvailability availability();

    record RegistrationAvailability(
            boolean open,
            String termsVersion
    ) {
    }

    final class RegistrationClosedException
            extends RuntimeException {

        public RegistrationClosedException() {

            super("As inscricoes estao temporariamente fechadas.");
        }
    }

    SubmissionResult register(
            UUID idempotencyKey,
            TenantRegistrationData data,
            boolean termsAccepted
    );

    boolean verifyEmail(
            String rawToken
    );

    void resendVerification(
            UUID registrationId,
            String ownerEmail
    );

    record SubmissionResult(

            UUID registrationId,

            boolean replayed

    ) {
    }

    final class IdempotencyConflictException
            extends RuntimeException {

        public IdempotencyConflictException() {

            super(
                    "Chave de idempotencia utilizada "
                            + "com dados diferentes."
            );
        }
    }
}
