package com.spaflow.tenant.domain.model;

import java.util.Objects;
import java.util.UUID;

public record TenantRegistration(

        UUID id,

        UUID idempotencyKey,

        TenantRegistrationData data,

        TenantRegistrationStatus status

) {

    public TenantRegistration {

        Objects.requireNonNull(id);

        Objects.requireNonNull(idempotencyKey);

        Objects.requireNonNull(data);

        Objects.requireNonNull(status);
    }

    public static TenantRegistration create(
            UUID idempotencyKey,
            TenantRegistrationData data
    ) {

        return new TenantRegistration(
                UUID.randomUUID(),
                idempotencyKey,
                data,
                TenantRegistrationStatus
                        .PENDING_EMAIL_VERIFICATION
        );
    }

    public boolean canVerifyEmail() {

        return status.canVerifyEmail();
    }

    public boolean matches(
            TenantRegistrationData candidate
    ) {

        return data.equals(candidate);
    }

    @Override
    public String toString() {

        return "TenantRegistration["
                + "id=" + id
                + ", status=" + status
                + ", data=REDACTED"
                + "]";
    }
}
