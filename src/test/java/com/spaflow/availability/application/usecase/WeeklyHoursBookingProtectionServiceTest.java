package com.spaflow.availability.application.usecase;

import com.spaflow.availability.application.port.out.AvailabilityRepositoryPort;
import com.spaflow.availability.application.port.out.ProtectedBookingQueryPort;
import com.spaflow.availability.application.port.out.TenantTimezonePort;
import com.spaflow.availability.domain.exception.WeeklyHoursBookingConflictException;
import com.spaflow.availability.domain.model.ProtectedBooking;
import com.spaflow.availability.domain.model.WeeklyHours;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.*;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WeeklyHoursBookingProtectionServiceTest {

    private static final ZoneId ZONE = ZoneId.of("America/Sao_Paulo");

    private static final Instant NOW = Instant.parse("2026-11-27T12:00:00Z");

    private static final LocalDate BOOKING_DATE = LocalDate.of(2026, 11, 30);

    private static final DayOfWeek MONDAY = DayOfWeek.MONDAY;

    @Mock
    private AvailabilityRepositoryPort availability;

    @Mock
    private ProtectedBookingQueryPort bookings;

    @Mock
    private TenantTimezonePort timezonePort;

    private WeeklyHoursBookingProtectionService service;

    private UUID tenantId;

    private UUID professionalId;

    private WeeklyHours spaHours;

    private WeeklyHours professionalHours;

    @BeforeEach
    void setUp() {

        tenantId = UUID.randomUUID();

        professionalId = UUID.randomUUID();

        service = new WeeklyHoursBookingProtectionService(
                availability,
                bookings,
                timezonePort,
                Clock.fixed(NOW, ZONE)
        );

        spaHours = hours(
                null,
                MONDAY,
                "08:00",
                "18:00"
        );

        professionalHours = hours(
                professionalId,
                MONDAY,
                "08:00",
                "18:00"
        );
    }

    @Test
    void shouldAllowUpdateWithoutActiveBookings() {

        when(bookings.findActiveBookings(
                tenantId,
                null,
                NOW
        )).thenReturn(List.of());

        assertThatCode(() ->
                service.validateUpdate(
                        spaHours,
                        change(spaHours, MONDAY, "08:00", "12:00")
                )
        ).doesNotThrowAnyException();

        verifyNoInteractions(
                availability,
                timezonePort
        );
    }

    @Test
    void shouldAllowUnchangedHours() {

        service.validateUpdate(
                spaHours,
                spaHours
        );

        verifyNoInteractions(
                availability,
                bookings,
                timezonePort
        );
    }

    @Test
    void shouldRejectSpaHoursReductionAffectingBooking() {

        ProtectedBooking booking =
                booking("14:00", "15:00");

        prepareSpaScope(List.of(booking));

        assertThatThrownBy(() ->
                service.validateUpdate(
                        spaHours,
                        change(spaHours, MONDAY, "08:00", "12:00")
                )
        ).isInstanceOfSatisfying(
                WeeklyHoursBookingConflictException.class,
                exception -> {

                    assertThat(
                            exception.getAffectedBookingIds()
                    ).containsExactly(booking.bookingId());

                    assertThat(
                            exception.getAffectedBookingCount()
                    ).isEqualTo(1);
                }
        );
    }

    @Test
    void shouldRejectProfessionalHoursReduction() {

        prepareProfessionalScope(
                List.of(booking("14:00", "15:00"))
        );

        assertThatThrownBy(() ->
                service.validateUpdate(
                        professionalHours,
                        change(
                                professionalHours,
                                MONDAY,
                                "08:00",
                                "12:00"
                        )
                )
        ).isInstanceOf(
                WeeklyHoursBookingConflictException.class
        );
    }

    @Test
    void shouldAllowReductionPreservingBooking() {

        prepareSpaScope(
                List.of(booking("09:00", "10:00"))
        );

        assertThatCode(() ->
                service.validateUpdate(
                        spaHours,
                        change(spaHours, MONDAY, "08:00", "12:00")
                )
        ).doesNotThrowAnyException();
    }

    @Test
    void shouldAllowHoursExpansion() {

        prepareSpaScope(
                List.of(booking("14:00", "15:00"))
        );

        assertThatCode(() ->
                service.validateUpdate(
                        spaHours,
                        change(spaHours, MONDAY, "07:00", "19:00")
                )
        ).doesNotThrowAnyException();
    }

    @Test
    void shouldProtectOccupiedEndIncludingBuffer() {

        prepareSpaScope(
                List.of(booking("13:45", "15:15"))
        );

        assertThatThrownBy(() ->
                service.validateUpdate(
                        spaHours,
                        change(spaHours, MONDAY, "08:00", "15:00")
                )
        ).isInstanceOf(
                WeeklyHoursBookingConflictException.class
        );
    }

    @Test
    void shouldProtectOccupiedStartIncludingBuffer() {

        prepareSpaScope(
                List.of(booking("13:45", "15:15"))
        );

        assertThatThrownBy(() ->
                service.validateUpdate(
                        spaHours,
                        change(spaHours, MONDAY, "14:00", "18:00")
                )
        ).isInstanceOf(
                WeeklyHoursBookingConflictException.class
        );
    }

    @Test
    void shouldAllowExactIntervalBoundaries() {

        prepareSpaScope(
                List.of(booking("13:45", "15:15"))
        );

        assertThatCode(() ->
                service.validateUpdate(
                        spaHours,
                        change(spaHours, MONDAY, "13:45", "15:15")
                )
        ).doesNotThrowAnyException();
    }

    @Test
    void shouldRejectChangingDayOfWeekWithBooking() {

        prepareSpaScope(
                List.of(booking("14:00", "15:00"))
        );

        assertThatThrownBy(() ->
                service.validateUpdate(
                        spaHours,
                        change(
                                spaHours,
                                DayOfWeek.TUESDAY,
                                "08:00",
                                "18:00"
                        )
                )
        ).isInstanceOf(
                WeeklyHoursBookingConflictException.class
        );
    }

    @Test
    void shouldRejectDeletionAffectingBooking() {

        prepareSpaScope(
                List.of(booking("14:00", "15:00"))
        );

        assertThatThrownBy(() ->
                service.validateDeletion(spaHours)
        ).isInstanceOf(
                WeeklyHoursBookingConflictException.class
        );
    }

    @Test
    void shouldAllowDeletionWithoutBookings() {

        when(bookings.findActiveBookings(
                tenantId,
                null,
                NOW
        )).thenReturn(List.of());

        assertThatCode(() ->
                service.validateDeletion(spaHours)
        ).doesNotThrowAnyException();
    }

    @Test
    void shouldReportAllAffectedBookings() {

        ProtectedBooking first =
                booking("13:00", "14:00");

        ProtectedBooking second =
                booking("15:00", "16:00");

        ProtectedBooking preserved =
                booking("09:00", "10:00");

        prepareSpaScope(
                List.of(first, second, preserved)
        );

        assertThatThrownBy(() ->
                service.validateUpdate(
                        spaHours,
                        change(spaHours, MONDAY, "08:00", "12:00")
                )
        ).isInstanceOfSatisfying(
                WeeklyHoursBookingConflictException.class,
                exception -> assertThat(
                        exception.getAffectedBookingIds()
                ).containsExactly(
                        first.bookingId(),
                        second.bookingId()
                )
        );
    }

    @Test
    void shouldNotRejectBecauseOfPreviouslyUncoveredBooking() {

        prepareSpaScope(
                List.of(booking("19:00", "20:00"))
        );

        assertThatCode(() ->
                service.validateUpdate(
                        spaHours,
                        change(spaHours, MONDAY, "08:00", "12:00")
                )
        ).doesNotThrowAnyException();
    }

    @Test
    void shouldRejectChangingProfessionalScope() {

        WeeklyHours candidate = new WeeklyHours(
                spaHours.id(),
                tenantId,
                professionalId,
                MONDAY,
                LocalTime.of(8, 0),
                LocalTime.of(18, 0)
        );

        assertThatThrownBy(() ->
                service.validateUpdate(
                        spaHours,
                        candidate
                )
        ).isInstanceOf(
                IllegalArgumentException.class
        );

        verifyNoInteractions(
                availability,
                bookings,
                timezonePort
        );
    }

    @Test
    void shouldRejectChangingTenantIdentity() {

        WeeklyHours candidate = new WeeklyHours(
                spaHours.id(),
                UUID.randomUUID(),
                null,
                MONDAY,
                LocalTime.of(8, 0),
                LocalTime.of(18, 0)
        );

        assertThatThrownBy(() ->
                service.validateUpdate(
                        spaHours,
                        candidate
                )
        ).isInstanceOf(
                IllegalArgumentException.class
        );

        verifyNoInteractions(
                availability,
                bookings,
                timezonePort
        );
    }

    // =====================================================
    // SUPORTE
    // =====================================================

    private void prepareSpaScope(
            List<ProtectedBooking> activeBookings
    ) {

        when(bookings.findActiveBookings(
                tenantId,
                null,
                NOW
        )).thenReturn(activeBookings);

        when(timezonePort.timezone(tenantId))
                .thenReturn(ZONE);

        when(availability.hours(tenantId, null))
                .thenReturn(List.of(spaHours));

        when(availability.hours(
                tenantId,
                professionalId
        )).thenReturn(
                List.of(professionalHours)
        );
    }

    private void prepareProfessionalScope(
            List<ProtectedBooking> activeBookings
    ) {

        when(bookings.findActiveBookings(
                tenantId,
                professionalId,
                NOW
        )).thenReturn(activeBookings);

        when(timezonePort.timezone(tenantId))
                .thenReturn(ZONE);

        when(availability.hours(
                tenantId,
                professionalId
        )).thenReturn(
                List.of(professionalHours)
        );

        when(availability.hours(tenantId, null))
                .thenReturn(List.of(spaHours));
    }

    private WeeklyHours hours(
            UUID professionalId,
            DayOfWeek day,
            String start,
            String end
    ) {

        return new WeeklyHours(
                UUID.randomUUID(),
                tenantId,
                professionalId,
                day,
                LocalTime.parse(start),
                LocalTime.parse(end)
        );
    }

    private WeeklyHours change(
            WeeklyHours current,
            DayOfWeek day,
            String start,
            String end
    ) {

        return new WeeklyHours(
                current.id(),
                current.tenantId(),
                current.professionalId(),
                day,
                LocalTime.parse(start),
                LocalTime.parse(end)
        );
    }

    private ProtectedBooking booking(
            String start,
            String end
    ) {

        return new ProtectedBooking(
                UUID.randomUUID(),
                tenantId,
                professionalId,
                toInstant(start),
                toInstant(end)
        );
    }

    private Instant toInstant(String time) {

        return BOOKING_DATE
                .atTime(LocalTime.parse(time))
                .atZone(ZONE)
                .toInstant();
    }
}
