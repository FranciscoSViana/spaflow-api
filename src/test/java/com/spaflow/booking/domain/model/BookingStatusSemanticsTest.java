package com.spaflow.booking.domain.model;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class BookingStatusSemanticsTest {

    @ParameterizedTest(name = "{0}")
    @CsvSource({
            "PENDING_CONFIRMATION, true,  true,  true,  true,  false, false, true",
            "CONFIRMED,            true,  true,  false, true,  true,  true,  false",
            "COMPLETED,            false, true,  false, false, false, false, false",
            "CANCELLED,            false, false, false, false, false, false, false",
            "NO_SHOW,              false, false, false, false, false, false, false",
            "EXPIRED,              false, false, false, false, false, false, false"
    })
    void shouldPreserveStatusSemantics(
            BookingStatus status,
            boolean active,
            boolean protectedInterval,
            boolean canConfirm,
            boolean canCancel,
            boolean canComplete,
            boolean canMarkNoShow,
            boolean canExpire
    ) {

        assertThat(status.isActiveBooking())
                .isEqualTo(active);

        assertThat(status.hasProtectedOccupiedInterval())
                .isEqualTo(protectedInterval);

        assertThat(status.canConfirm())
                .isEqualTo(canConfirm);

        assertThat(status.canCancel())
                .isEqualTo(canCancel);

        assertThat(status.canComplete())
                .isEqualTo(canComplete);

        assertThat(status.canMarkNoShow())
                .isEqualTo(canMarkNoShow);

        assertThat(status.canExpire())
                .isEqualTo(canExpire);
    }
}
