package com.spaflow.dashboard.domain.model;

import com.spaflow.financial.domain.model.PaymentMethod;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

public record PaymentMethodsDashboard(

        DashboardPeriod period,

        ZoneId timezone,

        Instant generatedAt,

        List<Item> methods

) {

    public PaymentMethodsDashboard {

        Objects.requireNonNull(period);
        Objects.requireNonNull(timezone);
        Objects.requireNonNull(generatedAt);

        methods = List.copyOf(methods);

        Set<PaymentMethod> seen = new HashSet<>();

        for (Item item : methods) {

            if (!seen.add(item.method())) {

                throw new IllegalArgumentException(
                        "Duplicate payment method"
                );
            }
        }
    }

    public BigDecimal grossReceipts() {

        return methods.stream()

                .map(Item::grossReceipts)

                .reduce(
                        BigDecimal.ZERO,
                        BigDecimal::add
                );
    }

    public BigDecimal refunds() {

        return methods.stream()

                .map(Item::refunds)

                .reduce(
                        BigDecimal.ZERO,
                        BigDecimal::add
                );
    }

    public BigDecimal netReceipts() {

        return grossReceipts().subtract(refunds());
    }

    public BigDecimal share(Item item) {

        BigDecimal total = grossReceipts();

        if (total.signum() == 0) {

            return BigDecimal.ZERO.setScale(2);
        }

        return item.grossReceipts()

                .multiply(BigDecimal.valueOf(100))

                .divide(
                        total,
                        2,
                        RoundingMode.HALF_UP
                );
    }

    public record Item(

            PaymentMethod method,

            long paymentCount,

            long refundCount,

            BigDecimal grossReceipts,

            BigDecimal refunds

    ) {

        public Item {

            Objects.requireNonNull(method);
            Objects.requireNonNull(grossReceipts);
            Objects.requireNonNull(refunds);

            if (paymentCount < 0
                    || refundCount < 0
                    || grossReceipts.signum() < 0
                    || refunds.signum() < 0) {

                throw new IllegalArgumentException(
                        "Invalid payment method totals"
                );
            }
        }

        public BigDecimal netReceipts() {

            return grossReceipts.subtract(refunds);
        }

        public BigDecimal averagePaymentAmount() {

            if (paymentCount == 0) {

                return null;
            }

            return grossReceipts.divide(

                    BigDecimal.valueOf(paymentCount),

                    2,

                    RoundingMode.HALF_UP
            );
        }
    }
}
