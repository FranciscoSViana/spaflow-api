package com.spaflow.financial.domain.model;

import com.spaflow.financial.domain.exception.FinancialDomainException;

import java.math.BigDecimal;
import java.math.RoundingMode;

public record FinancialTotal(BigDecimal amount) {

    public static final FinancialTotal ZERO =
            new FinancialTotal(BigDecimal.ZERO);

    public FinancialTotal {

        if (amount == null) {
            throw new FinancialDomainException(
                    "Total financeiro obrigatório."
            );
        }

        try {
            amount = amount.setScale(
                    2,
                    RoundingMode.UNNECESSARY
            );
        } catch (ArithmeticException exception) {
            throw new FinancialDomainException(
                    "Total financeiro deve possuir no máximo duas casas decimais."
            );
        }

        if (amount.signum() < 0) {
            throw new FinancialDomainException(
                    "Total financeiro não pode ser negativo."
            );
        }
    }

    public static FinancialTotal of(BigDecimal amount) {
        return new FinancialTotal(amount);
    }

    public static FinancialTotal of(Money money) {

        if (money == null) {
            throw new FinancialDomainException(
                    "Valor monetário obrigatório."
            );
        }

        return new FinancialTotal(money.amount());
    }

    public FinancialTotal add(Money money) {

        if (money == null) {
            throw new FinancialDomainException(
                    "Valor monetário obrigatório."
            );
        }

        return new FinancialTotal(
                amount.add(money.amount())
        );
    }

    public FinancialTotal subtract(FinancialTotal other) {

        requireTotal(other);

        return new FinancialTotal(
                amount.subtract(other.amount())
        );
    }

    public boolean isGreaterThan(FinancialTotal other) {

        requireTotal(other);

        return amount.compareTo(other.amount()) > 0;
    }

    public boolean isZero() {
        return amount.signum() == 0;
    }

    public Money toMoney() {
        return Money.of(amount);
    }

    private static void requireTotal(FinancialTotal other) {

        if (other == null) {
            throw new FinancialDomainException(
                    "Total financeiro obrigatório."
            );
        }
    }
}
