package com.spaflow.dashboard.domain.model;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RevenueMetricsTest {

    @Test
    void shouldCreateEmptyMetrics() {

        var metrics = RevenueMetrics.empty();

        assertThat(metrics.grossReceipts())
                .isEqualByComparingTo("0.00");

        assertThat(metrics.refunds())
                .isEqualByComparingTo("0.00");

        assertThat(metrics.netReceipts())
                .isEqualByComparingTo("0.00");

        assertThat(metrics.averageReceivedTicket())
                .isNull();
    }

    @Test
    void shouldCalculateNetReceipts() {

        var metrics = metrics(
                "150.00",
                "25.00",
                2,
                1,
                1
        );

        assertThat(metrics.netReceipts())
                .isEqualByComparingTo("125.00");
    }

    @Test
    void shouldAllowNegativeNetReceipts() {

        var metrics = metrics(
                "0.00",
                "50.00",
                0,
                1,
                0
        );

        assertThat(metrics.netReceipts())
                .isEqualByComparingTo("-50.00");

        assertThat(metrics.averageReceivedTicket())
                .isNull();
    }

    @Test
    void shouldCalculateTicketUsingDistinctAppointments() {

        var metrics = metrics(
                "300.00",
                "0.00",
                4,
                0,
                2
        );

        assertThat(metrics.averageReceivedTicket())
                .isEqualByComparingTo("150.00");
    }

    @Test
    void shouldRoundTicketToTwoDecimalPlaces() {

        var metrics = metrics(
                "100.00",
                "0.00",
                3,
                0,
                3
        );

        assertThat(metrics.averageReceivedTicket())
                .isEqualByComparingTo("33.33");
    }

    @Test
    void shouldNotDeductRefundsFromGrossReceivedTicket() {

        var metrics = metrics(
                "150.00",
                "50.00",
                1,
                1,
                1
        );

        assertThat(metrics.averageReceivedTicket())
                .isEqualByComparingTo("150.00");

        assertThat(metrics.netReceipts())
                .isEqualByComparingTo("100.00");
    }

    @Test
    void shouldAggregateMetricsUsingWeightedTicket() {

        var first = metrics(
                "100.00",
                "10.00",
                1,
                1,
                1
        );

        var second = metrics(
                "600.00",
                "20.00",
                3,
                1,
                3
        );

        var total = first.plus(second);

        assertThat(total.grossReceipts())
                .isEqualByComparingTo("700.00");

        assertThat(total.refunds())
                .isEqualByComparingTo("30.00");

        assertThat(total.netReceipts())
                .isEqualByComparingTo("670.00");

        assertThat(total.paidAppointments())
                .isEqualTo(4);

        assertThat(total.averageReceivedTicket())
                .isEqualByComparingTo("175.00");
    }

    @Test
    void shouldRejectNegativeGrossReceipts() {

        assertThatThrownBy(
                () -> metrics(
                        "-1.00",
                        "0.00",
                        1,
                        0,
                        1
                )
        ).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldRejectNegativeRefunds() {

        assertThatThrownBy(
                () -> metrics(
                        "100.00",
                        "-1.00",
                        1,
                        1,
                        1
                )
        ).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldRejectNegativeCounters() {

        assertThatThrownBy(
                () -> metrics(
                        "0.00",
                        "0.00",
                        -1,
                        0,
                        0
                )
        ).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldRejectMoreAppointmentsThanPayments() {

        assertThatThrownBy(
                () -> metrics(
                        "100.00",
                        "0.00",
                        1,
                        0,
                        2
                )
        ).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldRejectReceiptsWithoutPayments() {

        assertThatThrownBy(
                () -> metrics(
                        "100.00",
                        "0.00",
                        0,
                        0,
                        0
                )
        ).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldRejectRefundsWithoutRefundMovements() {

        assertThatThrownBy(
                () -> metrics(
                        "0.00",
                        "25.00",
                        0,
                        0,
                        0
                )
        ).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldRejectPaymentsWithoutAppointments() {

        assertThatThrownBy(
                () -> metrics(
                        "100.00",
                        "0.00",
                        1,
                        0,
                        0
                )
        ).isInstanceOf(IllegalArgumentException.class);
    }

    private RevenueMetrics metrics(

            String grossReceipts,

            String refunds,

            long paymentCount,

            long refundCount,

            long paidAppointments

    ) {

        return new RevenueMetrics(

                new BigDecimal(grossReceipts),

                new BigDecimal(refunds),

                paymentCount,

                refundCount,

                paidAppointments
        );
    }
}
