package com.spaflow.financial.application.usecase;

import com.spaflow.financial.application.port.out.FinancialPaymentRepositoryPort;
import com.spaflow.financial.application.port.out.FinancialRefundRepositoryPort;
import com.spaflow.financial.domain.model.FinancialReceivable;
import com.spaflow.financial.domain.model.FinancialTotal;
import com.spaflow.financial.domain.model.ReceivableBalance;
import org.springframework.stereotype.Service;

import java.util.Objects;
import java.util.UUID;

@Service
public class FinancialBalanceService {

    private final FinancialPaymentRepositoryPort payments;

    private final FinancialRefundRepositoryPort refunds;

    public FinancialBalanceService(
            FinancialPaymentRepositoryPort payments,
            FinancialRefundRepositoryPort refunds
    ) {

        this.payments = payments;
        this.refunds = refunds;
    }

    public Totals loadTotals(
            UUID tenantId,
            UUID receivableId
    ) {

        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(receivableId);

        FinancialTotal totalPaid =
                FinancialTotal.of(
                        payments.sumByReceivableId(
                                tenantId,
                                receivableId
                        )
                );

        FinancialTotal totalRefunded =
                FinancialTotal.of(
                        refunds.sumByReceivableId(
                                tenantId,
                                receivableId
                        )
                );

        return new Totals(
                totalPaid,
                totalRefunded
        );
    }

    public ReceivableBalance calculate(
            FinancialReceivable receivable
    ) {

        Objects.requireNonNull(receivable);

        Totals totals = loadTotals(
                receivable.tenantId(),
                receivable.id()
        );

        return receivable.calculateBalance(
                totals.totalPaid(),
                totals.totalRefunded()
        );
    }

    public record Totals(
            FinancialTotal totalPaid,
            FinancialTotal totalRefunded
    ) {

        public Totals {

            Objects.requireNonNull(totalPaid);
            Objects.requireNonNull(totalRefunded);
        }
    }
}
