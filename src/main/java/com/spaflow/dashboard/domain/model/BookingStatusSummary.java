package com.spaflow.dashboard.domain.model;

import java.math.BigDecimal;
import java.math.RoundingMode;

public record BookingStatusSummary(

        long pendingConfirmation,

        long confirmed,

        long completed,

        long cancelled,

        long noShow,

        long expired

) {

    public BookingStatusSummary {

        if (pendingConfirmation < 0
                || confirmed < 0
                || completed < 0
                || cancelled < 0
                || noShow < 0
                || expired < 0) {

            throw new IllegalArgumentException(
                    "Os indicadores não podem ser negativos."
            );
        }
    }

    public static BookingStatusSummary empty() {

        return new BookingStatusSummary(
                0,
                0,
                0,
                0,
                0,
                0
        );
    }

    public long total() {

        return pendingConfirmation
                + confirmed
                + completed
                + cancelled
                + noShow
                + expired;
    }

    public BigDecimal completionRate() {

        return percentage(completed, total());
    }

    public BigDecimal cancellationRate() {

        return percentage(cancelled, total());
    }

    public BigDecimal noShowRate() {

        return percentage(noShow, total());
    }

    public BigDecimal expirationRate() {

        return percentage(expired, total());
    }

    private static BigDecimal percentage(
            long numerator,
            long denominator
    ) {

        if (denominator == 0) {

            return BigDecimal.ZERO.setScale(2);
        }

        return BigDecimal.valueOf(numerator)
                .multiply(BigDecimal.valueOf(100))
                .divide(
                        BigDecimal.valueOf(denominator),
                        2,
                        RoundingMode.HALF_UP
                );
    }
}
