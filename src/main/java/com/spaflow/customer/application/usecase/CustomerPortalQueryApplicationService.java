package com.spaflow.customer.application.usecase;

import com.spaflow.customer.application.dto.CustomerPortalView;
import com.spaflow.customer.application.port.in.CustomerPortalQueryUseCase;
import com.spaflow.customer.application.port.out.CustomerPortalQueryPort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Service
@Transactional(readOnly = true)
public class CustomerPortalQueryApplicationService
        implements CustomerPortalQueryUseCase {

    private static final int MAX_PAGE_SIZE = 100;
    private static final int MAX_PAGE = 10_000;

    private final CustomerPortalQueryPort queries;

    public CustomerPortalQueryApplicationService(
            CustomerPortalQueryPort queries
    ) {
        this.queries = queries;
    }

    @Override
    public Optional<CustomerPortalView.Profile> profile(
            UUID userId
    ) {
        return queries.findProfile(
                Objects.requireNonNull(userId)
        );
    }

    @Override
    public CustomerPortalView.Page<CustomerPortalView.Spa> spas(
            UUID userId,
            int page,
            int size
    ) {
        Objects.requireNonNull(userId);

        long offset = validatePagination(page, size);

        return CustomerPortalView.Page.from(
                queries.findSpas(
                        userId,
                        size + 1,
                        offset
                ),
                page,
                size
        );
    }

    @Override
    public CustomerPortalView.Page<CustomerPortalView.Booking> bookings(
            UUID userId,
            UUID tenantId,
            int page,
            int size
    ) {
        Objects.requireNonNull(userId);

        long offset = validatePagination(page, size);

        return CustomerPortalView.Page.from(
                queries.findBookings(
                        userId,
                        tenantId,
                        size + 1,
                        offset
                ),
                page,
                size
        );
    }

    @Override
    public Optional<CustomerPortalView.Booking> booking(
            UUID userId,
            UUID bookingId
    ) {
        return queries.findBooking(
                Objects.requireNonNull(userId),
                Objects.requireNonNull(bookingId)
        );
    }

    @Override
    public CustomerPortalView.Page<CustomerPortalView.Payment> payments(
            UUID userId,
            UUID tenantId,
            int page,
            int size
    ) {
        Objects.requireNonNull(userId);

        long offset = validatePagination(page, size);

        return CustomerPortalView.Page.from(
                queries.findPayments(
                        userId,
                        tenantId,
                        size + 1,
                        offset
                ),
                page,
                size
        );
    }

    @Override
    public Optional<CustomerPortalView.Payment> payment(
            UUID userId,
            UUID paymentId
    ) {
        return queries.findPayment(
                Objects.requireNonNull(userId),
                Objects.requireNonNull(paymentId)
        );
    }

    private long validatePagination(
            int page,
            int size
    ) {
        if (page < 0
                || page > MAX_PAGE
                || size < 1
                || size > MAX_PAGE_SIZE) {

            throw new IllegalArgumentException(
                    "Parâmetros de paginação inválidos."
            );
        }

        return (long) page * size;
    }
}
