package com.spaflow.financial.application.port.out;

import com.spaflow.financial.domain.model.FinancialReceivable;

import java.util.Optional;
import java.util.UUID;

public interface FinancialReceivableRepositoryPort {

    void insert(FinancialReceivable receivable);

    Optional<FinancialReceivable> findById(
            UUID tenantId,
            UUID receivableId
    );

    Optional<FinancialReceivable> findByAppointmentId(
            UUID tenantId,
            UUID appointmentId
    );

    Optional<FinancialReceivable> findByIdForUpdate(
            UUID tenantId,
            UUID receivableId
    );

    boolean update(
            FinancialReceivable receivable,
            long expectedVersion
    );
}
