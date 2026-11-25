package com.spaflow.booking.application.usecase;

import com.spaflow.booking.application.port.out.BookingPolicyRepositoryPort;
import com.spaflow.booking.domain.model.BookingPolicy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

@Service
public class ManageBookingPolicyUseCase {

    private final BookingPolicyRepositoryPort repository;

    public ManageBookingPolicyUseCase(BookingPolicyRepositoryPort repository) {
        this.repository = repository;
    }

    @Transactional(readOnly = true)
    public Optional<BookingPolicy> get(UUID tenantId) {
        return repository.findByTenantId(tenantId);
    }

    @Transactional
    public boolean update(UUID tenantId, BookingPolicy policy) {
        return repository.update(tenantId, policy);
    }
}
