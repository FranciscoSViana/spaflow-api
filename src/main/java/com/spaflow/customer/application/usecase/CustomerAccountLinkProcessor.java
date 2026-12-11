package com.spaflow.customer.application.usecase;

import com.spaflow.customer.application.exception.InvalidCustomerLinkAuthorizationException;
import com.spaflow.customer.application.port.out.*;
import com.spaflow.customer.domain.model.CustomerAccountLink;
import com.spaflow.customer.domain.model.CustomerAccountLinkAudit;
import com.spaflow.customer.domain.model.CustomerAccountLinkAuthorization;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

@Component
@Transactional(propagation = Propagation.MANDATORY)
public class CustomerAccountLinkProcessor {

    private final CustomerAccountLinkAuthorizationPort authorizations;
    private final CustomerAccountLinkRepositoryPort links;
    private final CustomerAccountLinkAuditPort audit;
    private final CustomerLinkEligibilityPort eligibility;
    private final CustomerLinkSecurityPort security;
    private final Clock clock;

    public CustomerAccountLinkProcessor(
            CustomerAccountLinkAuthorizationPort authorizations,
            CustomerAccountLinkRepositoryPort links,
            CustomerAccountLinkAuditPort audit,
            CustomerLinkEligibilityPort eligibility,
            CustomerLinkSecurityPort security,
            Clock clock
    ) {
        this.authorizations = authorizations;
        this.links = links;
        this.audit = audit;
        this.eligibility = eligibility;
        this.security = security;
        this.clock = clock;
    }

    public CustomerAccountLink process(
            UUID userId,
            CustomerAccountLinkAuthorization authorization
    ) {

        if (!authorization.canConsume(
                userId,
                clock.instant()
        )) {
            throw invalid();
        }

        UUID tenantId = authorization.tenantId();
        UUID customerId = authorization.customerId();

        if (!eligibility.lockEligibleCustomer(
                tenantId,
                customerId
        )) {
            throw invalid();
        }

        if (!security.matchesCurrentState(
                authorization.id(),
                userId
        )) {
            throw invalid();
        }

        Instant now = clock.instant();

        if (!authorization.canConsume(userId, now)) {
            throw invalid();
        }

        var existing = links.findByUserIdAndTenantId(
                userId,
                tenantId
        );

        if (existing.isPresent()) {

            var link = existing.get();

            if (!link.customerId().equals(customerId)) {
                throw invalid();
            }

            consume(authorization, userId, now);

            return link;
        }

        var link = CustomerAccountLink.create(
                userId,
                tenantId,
                customerId,
                now
        );

        if (!links.insertIfAbsent(link)) {
            throw invalid();
        }

        consume(authorization, userId, now);

        audit.append(
                CustomerAccountLinkAudit.created(
                        userId,
                        tenantId,
                        customerId,
                        authorization.proofType(),
                        now
                )
        );

        return link;
    }

    private void consume(
            CustomerAccountLinkAuthorization authorization,
            UUID userId,
            Instant now
    ) {

        if (!authorizations.consume(
                authorization.id(),
                userId,
                now
        )) {
            throw invalid();
        }
    }

    private InvalidCustomerLinkAuthorizationException invalid() {

        return new InvalidCustomerLinkAuthorizationException();
    }
}
