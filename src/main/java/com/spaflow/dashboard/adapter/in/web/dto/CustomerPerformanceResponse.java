package com.spaflow.dashboard.adapter.in.web.dto;

import com.spaflow.dashboard.domain.model.CustomerPerformanceSummary;
import com.spaflow.dashboard.domain.model.PerformanceDashboard;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

public record CustomerPerformanceResponse(

        LocalDate from,

        LocalDate to,

        String timezone,

        Instant generatedAt,

        long registeredCustomers,

        long bookedCustomers,

        long attendedCustomers,

        long newCustomers,

        long returningCustomers,

        long completedAppointments,

        BigDecimal returningCustomerRate,

        BigDecimal averageCompletedAppointments

) {

    public static CustomerPerformanceResponse from(
            PerformanceDashboard<CustomerPerformanceSummary> dashboard
    ) {

        var period = dashboard.filter().period();

        var summary = dashboard.data();

        return new CustomerPerformanceResponse(

                period.from(),

                period.to(),

                dashboard.timezone().getId(),

                dashboard.generatedAt(),

                summary.registeredCustomers(),

                summary.bookedCustomers(),

                summary.attendedCustomers(),

                summary.newCustomers(),

                summary.returningCustomers(),

                summary.completedAppointments(),

                summary.returningCustomerRate(),

                summary.averageCompletedAppointments()
        );
    }
}
