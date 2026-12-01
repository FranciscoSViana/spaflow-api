package com.spaflow.availability.application.usecase;

import com.spaflow.availability.application.port.out.AvailabilityRepositoryPort;
import com.spaflow.availability.application.port.out.ProtectedBookingQueryPort;
import com.spaflow.availability.application.port.out.TenantTimezonePort;
import com.spaflow.availability.domain.exception.WeeklyHoursBookingConflictException;
import com.spaflow.availability.domain.model.ProtectedBooking;
import com.spaflow.availability.domain.model.WeeklyHours;
import org.assertj.core.api.ThrowableAssert;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.*;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WeeklyHoursBookingProtectionTimezoneTest {

    private static final ZoneId NEW_YORK =
            ZoneId.of("America/New_York");

    private static final LocalDate GAP =
            LocalDate.of(2027, 3, 14);

    private static final LocalDate OVERLAP =
            LocalDate.of(2027, 11, 7);

    private static final Instant NOW =
            Instant.parse("2027-03-01T12:00:00Z");

    @Mock
    private AvailabilityRepositoryPort availability;

    @Mock
    private ProtectedBookingQueryPort bookings;

    @Mock
    private TenantTimezonePort timezonePort;

    private WeeklyHoursBookingProtectionService service;

    private UUID tenantId;

    private UUID professionalId;

    @BeforeEach
    void setUp() {

        tenantId = UUID.randomUUID();

        professionalId = UUID.randomUUID();

        service = new WeeklyHoursBookingProtectionService(
                availability,
                bookings,
                timezonePort,
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }

    // =====================================================
    // DST GAP
    // =====================================================

    @Test
    void shouldAllowReductionPreservingBookingAcrossGap() {

        WeeklyHours spa = spa(GAP, "00:00", "05:00");

        WeeklyHours professional =
                professional(GAP, "00:00", "05:00");

        ProtectedBooking booking = booking(
                "2027-03-14T06:30:00Z",
                "2027-03-14T07:30:00Z"
        );

        prepareSpaScope(
                NEW_YORK,
                spa,
                professional,
                booking
        );

        assertThatCode(() ->
                service.validateUpdate(
                        spa,
                        change(spa, "01:00", "04:00")
                )
        ).doesNotThrowAnyException();
    }

    @Test
    void shouldRejectReductionLosingCoverageAcrossGap() {

        WeeklyHours spa = spa(GAP, "00:00", "05:00");

        WeeklyHours professional =
                professional(GAP, "00:00", "05:00");

        ProtectedBooking booking = booking(
                "2027-03-14T06:30:00Z",
                "2027-03-14T07:30:00Z"
        );

        prepareSpaScope(
                NEW_YORK,
                spa,
                professional,
                booking
        );

        assertConflict(
                booking,
                () -> service.validateUpdate(
                        spa,
                        change(spa, "03:00", "05:00")
                )
        );
    }

    @Test
    void shouldRejectNonexistentOpeningTime() {

        WeeklyHours spa = spa(GAP, "00:00", "05:00");

        WeeklyHours professional =
                professional(GAP, "00:00", "05:00");

        ProtectedBooking booking = booking(
                "2027-03-14T07:30:00Z",
                "2027-03-14T08:30:00Z"
        );

        prepareSpaScope(
                NEW_YORK,
                spa,
                professional,
                booking
        );

        assertConflict(
                booking,
                () -> service.validateUpdate(
                        spa,
                        change(spa, "02:30", "05:00")
                )
        );
    }

    @Test
    void shouldRejectNonexistentClosingTime() {

        WeeklyHours spa = spa(GAP, "00:00", "05:00");

        WeeklyHours professional =
                professional(GAP, "00:00", "05:00");

        ProtectedBooking booking = booking(
                "2027-03-14T06:00:00Z",
                "2027-03-14T06:30:00Z"
        );

        prepareSpaScope(
                NEW_YORK,
                spa,
                professional,
                booking
        );

        assertConflict(
                booking,
                () -> service.validateUpdate(
                        spa,
                        change(spa, "00:00", "02:30")
                )
        );
    }

    // =====================================================
    // DST OVERLAP
    // =====================================================

    @Test
    void shouldPreserveBookingAcrossRepeatedHour() {

        WeeklyHours spa =
                spa(OVERLAP, "00:00", "05:00");

        WeeklyHours professional =
                professional(OVERLAP, "00:00", "05:00");

        ProtectedBooking booking = booking(
                "2027-11-07T04:30:00Z",
                "2027-11-07T07:30:00Z"
        );

        prepareSpaScope(
                NEW_YORK,
                spa,
                professional,
                booking
        );

        assertThatCode(() ->
                service.validateUpdate(
                        spa,
                        change(spa, "00:00", "03:00")
                )
        ).doesNotThrowAnyException();
    }

    @Test
    void shouldRejectReducedClosingAcrossRepeatedHour() {

        WeeklyHours spa =
                spa(OVERLAP, "00:00", "05:00");

        WeeklyHours professional =
                professional(OVERLAP, "00:00", "05:00");

        ProtectedBooking booking = booking(
                "2027-11-07T04:30:00Z",
                "2027-11-07T07:30:00Z"
        );

        prepareSpaScope(
                NEW_YORK,
                spa,
                professional,
                booking
        );

        assertConflict(
                booking,
                () -> service.validateUpdate(
                        spa,
                        change(spa, "00:00", "02:00")
                )
        );
    }

    @Test
    void shouldRejectAmbiguousProfessionalOpening() {

        WeeklyHours spa =
                spa(OVERLAP, "00:00", "05:00");

        WeeklyHours professional =
                professional(OVERLAP, "00:00", "05:00");

        ProtectedBooking booking = booking(
                "2027-11-07T07:00:00Z",
                "2027-11-07T08:00:00Z"
        );

        prepareProfessionalScope(
                NEW_YORK,
                spa,
                professional,
                booking
        );

        assertConflict(
                booking,
                () -> service.validateUpdate(
                        professional,
                        change(professional, "01:30", "05:00")
                )
        );
    }

    @Test
    void shouldRejectAmbiguousClosingTime() {

        WeeklyHours spa =
                spa(OVERLAP, "00:00", "05:00");

        WeeklyHours professional =
                professional(OVERLAP, "00:00", "05:00");

        ProtectedBooking booking = booking(
                "2027-11-07T04:15:00Z",
                "2027-11-07T04:45:00Z"
        );

        prepareSpaScope(
                NEW_YORK,
                spa,
                professional,
                booking
        );

        assertConflict(
                booking,
                () -> service.validateUpdate(
                        spa,
                        change(spa, "00:00", "01:30")
                )
        );
    }

    @Test
    void shouldProtectIntervalWithReversedLocalTimes() {

        WeeklyHours spa =
                spa(OVERLAP, "00:00", "05:00");

        WeeklyHours professional =
                professional(OVERLAP, "00:00", "05:00");

        ProtectedBooking booking = booking(
                "2027-11-07T05:45:00Z",
                "2027-11-07T06:15:00Z"
        );

        prepareSpaScope(
                NEW_YORK,
                spa,
                professional,
                booking
        );

        assertConflict(
                booking,
                () -> service.validateDeletion(spa)
        );
    }

    // =====================================================
    // EXPEDIENTES INDETERMINADOS
    // =====================================================

    @Test
    void shouldAllowCorrectionOfAmbiguousOpening() {

        WeeklyHours spa =
                spa(OVERLAP, "01:30", "05:00");

        WeeklyHours professional =
                professional(OVERLAP, "00:00", "05:00");

        ProtectedBooking booking = booking(
                "2027-11-07T07:00:00Z",
                "2027-11-07T08:00:00Z"
        );

        prepareSpaScope(
                NEW_YORK,
                spa,
                professional,
                booking
        );

        assertThatCode(() ->
                service.validateUpdate(
                        spa,
                        change(spa, "00:00", "05:00")
                )
        ).doesNotThrowAnyException();
    }

    @Test
    void shouldRejectDeletionOfIndeterminateWindow() {

        WeeklyHours spa =
                spa(OVERLAP, "01:30", "05:00");

        WeeklyHours professional =
                professional(OVERLAP, "00:00", "05:00");

        ProtectedBooking booking = booking(
                "2027-11-07T07:00:00Z",
                "2027-11-07T08:00:00Z"
        );

        prepareSpaScope(
                NEW_YORK,
                spa,
                professional,
                booking
        );

        assertConflict(
                booking,
                () -> service.validateDeletion(spa)
        );
    }

    @Test
    void shouldRejectChangeKeepingIndeterminateCoverage() {

        WeeklyHours spa =
                spa(OVERLAP, "01:30", "05:00");

        WeeklyHours professional =
                professional(OVERLAP, "00:00", "05:00");

        ProtectedBooking booking = booking(
                "2027-11-07T07:00:00Z",
                "2027-11-07T08:00:00Z"
        );

        prepareSpaScope(
                NEW_YORK,
                spa,
                professional,
                booking
        );

        assertConflict(
                booking,
                () -> service.validateUpdate(
                        spa,
                        change(spa, "01:15", "05:00")
                )
        );
    }

    @Test
    void shouldRejectIntroducingIndeterminateCoverage() {

        WeeklyHours spa =
                spa(OVERLAP, "03:00", "05:00");

        WeeklyHours professional =
                professional(OVERLAP, "00:00", "05:00");

        ProtectedBooking booking = booking(
                "2027-11-07T07:00:00Z",
                "2027-11-07T07:30:00Z"
        );

        prepareSpaScope(
                NEW_YORK,
                spa,
                professional,
                booking
        );

        assertConflict(
                booking,
                () -> service.validateUpdate(
                        spa,
                        change(spa, "01:30", "05:00")
                )
        );
    }

    @Test
    void shouldAllowValidAlternativeWindowAfterDeletion() {

        WeeklyHours spa =
                spa(OVERLAP, "00:00", "01:30");

        WeeklyHours alternative =
                spa(OVERLAP, "02:00", "05:00");

        WeeklyHours professional =
                professional(OVERLAP, "00:00", "05:00");

        ProtectedBooking booking = booking(
                "2027-11-07T07:00:00Z",
                "2027-11-07T08:00:00Z"
        );

        when(bookings.findActiveBookings(
                tenantId,
                null,
                NOW
        )).thenReturn(List.of(booking));

        when(timezonePort.timezone(tenantId))
                .thenReturn(NEW_YORK);

        when(availability.hours(tenantId, null))
                .thenReturn(List.of(spa, alternative));

        when(availability.hours(tenantId, professionalId))
                .thenReturn(List.of(professional));

        assertThatCode(() ->
                service.validateDeletion(spa)
        ).doesNotThrowAnyException();
    }

    // =====================================================
    // BUFFERS
    // =====================================================

    @Test
    void shouldProtectOccupiedStartAcrossDstGap() {

        WeeklyHours spa = spa(GAP, "00:00", "05:00");

        WeeklyHours professional =
                professional(GAP, "00:00", "05:00");

        ProtectedBooking booking = booking(
                "2027-03-14T06:45:00Z",
                "2027-03-14T08:00:00Z"
        );

        prepareSpaScope(
                NEW_YORK,
                spa,
                professional,
                booking
        );

        assertConflict(
                booking,
                () -> service.validateUpdate(
                        spa,
                        change(spa, "03:00", "05:00")
                )
        );
    }

    @Test
    void shouldProtectOccupiedEndAcrossDstOverlap() {

        WeeklyHours spa =
                spa(OVERLAP, "00:00", "05:00");

        WeeklyHours professional =
                professional(OVERLAP, "00:00", "05:00");

        ProtectedBooking booking = booking(
                "2027-11-07T04:30:00Z",
                "2027-11-07T07:15:00Z"
        );

        prepareSpaScope(
                NEW_YORK,
                spa,
                professional,
                booking
        );

        assertConflict(
                booking,
                () -> service.validateUpdate(
                        spa,
                        change(spa, "00:00", "02:00")
                )
        );
    }

    @Test
    void shouldAllowExactAbsoluteBoundaries() {

        WeeklyHours spa =
                spa(OVERLAP, "00:00", "05:00");

        WeeklyHours professional =
                professional(OVERLAP, "00:00", "05:00");

        ProtectedBooking booking = booking(
                "2027-11-07T04:30:00Z",
                "2027-11-07T07:30:00Z"
        );

        prepareSpaScope(
                NEW_YORK,
                spa,
                professional,
                booking
        );

        assertThatCode(() ->
                service.validateUpdate(
                        spa,
                        change(spa, "00:30", "02:30")
                )
        ).doesNotThrowAnyException();
    }

    // =====================================================
    // TRANSIÇÕES DE 30 MINUTOS
    // =====================================================

    @Test
    void shouldProtectBookingAcrossThirtyMinuteOverlap() {

        ZoneId lordHowe =
                ZoneId.of("Australia/Lord_Howe");

        LocalDate date =
                LocalDate.of(2027, 4, 4);

        WeeklyHours spa = spa(date, "00:00", "05:00");

        WeeklyHours professional =
                professional(date, "00:00", "05:00");

        ProtectedBooking booking = booking(
                "2027-04-03T14:45:00Z",
                "2027-04-03T15:15:00Z"
        );

        prepareSpaScope(
                lordHowe,
                spa,
                professional,
                booking
        );

        assertConflict(
                booking,
                () -> service.validateUpdate(
                        spa,
                        change(spa, "00:00", "01:45")
                )
        );
    }

    // =====================================================
    // SUPORTE
    // =====================================================

    private void prepareSpaScope(
            ZoneId zone,
            WeeklyHours spa,
            WeeklyHours professional,
            ProtectedBooking booking
    ) {

        when(bookings.findActiveBookings(
                tenantId,
                null,
                NOW
        )).thenReturn(List.of(booking));

        when(timezonePort.timezone(tenantId))
                .thenReturn(zone);

        when(availability.hours(tenantId, null))
                .thenReturn(List.of(spa));

        when(availability.hours(
                tenantId,
                professionalId
        )).thenReturn(List.of(professional));
    }

    private void prepareProfessionalScope(
            ZoneId zone,
            WeeklyHours spa,
            WeeklyHours professional,
            ProtectedBooking booking
    ) {

        when(bookings.findActiveBookings(
                tenantId,
                professionalId,
                NOW
        )).thenReturn(List.of(booking));

        when(timezonePort.timezone(tenantId))
                .thenReturn(zone);

        when(availability.hours(tenantId, null))
                .thenReturn(List.of(spa));

        when(availability.hours(
                tenantId,
                professionalId
        )).thenReturn(List.of(professional));
    }

    private void assertConflict(
            ProtectedBooking booking,
            ThrowableAssert.ThrowingCallable operation
    ) {

        assertThatThrownBy(operation)
                .isInstanceOfSatisfying(
                        WeeklyHoursBookingConflictException.class,
                        exception -> assertThat(
                                exception.getAffectedBookingIds()
                        ).containsExactly(booking.bookingId())
                );
    }

    private WeeklyHours spa(
            LocalDate date,
            String start,
            String end
    ) {

        return hours(null, date, start, end);
    }

    private WeeklyHours professional(
            LocalDate date,
            String start,
            String end
    ) {

        return hours(professionalId, date, start, end);
    }

    private WeeklyHours hours(
            UUID professional,
            LocalDate date,
            String start,
            String end
    ) {

        return new WeeklyHours(
                UUID.randomUUID(),
                tenantId,
                professional,
                date.getDayOfWeek(),
                LocalTime.parse(start),
                LocalTime.parse(end)
        );
    }

    private WeeklyHours change(
            WeeklyHours current,
            String start,
            String end
    ) {

        return new WeeklyHours(
                current.id(),
                current.tenantId(),
                current.professionalId(),
                current.dayOfWeek(),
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
                Instant.parse(start),
                Instant.parse(end)
        );
    }
}
