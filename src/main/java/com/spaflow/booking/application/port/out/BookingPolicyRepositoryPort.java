package com.spaflow.booking.application.port.out;

import com.spaflow.booking.domain.model.BookingPolicy;

import java.util.Optional;
import java.util.UUID;

public interface BookingPolicyRepositoryPort {

    Optional<BookingPolicy> findByTenantId(UUID tenantId);

    boolean update(UUID tenantId, BookingPolicy policy);
}
