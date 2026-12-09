package com.spaflow.dashboard.domain.model;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PerformanceItemTest {

    private final UUID id = UUID.randomUUID();

    @Test
    void shouldCalculateTotalBookings() {

        var item = createItem();

        assertThat(item.totalBookings())
                .isEqualTo(10);
    }

    @Test
    void shouldCalculateCompletionRate() {

        assertThat(createItem().completionRate())

                .isEqualByComparingTo("60.00");
    }

    @Test
    void shouldCalculateCancellationRate() {

        assertThat(createItem().cancellationRate())

                .isEqualByComparingTo("10.00");
    }

    @Test
    void shouldCalculateNoShowRate() {

        assertThat(createItem().noShowRate())

                .isEqualByComparingTo("10.00");
    }

    @Test
    void shouldPreserveCompletedMinutes() {

        assertThat(createItem().completedMinutes())

                .isEqualTo(360);
    }

    @Test
    void shouldRejectNegativeMinutes() {

        assertThatThrownBy(() ->
                new PerformanceItem(

                        id,

                        "Massagem",

                        BookingStatusSummary.empty(),

                        -1
                )
        ).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldRejectMinutesWithoutCompletedBookings() {

        assertThatThrownBy(() ->
                new PerformanceItem(

                        id,

                        "Massagem",

                        BookingStatusSummary.empty(),

                        60
                )
        ).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldRejectBlankName() {

        assertThatThrownBy(() ->
                new PerformanceItem(

                        id,

                        " ",

                        BookingStatusSummary.empty(),

                        0
                )
        ).isInstanceOf(IllegalArgumentException.class);
    }

    private PerformanceItem createItem() {

        return new PerformanceItem(

                id,

                "Massagem Relaxante",

                new BookingStatusSummary(

                        1,

                        1,

                        6,

                        1,

                        1,

                        0
                ),

                360
        );
    }
}
