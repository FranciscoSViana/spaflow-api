package com.spaflow.dashboard.domain.model;

import org.junit.jupiter.api.Test;

import java.time.DayOfWeek;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BookingDemandItemTest {

    @Test
    void shouldCreateEmptyDemandItem() {

        var item = BookingDemandItem.empty(

                DayOfWeek.MONDAY,

                9
        );

        assertThat(item.dayOfWeek())
                .isEqualTo(DayOfWeek.MONDAY);

        assertThat(item.hour())
                .isEqualTo(9);

        assertThat(item.bookings().total())
                .isZero();
    }

    @Test
    void shouldAcceptMidnight() {

        var item = BookingDemandItem.empty(

                DayOfWeek.SUNDAY,

                0
        );

        assertThat(item.hour())
                .isZero();
    }

    @Test
    void shouldAcceptLastHourOfDay() {

        var item = BookingDemandItem.empty(

                DayOfWeek.SUNDAY,

                23
        );

        assertThat(item.hour())
                .isEqualTo(23);
    }

    @Test
    void shouldRejectNegativeHour() {

        assertThatThrownBy(() ->
                BookingDemandItem.empty(

                        DayOfWeek.MONDAY,

                        -1
                )
        ).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldRejectHourAbove23() {

        assertThatThrownBy(() ->
                BookingDemandItem.empty(

                        DayOfWeek.MONDAY,

                        24
                )
        ).isInstanceOf(IllegalArgumentException.class);
    }
}
