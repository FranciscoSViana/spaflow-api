package com.spaflow.financial.application.port.out;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

public interface FinancialBookingQueryPort {

    Optional<Snapshot> findByIdForUpdate(
            UUID tenantId,
            UUID appointmentId
    );

    record Snapshot(
            UUID appointmentId,
            UUID tenantId,
            BigDecimal price,
            String status
    ) {
    }
}
