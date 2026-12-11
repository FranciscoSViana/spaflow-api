package com.spaflow.customer.application.usecase;

import com.spaflow.customer.application.dto.IssuedCustomerLinkAuthorization;
import com.spaflow.customer.application.exception.InvalidCustomerLinkAuthorizationException;
import com.spaflow.customer.application.port.in.IssueCustomerLinkAuthorizationUseCase;
import com.spaflow.customer.application.port.out.*;
import com.spaflow.customer.domain.model.CustomerAccountLinkAuthorization;
import com.spaflow.customer.domain.model.CustomerAccountLinkProof;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

@Service
public class IssueCustomerLinkAuthorizationApplicationService
        implements IssueCustomerLinkAuthorizationUseCase {

    private static final Duration AUTHORIZATION_TTL =
            Duration.ofMinutes(15);

    private final SecureRandom secureRandom =
            new SecureRandom();

    private final CustomerLinkAdministratorPort administrators;
    private final CustomerLinkEligibilityPort eligibility;
    private final CustomerLinkSecurityPort security;
    private final CustomerAccountLinkRepositoryPort links;
    private final CustomerAccountLinkAuthorizationPort authorizations;
    private final CustomerLinkAuthorizationIssuerPort issuer;
    private final CustomerLinkTokenHasher hasher;
    private final Clock clock;

    public IssueCustomerLinkAuthorizationApplicationService(
            CustomerLinkAdministratorPort administrators,
            CustomerLinkEligibilityPort eligibility,
            CustomerLinkSecurityPort security,
            CustomerAccountLinkRepositoryPort links,
            CustomerAccountLinkAuthorizationPort authorizations,
            CustomerLinkAuthorizationIssuerPort issuer,
            CustomerLinkTokenHasher hasher,
            Clock clock
    ) {

        this.administrators = administrators;
        this.eligibility = eligibility;
        this.security = security;
        this.links = links;
        this.authorizations = authorizations;
        this.issuer = issuer;
        this.hasher = hasher;
        this.clock = clock;
    }

    @Override
    @Transactional
    public IssuedCustomerLinkAuthorization issue(
            UUID administratorUserId,
            UUID tenantId,
            UUID customerId,
            UUID customerUserId
    ) {

        if (administratorUserId == null
                || tenantId == null
                || customerId == null
                || customerUserId == null
                || administratorUserId.equals(customerUserId)) {

            throw invalid();
        }

        if (!administrators.canAuthorize(
                administratorUserId,
                tenantId
        )) {

            throw invalid();
        }

        if (!eligibility.lockActiveAccount(customerUserId)) {

            throw invalid();
        }

        if (!eligibility.lockEligibleCustomer(
                tenantId,
                customerId
        )) {

            throw invalid();
        }

        if (links.findByUserIdAndTenantId(
                customerUserId,
                tenantId
        ).isPresent()) {

            throw invalid();
        }

        if (links.findByTenantIdAndCustomerId(
                tenantId,
                customerId
        ).isPresent()) {

            throw invalid();
        }

        var snapshot = security.capture(
                customerUserId,
                tenantId,
                customerId
        ).orElseThrow(this::invalid);

        Instant now = clock.instant();

        authorizations.revokeOutstanding(
                customerUserId,
                tenantId,
                now
        );

        String rawToken = generateToken();

        var authorization =
                new CustomerAccountLinkAuthorization(
                        UUID.randomUUID(),
                        customerUserId,
                        tenantId,
                        customerId,
                        hasher.hash(rawToken),
                        CustomerAccountLinkProof.AUTHORIZED_REVIEW,
                        now,
                        now.plus(AUTHORIZATION_TTL),
                        null,
                        null
                );

        issuer.insert(
                authorization,
                snapshot,
                administratorUserId
        );

        return new IssuedCustomerLinkAuthorization(
                authorization.id(),
                rawToken,
                authorization.expiresAt()
        );
    }

    private String generateToken() {

        byte[] bytes = new byte[32];

        secureRandom.nextBytes(bytes);

        return Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(bytes);
    }

    private InvalidCustomerLinkAuthorizationException invalid() {

        return new InvalidCustomerLinkAuthorizationException();
    }
}
