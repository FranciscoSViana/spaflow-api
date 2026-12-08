package com.spaflow.financial.application.usecase;

import com.spaflow.financial.application.port.in.FinancialExpenseUseCase.*;

import java.util.Objects;

public final class FinancialExpenseRequestFingerprint {

    private FinancialExpenseRequestFingerprint() {
    }

    public static String createExpense(
            CreateExpenseCommand command
    ) {

        Objects.requireNonNull(command);

        return FinancialRequestFingerprint.calculate(
                "EXPENSE_CREATE",
                value(command.tenantId()),
                value(command.categoryId()),
                value(command.actorId()),
                normalize(command.description()),
                normalize(command.supplierName()),
                normalize(command.documentReference()),
                normalize(command.notes()),
                command.amount() == null
                        ? null
                        : command.amount().amount().toPlainString(),
                value(command.competenceDate()),
                value(command.dueDate())
        );
    }

    public static String approveExpense(
            ApproveExpenseCommand command
    ) {

        Objects.requireNonNull(command);

        return FinancialRequestFingerprint.calculate(
                "EXPENSE_APPROVE",
                value(command.tenantId()),
                value(command.expenseId()),
                value(command.actorId())
        );
    }

    public static String registerPayment(
            ExpensePaymentCommand command
    ) {

        Objects.requireNonNull(command);

        return FinancialRequestFingerprint.calculate(
                "EXPENSE_PAYMENT",
                value(command.tenantId()),
                value(command.expenseId()),
                value(command.actorId()),
                command.amount() == null
                        ? null
                        : command.amount().amount().toPlainString(),
                value(command.method()),
                normalize(command.notes()),
                value(command.paidAt())
        );
    }

    public static String registerReversal(
            ExpenseReversalCommand command
    ) {

        Objects.requireNonNull(command);

        return FinancialRequestFingerprint.calculate(
                "EXPENSE_REVERSAL",
                value(command.tenantId()),
                value(command.paymentId()),
                value(command.actorId()),
                command.amount() == null
                        ? null
                        : command.amount().amount().toPlainString(),
                normalize(command.reason()),
                value(command.reversedAt())
        );
    }

    public static String cancelExpense(
            CancelExpenseCommand command
    ) {

        Objects.requireNonNull(command);

        return FinancialRequestFingerprint.calculate(
                "EXPENSE_CANCEL",
                value(command.tenantId()),
                value(command.expenseId()),
                value(command.actorId()),
                normalize(command.reason())
        );
    }

    private static String normalize(String value) {

        if (value == null) {
            return null;
        }

        String normalized = value.trim();

        return normalized.isEmpty()
                ? null
                : normalized;
    }

    private static String value(Object value) {

        return value == null
                ? null
                : value.toString();
    }
}
