package com.spaflow.dashboard.domain.model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

public record RevenueMetrics(

        BigDecimal grossReceipts,

        BigDecimal refunds,

        long paymentCount,

        long refundCount,

        long paidAppointments

) {

    public RevenueMetrics {

        grossReceipts = normalize(grossReceipts);

        refunds = normalize(refunds);

        if (paymentCount < 0
                || refundCount < 0
                || paidAppointments < 0) {

            throw new IllegalArgumentException(
                    "Contadores financeiros inválidos."
            );
        }

        if (paidAppointments > paymentCount) {

            throw new IllegalArgumentException(
                    "Quantidade de atendimentos incompatível."
            );
        }

        if ((paymentCount == 0)
                != (grossReceipts.signum() == 0)) {

            throw new IllegalArgumentException(
                    "Recebimentos incompatíveis com pagamentos."
            );
        }

        if ((refundCount == 0)
                != (refunds.signum() == 0)) {

            throw new IllegalArgumentException(
                    "Estornos incompatíveis com movimentações."
            );
        }

        if ((paymentCount == 0)
                != (paidAppointments == 0)) {

            throw new IllegalArgumentException(
                    "Quantidade de atendimentos inválida."
            );
        }
    }

    public static RevenueMetrics empty() {

        return new RevenueMetrics(
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                0,
                0,
                0
        );
    }

    public BigDecimal netReceipts() {

        return grossReceipts.subtract(refunds);
    }

    public BigDecimal averageReceivedTicket() {

        if (paidAppointments == 0) {

            return null;
        }

        return grossReceipts.divide(
                BigDecimal.valueOf(paidAppointments),
                2,
                RoundingMode.HALF_UP
        );
    }

    public RevenueMetrics plus(RevenueMetrics other) {

        Objects.requireNonNull(other);

        return new RevenueMetrics(

                grossReceipts.add(other.grossReceipts()),

                refunds.add(other.refunds()),

                Math.addExact(
                        paymentCount,
                        other.paymentCount()
                ),

                Math.addExact(
                        refundCount,
                        other.refundCount()
                ),

                Math.addExact(
                        paidAppointments,
                        other.paidAppointments()
                )
        );
    }

    private static BigDecimal normalize(BigDecimal amount) {

        Objects.requireNonNull(amount);

        if (amount.signum() < 0) {

            throw new IllegalArgumentException(
                    "Valor financeiro negativo."
            );
        }

        return amount.setScale(
                2,
                RoundingMode.UNNECESSARY
        );
    }
}
