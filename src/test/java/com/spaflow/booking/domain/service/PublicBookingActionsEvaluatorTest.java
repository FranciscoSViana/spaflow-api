package com.spaflow.booking.domain.service;

import com.spaflow.booking.domain.model.Booking;
import com.spaflow.booking.domain.model.BookingPolicy;
import com.spaflow.booking.domain.model.BookingStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PublicBookingActionsEvaluatorTest {

    private static final Instant NOW = Instant.parse("2026-11-25T12:00:00Z");

    private final BookingPolicy policy = BookingPolicy.defaults();

    @Test
    void shouldAllowBothActionsWithSufficientNotice() {

        var result = PublicBookingActionsEvaluator.evaluate(
                booking(BookingStatus.CONFIRMED, 48),
                policy,
                NOW,
                0,
                true
        );

        assertThat(result.canCancel()).isTrue();

        assertThat(result.canReschedule()).isTrue();
    }

    @Test
    void shouldAllowCancellationButRejectReschedule() {

        var result = PublicBookingActionsEvaluator.evaluate(
                booking(BookingStatus.CONFIRMED, 18),
                policy,
                NOW,
                0,
                true
        );

        assertThat(result.canCancel()).isTrue();

        assertThat(result.canReschedule()).isFalse();
    }

    @Test
    void shouldRejectBothActionsWithoutMinimumNotice() {

        var result = PublicBookingActionsEvaluator.evaluate(
                booking(BookingStatus.CONFIRMED, 6),
                policy,
                NOW,
                0,
                true
        );

        assertThat(result.canCancel()).isFalse();

        assertThat(result.canReschedule()).isFalse();
    }

    @Test
    void shouldAllowCancellationAtExactDeadline() {

        var result = PublicBookingActionsEvaluator.evaluate(
                booking(
                        BookingStatus.CONFIRMED,
                        policy.minimumCancellationNoticeHours()
                ),
                policy,
                NOW,
                0,
                true
        );

        assertThat(result.canCancel()).isTrue();
    }

    @Test
    void shouldAllowRescheduleAtExactDeadline() {

        var result = PublicBookingActionsEvaluator.evaluate(
                booking(
                        BookingStatus.CONFIRMED,
                        policy.minimumRescheduleNoticeHours()
                ),
                policy,
                NOW,
                0,
                true
        );

        assertThat(result.canReschedule()).isTrue();
    }

    @Test
    void shouldRejectRescheduleWhenLimitIsReached() {

        var result = PublicBookingActionsEvaluator.evaluate(
                booking(BookingStatus.CONFIRMED, 48),
                policy,
                NOW,
                policy.maximumReschedulesPerBooking(),
                true
        );

        assertThat(result.canCancel()).isTrue();

        assertThat(result.canReschedule()).isFalse();
    }

    @Test
    void shouldRejectActionsAfterAppointmentStarts() {

        var result = PublicBookingActionsEvaluator.evaluate(
                booking(BookingStatus.CONFIRMED, -1),
                policy,
                NOW,
                0,
                true
        );

        assertThat(result.canCancel()).isFalse();

        assertThat(result.canReschedule()).isFalse();
    }

    @Test
    void shouldRejectActionsForExpiredPendingBooking() {

        Booking booking = booking(
                BookingStatus.PENDING_CONFIRMATION,
                48
        );

        when(booking.expiresAt())
                .thenReturn(NOW.minusSeconds(1));

        var result = PublicBookingActionsEvaluator.evaluate(
                booking,
                policy,
                NOW,
                0,
                true
        );

        assertThat(result.canCancel()).isFalse();

        assertThat(result.canReschedule()).isFalse();
    }

    @Test
    void shouldAllowActionsForActivePendingBooking() {

        Booking booking = booking(
                BookingStatus.PENDING_CONFIRMATION,
                48
        );

        when(booking.expiresAt())
                .thenReturn(NOW.plusSeconds(300));

        var result = PublicBookingActionsEvaluator.evaluate(
                booking,
                policy,
                NOW,
                0,
                true
        );

        assertThat(result.canCancel()).isTrue();

        assertThat(result.canReschedule()).isTrue();
    }

    @ParameterizedTest
    @EnumSource(
            value = BookingStatus.class,
            names = {
                    "CANCELLED",
                    "COMPLETED",
                    "NO_SHOW",
                    "EXPIRED"
            }
    )
    void shouldRejectActionsForTerminalStatus(
            BookingStatus status
    ) {

        var result = PublicBookingActionsEvaluator.evaluate(
                booking(status, 48),
                policy,
                NOW,
                0,
                true
        );

        assertThat(result.canCancel()).isFalse();

        assertThat(result.canReschedule()).isFalse();
    }


    @Test
    void shouldAllowCancellationButRejectRescheduleWhenOperationallyIneligible() {

        var result = PublicBookingActionsEvaluator.evaluate(
                booking(BookingStatus.CONFIRMED, 48),
                policy,
                NOW,
                0,
                false
        );

        assertThat(result.canCancel()).isTrue();

        assertThat(result.canReschedule()).isFalse();
    }

    @Test
    void shouldRejectBothActionsWhenIneligibleAndWithoutMinimumNotice() {

        var result = PublicBookingActionsEvaluator.evaluate(
                booking(BookingStatus.CONFIRMED, 6),
                policy,
                NOW,
                0,
                false
        );

        assertThat(result.canCancel()).isFalse();

        assertThat(result.canReschedule()).isFalse();
    }

    @Test
    void shouldAllowCancellationForActivePendingBookingWhenIneligible() {

        Booking booking = booking(
                BookingStatus.PENDING_CONFIRMATION,
                48
        );

        when(booking.expiresAt())
                .thenReturn(NOW.plusSeconds(300));

        var result = PublicBookingActionsEvaluator.evaluate(
                booking,
                policy,
                NOW,
                0,
                false
        );

        assertThat(result.canCancel()).isTrue();

        assertThat(result.canReschedule()).isFalse();
    }

    @Test
    void shouldRejectBothActionsForExpiredPendingBookingWhenIneligible() {

        Booking booking = booking(
                BookingStatus.PENDING_CONFIRMATION,
                48
        );

        when(booking.expiresAt())
                .thenReturn(NOW.minusSeconds(1));

        var result = PublicBookingActionsEvaluator.evaluate(
                booking,
                policy,
                NOW,
                0,
                false
        );

        assertThat(result.canCancel()).isFalse();

        assertThat(result.canReschedule()).isFalse();
    }

    @Test
    void shouldRestoreRescheduleWhenOperationalEligibilityIsRecovered() {

        Booking booking = booking(
                BookingStatus.CONFIRMED,
                48
        );

        var unavailable = PublicBookingActionsEvaluator.evaluate(
                booking,
                policy,
                NOW,
                0,
                false
        );

        var recovered = PublicBookingActionsEvaluator.evaluate(
                booking,
                policy,
                NOW,
                0,
                true
        );

        assertThat(unavailable.canCancel()).isTrue();

        assertThat(unavailable.canReschedule()).isFalse();

        assertThat(recovered.canCancel()).isTrue();

        assertThat(recovered.canReschedule()).isTrue();
    }

    @Test
    void shouldNotRestoreRescheduleWhenPolicyLimitIsReached() {

        Booking booking = booking(
                BookingStatus.CONFIRMED,
                48
        );

        var result = PublicBookingActionsEvaluator.evaluate(
                booking,
                policy,
                NOW,
                policy.maximumReschedulesPerBooking(),
                true
        );

        assertThat(result.canCancel()).isTrue();

        assertThat(result.canReschedule()).isFalse();
    }


    private Booking booking(
            BookingStatus status,
            long hoursUntilStart
    ) {

        Booking booking = mock(Booking.class);

        when(booking.status()).thenReturn(status);

        when(booking.start()).thenReturn(
                NOW.plus(
                        hoursUntilStart,
                        ChronoUnit.HOURS
                )
        );

        return booking;
    }
}
