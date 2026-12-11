package com.spaflow.customer.application.usecase;

import com.spaflow.customer.application.exception.InvalidCustomerLinkAuthorizationException;
import com.spaflow.customer.application.port.in.LinkCustomerAccountUseCase;
import com.spaflow.customer.application.port.out.*;
import com.spaflow.customer.domain.model.CustomerAccountLink;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.UUID;

@Service
public class LinkCustomerAccountApplicationService
        implements LinkCustomerAccountUseCase {

    private final CustomerAccountLinkAuthorizationPort authorizations;
    private final CustomerLinkEligibilityPort eligibility;
    private final CustomerLinkTokenHasher tokenHasher;
    private final CustomerAccountLinkProcessor processor;

    public LinkCustomerAccountApplicationService(
            CustomerAccountLinkAuthorizationPort authorizations,
            CustomerAccountLinkRepositoryPort links,
            CustomerAccountLinkAuditPort audit,
            CustomerLinkEligibilityPort eligibility,
            CustomerLinkSecurityPort security,
            CustomerLinkTokenHasher tokenHasher,
            Clock clock
    ) {

        this.authorizations = authorizations;
        this.eligibility = eligibility;
        this.tokenHasher = tokenHasher;

        this.processor = new CustomerAccountLinkProcessor(
                authorizations,
                links,
                audit,
                eligibility,
                security,
                clock
        );
    }

    @Override
    @Transactional
    public CustomerAccountLink link(
            UUID userId,
            String rawAuthorizationToken
    ) {

        if (userId == null) {
            throw invalid();
        }

        String tokenHash =
                tokenHasher.hash(rawAuthorizationToken);

        if (!eligibility.lockActiveAccount(userId)) {
            throw invalid();
        }

        var authorization = authorizations.findForUpdate(
                userId,
                tokenHash
        ).orElseThrow(this::invalid);

        return processor.process(
                userId,
                authorization
        );
    }

    private InvalidCustomerLinkAuthorizationException invalid() {

        return new InvalidCustomerLinkAuthorizationException();
    }
}
