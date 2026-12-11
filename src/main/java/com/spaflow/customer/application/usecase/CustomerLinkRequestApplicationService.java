package com.spaflow.customer.application.usecase;

import com.spaflow.customer.application.dto.CustomerLinkRequestView;
import com.spaflow.customer.application.dto.IssuedCustomerLinkAuthorization;
import com.spaflow.customer.application.exception.InvalidCustomerLinkAuthorizationException;
import com.spaflow.customer.application.port.in.CustomerLinkRequestUseCase;
import com.spaflow.customer.application.port.in.IssueCustomerLinkAuthorizationUseCase;
import com.spaflow.customer.application.port.out.*;
import com.spaflow.customer.domain.model.CustomerLinkRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

@Service
public class CustomerLinkRequestApplicationService
        implements CustomerLinkRequestUseCase {

    private static final Duration REQUEST_TTL =
            Duration.ofHours(24);

    private final CustomerLinkRequestRepositoryPort requests;
    private final CustomerLinkTenantPort tenants;
    private final CustomerLinkEligibilityPort eligibility;
    private final CustomerLinkAdministratorPort administrators;
    private final CustomerAccountLinkRepositoryPort links;
    private final IssueCustomerLinkAuthorizationUseCase issuer;
    private final Clock clock;

    public CustomerLinkRequestApplicationService(
            CustomerLinkRequestRepositoryPort requests,
            CustomerLinkTenantPort tenants,
            CustomerLinkEligibilityPort eligibility,
            CustomerLinkAdministratorPort administrators,
            CustomerAccountLinkRepositoryPort links,
            IssueCustomerLinkAuthorizationUseCase issuer,
            Clock clock
    ) {

        this.requests = requests;
        this.tenants = tenants;
        this.eligibility = eligibility;
        this.administrators = administrators;
        this.links = links;
        this.issuer = issuer;
        this.clock = clock;
    }

    @Override
    @Transactional
    public CustomerLinkRequestView request(
            UUID userId,
            String spaSlug
    ) {

        if (userId == null
                || spaSlug == null
                || spaSlug.isBlank()
                || spaSlug.length() > 150) {

            throw invalid();
        }

        String slug = spaSlug.trim()
                .toLowerCase(Locale.ROOT);

        if (!slug.matches("[a-z0-9]+(?:-[a-z0-9]+)*")) {
            throw invalid();
        }

        if (!eligibility.lockActiveAccount(userId)) {
            throw invalid();
        }

        UUID tenantId = tenants.findEligibleTenantBySlug(slug)
                .orElseThrow(this::invalid);

        if (links.findByUserIdAndTenantId(
                userId,
                tenantId
        ).isPresent()) {

            throw invalid();
        }

        Instant now = clock.instant();

        requests.expirePending(
                userId,
                tenantId,
                now
        );

        var existing = requests.findPending(
                userId,
                tenantId,
                now
        );

        if (existing.isPresent()) {

            return CustomerLinkRequestView.from(
                    existing.get(),
                    now
            );
        }

        var request = CustomerLinkRequest.create(
                userId,
                tenantId,
                now,
                now.plus(REQUEST_TTL)
        );

        requests.insert(request);

        return CustomerLinkRequestView.from(
                request,
                now
        );
    }

    @Override
    @Transactional(readOnly = true)
    public CustomerLinkRequestView find(
            UUID userId,
            UUID requestId
    ) {

        if (userId == null || requestId == null) {
            throw invalid();
        }

        return requests.findOwned(
                userId,
                requestId
        ).map(request ->
                CustomerLinkRequestView.from(
                        request,
                        clock.instant()
                )
        ).orElseThrow(this::invalid);
    }

    @Override
    @Transactional
    public IssuedCustomerLinkAuthorization approve(
            UUID administratorId,
            UUID tenantId,
            UUID requestId,
            UUID customerId
    ) {

        requireAdministrator(
                administratorId,
                tenantId
        );

        if (requestId == null || customerId == null) {
            throw invalid();
        }

        var request = requests.findForUpdate(
                tenantId,
                requestId
        ).orElseThrow(this::invalid);

        if (!request.canReview(clock.instant())) {
            throw invalid();
        }

        var authorization = issuer.issue(
                administratorId,
                tenantId,
                customerId,
                request.userId()
        );

        if (!requests.approve(
                tenantId,
                requestId,
                administratorId,
                authorization.authorizationId(),
                clock.instant()
        )) {

            throw invalid();
        }

        return authorization;
    }

    @Override
    @Transactional
    public void reject(
            UUID administratorId,
            UUID tenantId,
            UUID requestId
    ) {

        requireAdministrator(
                administratorId,
                tenantId
        );

        if (requestId == null) {
            throw invalid();
        }

        if (!requests.reject(
                tenantId,
                requestId,
                administratorId,
                clock.instant()
        )) {

            throw invalid();
        }
    }

    @Override
    @Transactional
    public void cancel(
            UUID userId,
            UUID requestId
    ) {

        if (userId == null || requestId == null) {
            throw invalid();
        }

        if (!eligibility.lockActiveAccount(userId)) {
            throw invalid();
        }

        if (!requests.cancel(
                userId,
                requestId
        )) {

            throw invalid();
        }
    }

    private void requireAdministrator(
            UUID administratorId,
            UUID tenantId
    ) {

        if (administratorId == null
                || tenantId == null
                || !administrators.canAuthorize(
                administratorId,
                tenantId
        )) {

            throw invalid();
        }
    }

    private InvalidCustomerLinkAuthorizationException invalid() {

        return new InvalidCustomerLinkAuthorizationException();
    }
}
