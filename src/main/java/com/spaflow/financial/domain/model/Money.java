package com.spaflow.financial.domain.model;

import com.spaflow.financial.domain.exception.FinancialDomainException;

import java.math.BigDecimal;
import java.math.RoundingMode;

public record Money(BigDecimal amount) {

    public static final String CURRENCY = "BRL";

    private static final BigDecimal MAX_AMOUNT =
            new BigDecimal("9999999999.99");

    public static final Money ZERO =
            new Money(BigDecimal.ZERO);

    public Money {

        if (amount == null) {

            throw new FinancialDomainException(
                    "Valor monetário obrigatório."
            );
        }

        try {

            amount = amount.setScale(
                    2,
                    RoundingMode.UNNECESSARY
            );

        } catch (ArithmeticException exception) {

            throw new FinancialDomainException(
                    "Valor monetário deve possuir no máximo duas casas decimais."
            );
        }

        if (amount.signum() < 0) {

            throw new FinancialDomainException(
                    "Valor monetário não pode ser negativo."
            );
        }

        if (amount.compareTo(MAX_AMOUNT) > 0) {

            throw new FinancialDomainException(
                    "Valor monetário excede o limite permitido."
            );
        }
    }

    public static Money of(BigDecimal amount) {

        return new Money(amount);
    }

    public Money add(Money other) {

        requireMoney(other);

        return new Money(
                amount.add(other.amount())
        );
    }

    public Money subtract(Money other) {

        requireMoney(other);

        return new Money(
                amount.subtract(other.amount())
        );
    }

    public boolean isZero() {

        return amount.signum() == 0;
    }

    public boolean isPositive() {

        return amount.signum() > 0;
    }

    public boolean isGreaterThan(Money other) {

        requireMoney(other);

        return amount.compareTo(other.amount()) > 0;
    }

    public boolean isLessThan(Money other) {

        requireMoney(other);

        return amount.compareTo(other.amount()) < 0;
    }

    public boolean isEqualTo(Money other) {

        requireMoney(other);

        return amount.compareTo(other.amount()) == 0;
    }

    private static void requireMoney(Money money) {

        if (money == null) {

            throw new FinancialDomainException(
                    "Valor monetário obrigatório."
            );
        }
    }
}
