package com.spaflow.financial.application.port.out;

import com.spaflow.financial.domain.model.*;

import java.util.List;
import java.util.UUID;

public interface FinancialReadPort {

    List<FinancialReceivable> findReceivables(
            UUID tenantId,
            UUID appointmentId,
            ReceivableStatus status,
            int limit,
            long offset
    );

    List<FinancialPayment> findPayments(
            UUID tenantId,
            UUID receivableId,
            int limit,
            long offset
    );

    List<FinancialRefund> findRefunds(
            UUID tenantId,
            UUID receivableId,
            int limit,
            long offset
    );

    List<FinancialDiscountAudit> findDiscounts(
            UUID tenantId,
            UUID receivableId,
            int limit,
            long offset
    );
}
