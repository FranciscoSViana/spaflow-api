package com.spaflow.customer.application.port.in;

import com.spaflow.customer.application.dto.CustomerPortalView;

import java.util.Optional;
import java.util.UUID;

public interface CustomerPortalQueryUseCase {

    Optional<CustomerPortalView.Profile> profile(
            UUID userId
    );

    CustomerPortalView.Page<CustomerPortalView.Spa> spas(
            UUID userId,
            int page,
            int size
    );

    CustomerPortalView.Page<CustomerPortalView.Booking> bookings(
            UUID userId,
            UUID tenantId,
            int page,
            int size
    );

    Optional<CustomerPortalView.Booking> booking(
            UUID userId,
            UUID bookingId
    );

    CustomerPortalView.Page<CustomerPortalView.Payment> payments(
            UUID userId,
            UUID tenantId,
            int page,
            int size
    );

    Optional<CustomerPortalView.Payment> payment(
            UUID userId,
            UUID paymentId
    );
}
