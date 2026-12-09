package com.spaflow.dashboard.domain.model;

import java.math.BigDecimal;
import java.math.RoundingMode;

public record CustomerPerformanceSummary(

        long registeredCustomers,

        long bookedCustomers,

        long attendedCustomers,

        long newCustomers,

        long returningCustomers,

        long completedAppointments

) {

    public CustomerPerformanceSummary {

        if (registeredCustomers < 0
                || bookedCustomers < 0
                || attendedCustomers < 0
                || newCustomers < 0
                || returningCustomers < 0
                || completedAppointments < 0) {

            throw new IllegalArgumentException(
                    "Customer indicators cannot be negative"
            );
        }

        if (attendedCustomers > bookedCustomers) {

            throw new IllegalArgumentException(
                    "Invalid attended customers"
            );
        }

        if (Math.addExact(
                newCustomers,
                returningCustomers
        ) != attendedCustomers) {

            throw new IllegalArgumentException(
                    "Invalid customer classification"
            );
        }

        if (completedAppointments < attendedCustomers) {

            throw new IllegalArgumentException(
                    "Invalid completed appointments"
            );
        }
    }

    public BigDecimal returningCustomerRate() {

        if (attendedCustomers == 0) {

            return BigDecimal.ZERO.setScale(2);
        }

        return BigDecimal.valueOf(returningCustomers)

                .multiply(BigDecimal.valueOf(100))

                .divide(
                        BigDecimal.valueOf(attendedCustomers),
                        2,
                        RoundingMode.HALF_UP
                );
    }

    public BigDecimal averageCompletedAppointments() {

        if (attendedCustomers == 0) {

            return BigDecimal.ZERO.setScale(2);
        }

        return BigDecimal.valueOf(completedAppointments)

                .divide(
                        BigDecimal.valueOf(attendedCustomers),
                        2,
                        RoundingMode.HALF_UP
                );
    }
}
