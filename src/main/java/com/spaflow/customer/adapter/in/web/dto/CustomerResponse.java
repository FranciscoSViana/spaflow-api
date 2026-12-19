package com.spaflow.customer.adapter.in.web.dto;

import com.spaflow.customer.domain.model.Customer;

import java.time.Instant;
import java.util.UUID;

public record CustomerResponse(
        UUID id,
        String recordNumber,
        String fullName,
        String phone,
        String email,
        String notes,
        Instant createdAt,
        Instant updatedAt
) {
    public static CustomerResponse from(Customer customer) {
        return new CustomerResponse(
                customer.getId(),
                customer.getRecordNumber() == null ? null : customer.getRecordNumber().toString(),
                customer.getFullName(),
                customer.getPhone(),
                customer.getEmail(),
                customer.getNotes(),
                customer.getCreatedAt(),
                customer.getUpdatedAt()
        );
    }
}
