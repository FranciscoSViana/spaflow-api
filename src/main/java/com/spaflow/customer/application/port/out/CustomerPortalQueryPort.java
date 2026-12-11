package com.spaflow.customer.application.port.out;

import com.spaflow.customer.application.dto.CustomerPortalView;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CustomerPortalQueryPort {

    Optional<CustomerPortalView.Profile> findProfile(
            UUID userId
    );

    List<CustomerPortalView.Spa> findSpas(
            UUID userId,
            int limit,
            long offset
    );

    List<CustomerPortalView.Booking> findBookings(
            UUID userId,
            UUID tenantId,
            int limit,
            long offset
    );

    Optional<CustomerPortalView.Booking> findBooking(
            UUID userId,
            UUID bookingId
    );

    List<CustomerPortalView.Payment> findPayments(
            UUID userId,
            UUID tenantId,
            int limit,
            long offset
    );

    Optional<CustomerPortalView.Payment> findPayment(
            UUID userId,
            UUID paymentId
    );
}
