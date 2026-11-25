package com.spaflow.booking.application.usecase;

import com.spaflow.booking.application.model.BookingPolicyOverride;
import com.spaflow.booking.application.port.out.BookingPolicyOverrideAuditPort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@Service
public class RecordBookingPolicyOverrideAuditUseCase {

    private static final Set<String> OPERATIONS =
            Set.of("CREATE", "CANCEL", "RESCHEDULE");

    private final BookingPolicyOverrideAuditPort repository;

    public RecordBookingPolicyOverrideAuditUseCase(
            BookingPolicyOverrideAuditPort repository
    ) {
        this.repository = repository;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void execute(
            UUID tenantId,
            UUID bookingId,
            UUID actorUserId,
            String operation,
            BookingPolicyOverride override
    ) {
        Objects.requireNonNull(override);

        if (!override.authorized()) {
            return;
        }

        if (!OPERATIONS.contains(operation)) {
            throw new IllegalArgumentException(
                    "Operação de exceção administrativa inválida."
            );
        }

        repository.record(
                tenantId,
                bookingId,
                actorUserId,
                operation,
                override.reason()
        );
    }
}
