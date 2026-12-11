package com.spaflow.identity.domain.model;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record CustomerAccount(
        UUID userId,
        CustomerAccountStatus status,
        Instant createdAt,
        Instant updatedAt
) {

    public CustomerAccount {

        Objects.requireNonNull(userId);
        Objects.requireNonNull(status);
        Objects.requireNonNull(createdAt);
        Objects.requireNonNull(updatedAt);

        if (updatedAt.isBefore(createdAt)) {
            throw new IllegalArgumentException(
                    "Data de atualização inválida."
            );
        }
    }

    public static CustomerAccount create(
            UUID userId,
            Instant now
    ) {

        return new CustomerAccount(
                userId,
                CustomerAccountStatus.ACTIVE,
                now,
                now
        );
    }

    public boolean canAuthenticate() {
        return status.canAuthenticate();
    }

    public CustomerAccount disable(Instant now) {

        Objects.requireNonNull(now);

        if (status == CustomerAccountStatus.DISABLED) {
            return this;
        }

        if (now.isBefore(updatedAt)) {
            throw new IllegalArgumentException(
                    "Data de desativação inválida."
            );
        }

        return new CustomerAccount(
                userId,
                CustomerAccountStatus.DISABLED,
                createdAt,
                now
        );
    }
}
