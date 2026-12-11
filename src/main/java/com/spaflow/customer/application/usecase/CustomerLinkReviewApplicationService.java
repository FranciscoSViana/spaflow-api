package com.spaflow.customer.application.usecase;

import com.spaflow.customer.application.dto.CustomerLinkRequestView;
import com.spaflow.customer.application.exception.InvalidCustomerLinkAuthorizationException;
import com.spaflow.customer.application.port.in.CustomerLinkRequestUseCase;
import com.spaflow.customer.application.port.out.CustomerLinkAdministratorPort;
import com.spaflow.customer.application.port.out.CustomerLinkEligibilityPort;
import com.spaflow.customer.application.port.out.CustomerLinkReviewQueryPort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
public class CustomerLinkReviewApplicationService {

    private final CustomerLinkAdministratorPort administrators;
    private final CustomerLinkReviewQueryPort queries;
    private final CustomerLinkEligibilityPort eligibility;
    private final CustomerLinkRequestUseCase requests;

    public CustomerLinkReviewApplicationService(
            CustomerLinkAdministratorPort administrators,
            CustomerLinkReviewQueryPort queries,
            CustomerLinkEligibilityPort eligibility,
            CustomerLinkRequestUseCase requests
    ) {

        this.administrators = administrators;
        this.queries = queries;
        this.eligibility = eligibility;
        this.requests = requests;
    }

    @Transactional
    public CustomerLinkRequestView find(
            UUID administratorId,
            UUID tenantId,
            UUID requestId
    ) {

        UUID ownerId = requireReviewContext(
                administratorId,
                tenantId,
                requestId
        );

        return requests.find(
                ownerId,
                requestId
        );
    }

    @Transactional
    public CustomerLinkRequestView approve(
            UUID administratorId,
            UUID tenantId,
            UUID requestId,
            UUID customerId
    ) {

        UUID ownerId = requireReviewContext(
                administratorId,
                tenantId,
                requestId
        );

        if (administratorId.equals(ownerId)
                || customerId == null) {
            throw invalid();
        }

        if (!eligibility.lockActiveAccount(ownerId)) {
            throw invalid();
        }

        requests.approve(
                administratorId,
                tenantId,
                requestId,
                customerId
        );

        return requests.find(
                ownerId,
                requestId
        );
    }

    @Transactional
    public void reject(
            UUID administratorId,
            UUID tenantId,
            UUID requestId
    ) {

        requireReviewContext(
                administratorId,
                tenantId,
                requestId
        );

        requests.reject(
                administratorId,
                tenantId,
                requestId
        );
    }

    private UUID requireReviewContext(
            UUID administratorId,
            UUID tenantId,
            UUID requestId
    ) {

        if (administratorId == null
                || tenantId == null
                || requestId == null
                || !administrators.canAuthorize(
                administratorId,
                tenantId
        )) {

            throw invalid();
        }

        return queries.findRequestOwner(
                tenantId,
                requestId
        ).orElseThrow(this::invalid);
    }

    private InvalidCustomerLinkAuthorizationException invalid() {

        return new InvalidCustomerLinkAuthorizationException();
    }
}
