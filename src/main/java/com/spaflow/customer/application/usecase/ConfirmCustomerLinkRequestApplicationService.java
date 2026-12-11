package com.spaflow.customer.application.usecase;

import com.spaflow.customer.application.exception.InvalidCustomerLinkAuthorizationException;
import com.spaflow.customer.application.port.in.ConfirmCustomerLinkRequestUseCase;
import com.spaflow.customer.application.port.out.CustomerLinkConfirmationPort;
import com.spaflow.customer.application.port.out.CustomerLinkEligibilityPort;
import com.spaflow.customer.domain.model.CustomerAccountLink;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.UUID;

@Service
public class ConfirmCustomerLinkRequestApplicationService
        implements ConfirmCustomerLinkRequestUseCase {

    private final CustomerLinkEligibilityPort eligibility;
    private final CustomerLinkConfirmationPort confirmations;
    private final CustomerAccountLinkProcessor processor;
    private final Clock clock;

    public ConfirmCustomerLinkRequestApplicationService(
            CustomerLinkEligibilityPort eligibility,
            CustomerLinkConfirmationPort confirmations,
            CustomerAccountLinkProcessor processor,
            Clock clock
    ) {

        this.eligibility = eligibility;
        this.confirmations = confirmations;
        this.processor = processor;
        this.clock = clock;
    }

    @Override
    @Transactional
    public CustomerAccountLink confirm(
            UUID userId,
            UUID requestId
    ) {

        if (userId == null || requestId == null) {
            throw invalid();
        }

        if (!eligibility.lockActiveAccount(userId)) {
            throw invalid();
        }

        var authorization =
                confirmations.lockAuthorization(
                        userId,
                        requestId
                ).orElseThrow(this::invalid);

        var link = processor.process(
                userId,
                authorization
        );

        if (!confirmations.confirm(
                userId,
                requestId,
                authorization.id(),
                clock.instant()
        )) {
            throw invalid();
        }

        return link;
    }

    private InvalidCustomerLinkAuthorizationException invalid() {

        return new InvalidCustomerLinkAuthorizationException();
    }
}
