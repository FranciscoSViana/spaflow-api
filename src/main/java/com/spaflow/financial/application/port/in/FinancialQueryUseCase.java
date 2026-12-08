package com.spaflow.financial.application.port.in;

import com.spaflow.financial.application.model.FinancialPage;
import com.spaflow.financial.domain.model.*;

import java.util.UUID;

public interface FinancialQueryUseCase {

    FinancialPage<FinancialReceivable> findReceivables(
            UUID tenantId,
            UUID appointmentId,
            ReceivableStatus status,
            int page,
            int size
    );

    FinancialPage<FinancialPayment> findPayments(
            UUID tenantId,
            UUID receivableId,
            int page,
            int size
    );

    FinancialPage<FinancialRefund> findRefunds(
            UUID tenantId,
            UUID receivableId,
            int page,
            int size
    );

    FinancialPage<FinancialDiscountAudit> findDiscounts(
            UUID tenantId,
            UUID receivableId,
            int page,
            int size
    );
}
