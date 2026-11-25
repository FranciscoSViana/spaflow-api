package com.spaflow.customer.application.usecase;

import com.spaflow.customer.application.port.out.CustomerIdentityRepositoryPort;
import com.spaflow.customer.application.port.out.CustomerVerificationRepositoryPort;
import com.spaflow.customer.domain.model.CustomerIdentityDecision;
import com.spaflow.customer.domain.service.CustomerIdentityPolicy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

@Service
public class ResolvePublicCustomerIdentityUseCase {

    private final CustomerIdentityRepositoryPort repository;

    private final CustomerIdentityPolicy policy =
            new CustomerIdentityPolicy();

    public ResolvePublicCustomerIdentityUseCase(
            CustomerIdentityRepositoryPort repository
    ) {
        this.repository = repository;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public CustomerIdentityDecision execute(
            UUID tenantId,
            CustomerVerificationRepositoryPort.Verification verification
    ) {

        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(verification);

        Instant now = Instant.now();

        validateVerification(
                tenantId,
                verification,
                now
        );

        String email = verification.email()
                .trim()
                .toLowerCase(Locale.ROOT);

        String phone = verification.phone().trim();

        var phoneCustomer = repository.findByPhone(
                tenantId,
                phone
        );

        var emailCustomers = repository.findByEmail(
                tenantId,
                email
        );

        return policy.resolve(
                verification.channel(),
                phoneCustomer,
                emailCustomers
        );
    }

    private void validateVerification(
            UUID tenantId,
            CustomerVerificationRepositoryPort.Verification verification,
            Instant now
    ) {

        boolean invalid =
                !tenantId.equals(verification.tenantId())
                        || verification.channel() == null
                        || verification.verifiedAt() == null
                        || verification.verifiedAt().isAfter(now)
                        || verification.tokenHash() == null
                        || verification.tokenHash().isBlank()
                        || verification.tokenExpiresAt() == null
                        || !verification.tokenExpiresAt().isAfter(now)
                        || verification.consumedAt() != null;

        if (invalid) {

            throw new IllegalArgumentException(
                    "Verificação de cliente inválida."
            );
        }
    }
}
