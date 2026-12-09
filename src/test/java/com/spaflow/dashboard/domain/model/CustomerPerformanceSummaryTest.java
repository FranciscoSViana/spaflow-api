package com.spaflow.dashboard.domain.model;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CustomerPerformanceSummaryTest {

    @Test
    void shouldCalculateReturningCustomerRate() {

        var summary = new CustomerPerformanceSummary(

                8,

                12,

                10,

                4,

                6,

                15
        );

        assertThat(summary.returningCustomerRate())

                .isEqualByComparingTo("60.00");
    }

    @Test
    void shouldCalculateAverageCompletedAppointments() {

        var summary = new CustomerPerformanceSummary(

                8,

                12,

                10,

                4,

                6,

                15
        );

        assertThat(summary.averageCompletedAppointments())

                .isEqualByComparingTo("1.50");
    }

    @Test
    void shouldReturnZeroRateWithoutAttendedCustomers() {

        var summary = new CustomerPerformanceSummary(

                0, 0, 0, 0, 0, 0
        );

        assertThat(summary.returningCustomerRate())

                .isEqualByComparingTo("0.00");
    }

    @Test
    void shouldReturnZeroAverageWithoutAttendedCustomers() {

        var summary = new CustomerPerformanceSummary(

                0, 0, 0, 0, 0, 0
        );

        assertThat(summary.averageCompletedAppointments())

                .isEqualByComparingTo("0.00");
    }

    @Test
    void shouldRejectNegativeIndicators() {

        assertThatThrownBy(() ->
                new CustomerPerformanceSummary(

                        -1, 0, 0, 0, 0, 0
                )
        ).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldRejectAttendedCustomersAboveBookedCustomers() {

        assertThatThrownBy(() ->
                new CustomerPerformanceSummary(

                        0, 1, 2, 1, 1, 2
                )
        ).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldRejectInconsistentClassification() {

        assertThatThrownBy(() ->
                new CustomerPerformanceSummary(

                        0, 5, 5, 2, 2, 5
                )
        ).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldRejectInsufficientCompletedAppointments() {

        assertThatThrownBy(() ->
                new CustomerPerformanceSummary(

                        0, 5, 5, 2, 3, 4
                )
        ).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldRoundReturningRate() {

        var summary = new CustomerPerformanceSummary(

                0, 3, 3, 1, 2, 3
        );

        assertThat(summary.returningCustomerRate())

                .isEqualByComparingTo("66.67");
    }
}
