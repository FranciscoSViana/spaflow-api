package com.spaflow.customer.domain.model;

import java.util.Objects;
import java.util.UUID;

public record CustomerIdentityDecision(
        Type type,
        UUID customerId
) {

    public enum Type {
        EXISTING_CUSTOMER,
        NEW_CUSTOMER,
        CONFLICT
    }

    public CustomerIdentityDecision {

        Objects.requireNonNull(type);

        if (type == Type.EXISTING_CUSTOMER
                && customerId == null) {

            throw new IllegalArgumentException(
                    "Cliente existente exige identificador."
            );
        }

        if (type != Type.EXISTING_CUSTOMER
                && customerId != null) {

            throw new IllegalArgumentException(
                    "Identificador de cliente não permitido."
            );
        }
    }

    public static CustomerIdentityDecision existing(
            UUID customerId
    ) {

        return new CustomerIdentityDecision(
                Type.EXISTING_CUSTOMER,
                customerId
        );
    }

    public static CustomerIdentityDecision newCustomer() {

        return new CustomerIdentityDecision(
                Type.NEW_CUSTOMER,
                null
        );
    }

    public static CustomerIdentityDecision conflict() {

        return new CustomerIdentityDecision(
                Type.CONFLICT,
                null
        );
    }
}
