package com.spaflow.customer.application.usecase;

import com.spaflow.customer.application.dto.CustomerLinkRequestDetailsView;
import com.spaflow.customer.application.exception.InvalidCustomerLinkAuthorizationException;
import com.spaflow.customer.application.port.in.FindCustomerLinkRequestDetailsUseCase;
import com.spaflow.customer.application.port.out.CustomerLinkRequestDetailsPort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.UUID;

@Service
@Transactional(readOnly = true)
public class FindCustomerLinkRequestDetailsApplicationService
        implements FindCustomerLinkRequestDetailsUseCase {

    private final CustomerLinkRequestDetailsPort details;

    private final Clock clock;

    public FindCustomerLinkRequestDetailsApplicationService(
            CustomerLinkRequestDetailsPort details,
            Clock clock
    ) {

        this.details = details;
        this.clock = clock;
    }

    @Override
    public CustomerLinkRequestDetailsView find(
            UUID userId,
            UUID requestId
    ) {

        if (userId == null || requestId == null) {

            throw new InvalidCustomerLinkAuthorizationException();
        }

        return details.findOwned(
                userId,
                requestId
        ).map(result ->
                CustomerLinkRequestDetailsView.from(
                        result,
                        clock.instant()
                )
        ).orElseThrow(
                InvalidCustomerLinkAuthorizationException::new
        );
    }
}
