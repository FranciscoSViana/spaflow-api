package com.spaflow.customer.domain.service;

import com.spaflow.customer.domain.model.CustomerIdentityDecision;
import com.spaflow.customer.domain.model.VerificationChannel;

import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public final class CustomerIdentityPolicy {

    public CustomerIdentityDecision resolve(
            VerificationChannel verifiedChannel,
            Optional<UUID> phoneCustomer,
            Set<UUID> emailCustomers
    ) {

        Objects.requireNonNull(verifiedChannel);
        Objects.requireNonNull(phoneCustomer);

        emailCustomers = Set.copyOf(emailCustomers);

        return switch (verifiedChannel) {

            case EMAIL -> resolveByEmail(
                    phoneCustomer,
                    emailCustomers
            );

            case SMS -> resolveByPhone(
                    phoneCustomer,
                    emailCustomers
            );
        };
    }

    private CustomerIdentityDecision resolveByEmail(
            Optional<UUID> phoneCustomer,
            Set<UUID> emailCustomers
    ) {

        if (emailCustomers.size() > 1) {
            return CustomerIdentityDecision.conflict();
        }

        if (emailCustomers.isEmpty()) {

            return phoneCustomer.isPresent()
                    ? CustomerIdentityDecision.conflict()
                    : CustomerIdentityDecision.newCustomer();
        }

        UUID verifiedCustomer =
                emailCustomers.iterator().next();

        if (phoneCustomer.isPresent()
                && !phoneCustomer.get().equals(verifiedCustomer)) {

            return CustomerIdentityDecision.conflict();
        }

        return CustomerIdentityDecision.existing(
                verifiedCustomer
        );
    }

    private CustomerIdentityDecision resolveByPhone(
            Optional<UUID> phoneCustomer,
            Set<UUID> emailCustomers
    ) {

        if (phoneCustomer.isEmpty()) {

            return emailCustomers.isEmpty()
                    ? CustomerIdentityDecision.newCustomer()
                    : CustomerIdentityDecision.conflict();
        }

        UUID verifiedCustomer = phoneCustomer.get();

        boolean conflictingEmail = emailCustomers.stream()
                .anyMatch(id -> !id.equals(verifiedCustomer));

        if (conflictingEmail) {

            return CustomerIdentityDecision.conflict();
        }

        return CustomerIdentityDecision.existing(
                verifiedCustomer
        );
    }
}
