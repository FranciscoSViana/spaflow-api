package com.spaflow.financial.application.usecase;

import com.spaflow.financial.application.port.out.FinancialExpensePaymentRepositoryPort;
import com.spaflow.financial.application.port.out.FinancialExpenseReversalRepositoryPort;
import com.spaflow.financial.domain.model.ExpenseBalance;
import com.spaflow.financial.domain.model.FinancialExpense;
import com.spaflow.financial.domain.model.FinancialTotal;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;
import java.util.UUID;

@Service
@Transactional(propagation = Propagation.MANDATORY)
public class FinancialExpenseBalanceService {

    private final FinancialExpensePaymentRepositoryPort payments;
    private final FinancialExpenseReversalRepositoryPort reversals;

    public FinancialExpenseBalanceService(
            FinancialExpensePaymentRepositoryPort payments,
            FinancialExpenseReversalRepositoryPort reversals
    ) {
        this.payments = payments;
        this.reversals = reversals;
    }

    public Totals loadTotals(
            UUID tenantId,
            UUID expenseId
    ) {

        Objects.requireNonNull(tenantId, "tenantId");
        Objects.requireNonNull(expenseId, "expenseId");

        FinancialTotal totalPaid = FinancialTotal.of(
                payments.sumByExpenseId(
                        tenantId,
                        expenseId
                )
        );

        FinancialTotal totalReversed = FinancialTotal.of(
                reversals.sumByExpenseId(
                        tenantId,
                        expenseId
                )
        );

        return new Totals(
                totalPaid,
                totalReversed
        );
    }

    public ExpenseBalance calculate(
            FinancialExpense expense
    ) {

        Objects.requireNonNull(expense, "expense");

        Totals totals = loadTotals(
                expense.tenantId(),
                expense.id()
        );

        return expense.calculateBalance(
                totals.totalPaid(),
                totals.totalReversed()
        );
    }

    public FinancialTotal loadPaymentReversals(
            UUID tenantId,
            UUID paymentId
    ) {

        Objects.requireNonNull(tenantId, "tenantId");
        Objects.requireNonNull(paymentId, "paymentId");

        return FinancialTotal.of(
                reversals.sumByPaymentId(
                        tenantId,
                        paymentId
                )
        );
    }

    public record Totals(
            FinancialTotal totalPaid,
            FinancialTotal totalReversed
    ) {

        public Totals {
            Objects.requireNonNull(totalPaid);
            Objects.requireNonNull(totalReversed);
        }
    }
}
