
package com.spaflow.availability.application.usecase;

import com.spaflow.availability.application.port.out.AvailabilityRepositoryPort;
import com.spaflow.availability.application.port.out.BookingOccupancyPort;
import com.spaflow.availability.application.port.out.TenantTimezonePort;
import com.spaflow.availability.domain.model.AvailableSlot;
import com.spaflow.availability.domain.model.OccupiedInterval;
import com.spaflow.availability.domain.model.TimeBlock;
import com.spaflow.availability.domain.model.WeeklyHours;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.*;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class FindAvailableSlotsTimezoneTest {

    private AvailabilityRepositoryPort repository;
    private BookingOccupancyPort occupancyPort;
    private TenantTimezonePort timezonePort;

    private FindAvailableSlotsUseCase useCase;

    private final UUID tenantId = UUID.randomUUID();
    private final UUID professionalId = UUID.randomUUID();

    private static final ZoneId NEW_YORK =
            ZoneId.of("America/New_York");

    private static final LocalDate SPRING_DATE =
            LocalDate.of(2027, 3, 14);

    private static final LocalDate FALL_DATE =
            LocalDate.of(2027, 11, 7);

    @BeforeEach
    void setUp() {

        repository = mock(AvailabilityRepositoryPort.class);

        occupancyPort = mock(BookingOccupancyPort.class);

        timezonePort = mock(TenantTimezonePort.class);

        when(repository.professionalBelongsToTenant(
                tenantId,
                professionalId
        )).thenReturn(true);

        when(repository.blocks(
                eq(tenantId),
                eq(professionalId),
                any(Instant.class),
                any(Instant.class)
        )).thenReturn(List.of());

        when(occupancyPort.findOccupiedIntervals(
                eq(tenantId),
                eq(professionalId),
                any(Instant.class),
                any(Instant.class)
        )).thenReturn(List.of());

        when(occupancyPort.findPhysicalOccupiedIntervals(
                eq(tenantId),
                eq(professionalId),
                any(Instant.class),
                any(Instant.class),
                nullable(UUID.class)
        )).thenReturn(List.of());

        when(occupancyPort.findOccupiedIntervalsExcluding(
                eq(tenantId),
                eq(professionalId),
                any(Instant.class),
                any(Instant.class),
                any(UUID.class)
        )).thenReturn(List.of());
    }

    @Test
    void shouldExcludeNonexistentStartsDuringSpringTransition() {

        configureDate(SPRING_DATE, NEW_YORK);

        configureHours(
                SPRING_DATE,
                "00:00",
                "05:00"
        );

        List<AvailableSlot> slots = findSlots(
                SPRING_DATE,
                30,
                0,
                0,
                30
        );

        assertEquals(8, slots.size());

        assertEquals(
                List.of(
                        LocalTime.of(0, 0),
                        LocalTime.of(0, 30),
                        LocalTime.of(1, 0),
                        LocalTime.of(1, 30),
                        LocalTime.of(3, 0),
                        LocalTime.of(3, 30),
                        LocalTime.of(4, 0),
                        LocalTime.of(4, 30)
                ),
                slots.stream()
                        .map(slot -> slot.start().toLocalTime())
                        .toList()
        );
    }

    @Test
    void shouldCalculateRealDurationAcrossSpringTransition() {

        configureDate(SPRING_DATE, NEW_YORK);

        configureHours(
                SPRING_DATE,
                "00:00",
                "05:00"
        );

        AvailableSlot slot = requireSlot(
                findSlots(SPRING_DATE, 60, 0, 0, 30),
                "01:30"
        );

        assertEquals(
                OffsetDateTime.parse(
                        "2027-03-14T01:30:00-05:00"
                ),
                slot.start()
        );

        assertEquals(
                OffsetDateTime.parse(
                        "2027-03-14T03:30:00-04:00"
                ),
                slot.end()
        );

        assertEquals(
                Duration.ofMinutes(60),
                Duration.between(
                        slot.start().toInstant(),
                        slot.end().toInstant()
                )
        );
    }

    @Test
    void shouldExcludeAmbiguousStartsDuringFallTransition() {

        configureDate(FALL_DATE, NEW_YORK);

        configureHours(
                FALL_DATE,
                "00:00",
                "04:00"
        );

        List<AvailableSlot> slots = findSlots(
                FALL_DATE,
                30,
                0,
                0,
                30
        );

        assertEquals(6, slots.size());

        assertTrue(
                slots.stream().noneMatch(
                        slot -> slot.start().getHour() == 1
                )
        );

        assertEquals(
                List.of(
                        LocalTime.of(0, 0),
                        LocalTime.of(0, 30),
                        LocalTime.of(2, 0),
                        LocalTime.of(2, 30),
                        LocalTime.of(3, 0),
                        LocalTime.of(3, 30)
                ),
                slots.stream()
                        .map(slot -> slot.start().toLocalTime())
                        .toList()
        );
    }

    @Test
    void shouldCalculateRealDurationAcrossFallTransition() {

        configureDate(FALL_DATE, NEW_YORK);

        configureHours(
                FALL_DATE,
                "00:00",
                "05:00"
        );

        AvailableSlot slot = requireSlot(
                findSlots(FALL_DATE, 180, 0, 0, 30),
                "00:30"
        );

        assertEquals(
                OffsetDateTime.parse(
                        "2027-11-07T00:30:00-04:00"
                ),
                slot.start()
        );

        assertEquals(
                OffsetDateTime.parse(
                        "2027-11-07T02:30:00-05:00"
                ),
                slot.end()
        );

        assertEquals(
                Duration.ofMinutes(180),
                Duration.between(
                        slot.start().toInstant(),
                        slot.end().toInstant()
                )
        );
    }

    @Test
    void shouldAllowUnambiguousStartWithAmbiguousServiceEnd() {

        configureDate(FALL_DATE, NEW_YORK);

        configureHours(
                FALL_DATE,
                "00:00",
                "04:00"
        );

        AvailableSlot slot = requireSlot(
                findSlots(FALL_DATE, 60, 0, 0, 30),
                "00:30"
        );

        assertEquals(
                OffsetDateTime.parse(
                        "2027-11-07T01:30:00-04:00"
                ),
                slot.end()
        );
    }

    @Test
    void shouldNotLoseValidSlotsBecauseOfFallTransitionBuffer() {

        configureDate(FALL_DATE, NEW_YORK);

        configureHours(
                FALL_DATE,
                "00:30",
                "05:00"
        );

        List<AvailableSlot> slots = findSlots(
                FALL_DATE,
                30,
                120,
                0,
                15
        );

        assertFalse(slots.isEmpty());

        assertEquals(
                OffsetDateTime.parse(
                        "2027-11-07T02:00:00-05:00"
                ),
                slots.getFirst().start()
        );

        assertEquals(11, slots.size());
    }

    @Test
    void shouldRejectBufferBeforeOutsideSpringWorkingWindow() {

        configureDate(SPRING_DATE, NEW_YORK);

        configureHours(
                SPRING_DATE,
                "01:30",
                "05:00"
        );

        List<AvailableSlot> slots = findSlots(
                SPRING_DATE,
                30,
                60,
                0,
                15
        );

        assertFalse(slots.isEmpty());

        assertEquals(
                LocalTime.of(3, 30),
                slots.getFirst().start().toLocalTime()
        );

        assertFalse(
                containsSlot(slots, "03:00")
        );
    }

    @Test
    void shouldRespectBufferAfterAcrossSpringTransition() {

        configureDate(SPRING_DATE, NEW_YORK);

        configureHours(
                SPRING_DATE,
                "00:00",
                "04:00"
        );

        List<AvailableSlot> slots = findSlots(
                SPRING_DATE,
                60,
                0,
                30,
                30
        );

        assertTrue(containsSlot(slots, "01:30"));

        assertFalse(containsSlot(slots, "03:00"));

        AvailableSlot slot = requireSlot(slots, "01:30");

        assertEquals(
                LocalTime.of(3, 30),
                slot.end().toLocalTime()
        );
    }

    @Test
    void shouldRespectBothBuffersAcrossFallTransition() {

        configureDate(FALL_DATE, NEW_YORK);

        configureHours(
                FALL_DATE,
                "00:00",
                "03:00"
        );

        List<AvailableSlot> slots = findSlots(
                FALL_DATE,
                30,
                180,
                30,
                15
        );

        assertEquals(1, slots.size());

        assertEquals(
                LocalTime.of(2, 0),
                slots.getFirst().start().toLocalTime()
        );
    }

    @ParameterizedTest
    @CsvSource({
            "2027-03-14,02:00,05:00",
            "2027-03-14,00:00,02:30",
            "2027-11-07,01:00,05:00",
            "2027-11-07,00:00,01:30"
    })
    void shouldDiscardWorkingWindowsWithInvalidBoundaries(
            String dateValue,
            String opening,
            String closing
    ) {

        LocalDate date = LocalDate.parse(dateValue);

        configureDate(date, NEW_YORK);

        configureHours(date, opening, closing);

        assertTrue(
                findSlots(date, 30, 0, 0, 15).isEmpty()
        );

        verifyNoInteractions(occupancyPort);

        verify(repository, never()).blocks(
                any(),
                any(),
                any(),
                any()
        );
    }

    @Test
    void shouldNotHideInvalidSpaBoundaryThroughIntersection() {

        configureDate(SPRING_DATE, NEW_YORK);

        configureHours(
                SPRING_DATE,
                "02:30",
                "06:00",
                "03:30",
                "05:00"
        );

        assertTrue(
                findSlots(SPRING_DATE, 30, 0, 0, 15)
                        .isEmpty()
        );

        verifyNoInteractions(occupancyPort);
    }

    @Test
    void shouldNotHideInvalidProfessionalBoundaryThroughIntersection() {

        configureDate(FALL_DATE, NEW_YORK);

        configureHours(
                FALL_DATE,
                "02:00",
                "05:00",
                "01:30",
                "06:00"
        );

        assertTrue(
                findSlots(FALL_DATE, 30, 0, 0, 15)
                        .isEmpty()
        );

        verifyNoInteractions(occupancyPort);
    }

    @ParameterizedTest
    @CsvSource({
            "2027-03-14,23",
            "2027-11-07,25"
    })
    void shouldQueryActualBusinessDayInterval(
            String dateValue,
            long expectedHours
    ) {

        LocalDate date = LocalDate.parse(dateValue);

        configureDate(date, NEW_YORK);

        configureHours(date, "09:00", "18:00");

        assertFalse(
                findSlots(date, 60, 0, 0, 15).isEmpty()
        );

        Instant from = date.atStartOfDay(NEW_YORK)
                .toInstant();

        Instant to = date.plusDays(1)
                .atStartOfDay(NEW_YORK)
                .toInstant();

        assertEquals(
                Duration.ofHours(expectedHours),
                Duration.between(from, to)
        );

        verify(occupancyPort).findOccupiedIntervals(
                tenantId,
                professionalId,
                from,
                to
        );

        verify(repository).blocks(
                tenantId,
                professionalId,
                from,
                to
        );
    }

    @Test
    void shouldReturnEmptyForNonexistentCivilDate() {

        LocalDate date = LocalDate.of(2011, 12, 30);

        ZoneId apia = ZoneId.of("Pacific/Apia");

        configureDate(date, apia);

        assertTrue(
                findSlots(date, 60, 0, 0, 15).isEmpty()
        );

        verifyNoInteractions(occupancyPort);

        verify(repository, never()).hours(
                any(),
                any(),
                any()
        );

        verify(repository, never()).blocks(
                any(),
                any(),
                any(),
                any()
        );
    }

    @Test
    void shouldHandleThirtyMinuteSpringTransition() {

        LocalDate date = LocalDate.of(2027, 10, 3);

        ZoneId zone = ZoneId.of("Australia/Lord_Howe");

        configureDate(date, zone);

        configureHours(date, "01:00", "04:00");

        List<AvailableSlot> slots = findSlots(
                date,
                30,
                0,
                0,
                15
        );

        assertFalse(containsSlot(slots, "02:00"));

        assertFalse(containsSlot(slots, "02:15"));

        AvailableSlot slot = requireSlot(slots, "01:45");

        assertEquals(
                OffsetDateTime.parse(
                        "2027-10-03T02:45:00+11:00"
                ),
                slot.end()
        );
    }

    @Test
    void shouldHandleThirtyMinuteFallTransition() {

        LocalDate date = LocalDate.of(2027, 4, 4);

        ZoneId zone = ZoneId.of("Australia/Lord_Howe");

        configureDate(date, zone);

        configureHours(date, "00:00", "04:00");

        List<AvailableSlot> slots = findSlots(
                date,
                60,
                0,
                0,
                15
        );

        assertFalse(containsSlot(slots, "01:30"));

        assertFalse(containsSlot(slots, "01:45"));

        AvailableSlot slot = requireSlot(slots, "01:15");

        assertEquals(
                OffsetDateTime.parse(
                        "2027-04-04T01:45:00+10:30"
                ),
                slot.end()
        );

        assertEquals(
                Duration.ofMinutes(60),
                Duration.between(
                        slot.start().toInstant(),
                        slot.end().toInstant()
                )
        );
    }

    @Test
    void shouldSupportTimezoneWithFortyFiveMinuteOffset() {

        LocalDate date = LocalDate.of(2027, 6, 10);

        ZoneId zone = ZoneId.of("Asia/Kathmandu");

        configureDate(date, zone);

        configureHours(date, "09:00", "11:00");

        AvailableSlot slot = requireSlot(
                findSlots(date, 60, 0, 0, 30),
                "09:00"
        );

        assertEquals(
                ZoneOffset.of("+05:45"),
                slot.start().getOffset()
        );

        assertEquals(
                Instant.parse("2027-06-10T03:15:00Z"),
                slot.start().toInstant()
        );
    }

    @Test
    void shouldRejectBookingConflictInRepeatedHour() {

        configureDate(FALL_DATE, NEW_YORK);

        configureHours(
                FALL_DATE,
                "00:00",
                "04:00"
        );

        when(occupancyPort.findOccupiedIntervals(
                eq(tenantId),
                eq(professionalId),
                any(Instant.class),
                any(Instant.class)
        )).thenReturn(
                List.of(
                        new OccupiedInterval(
                                Instant.parse(
                                        "2027-11-07T06:00:00Z"
                                ),
                                Instant.parse(
                                        "2027-11-07T06:30:00Z"
                                )
                        )
                )
        );

        List<AvailableSlot> slots = findSlots(
                FALL_DATE,
                120,
                0,
                0,
                30
        );

        // 00:30 EDT até 01:30 EST ocupa 04:30Z–06:30Z.
        assertFalse(containsSlot(slots, "00:30"));

        // 00:00 EDT termina exatamente às 06:00Z.
        assertTrue(containsSlot(slots, "00:00"));
    }

    @Test
    void shouldRejectTimeBlockConflictOnlyInBufferBefore() {

        configureDate(FALL_DATE, NEW_YORK);

        configureHours(
                FALL_DATE,
                "00:00",
                "05:00"
        );

        when(repository.blocks(
                eq(tenantId),
                eq(professionalId),
                any(Instant.class),
                any(Instant.class)
        )).thenReturn(
                List.of(
                        new TimeBlock(
                                UUID.randomUUID(),
                                tenantId,
                                professionalId,
                                Instant.parse(
                                        "2027-11-07T06:15:00Z"
                                ),
                                Instant.parse(
                                        "2027-11-07T06:45:00Z"
                                ),
                                "Bloqueio durante transição"
                        )
                )
        );

        List<AvailableSlot> slots = findSlots(
                FALL_DATE,
                30,
                60,
                0,
                15
        );

        assertFalse(containsSlot(slots, "02:00"));

        assertFalse(containsSlot(slots, "02:30"));

        assertTrue(containsSlot(slots, "02:45"));
    }

    @Test
    void shouldRejectBookingConflictOnlyInBufferAfter() {

        configureDate(SPRING_DATE, NEW_YORK);

        configureHours(
                SPRING_DATE,
                "00:00",
                "05:00"
        );

        when(occupancyPort.findOccupiedIntervals(
                eq(tenantId),
                eq(professionalId),
                any(Instant.class),
                any(Instant.class)
        )).thenReturn(
                List.of(
                        new OccupiedInterval(
                                Instant.parse(
                                        "2027-03-14T07:30:00Z"
                                ),
                                Instant.parse(
                                        "2027-03-14T07:45:00Z"
                                )
                        )
                )
        );

        List<AvailableSlot> slots = findSlots(
                SPRING_DATE,
                60,
                0,
                30,
                30
        );

        assertFalse(containsSlot(slots, "01:30"));

        assertTrue(containsSlot(slots, "01:00"));
    }

    @Test
    void shouldPreservePhysicalOccupancyQueryOnTwentyFiveHourDay() {

        configureDate(FALL_DATE, NEW_YORK);

        configureHours(
                FALL_DATE,
                "09:00",
                "18:00"
        );

        UUID excludedBookingId = UUID.randomUUID();

        List<AvailableSlot> slots = useCase.executeForWrite(
                tenantId,
                professionalId,
                FALL_DATE,
                60,
                15,
                15,
                15,
                excludedBookingId
        );

        assertFalse(slots.isEmpty());

        verify(occupancyPort)
                .findPhysicalOccupiedIntervals(
                        tenantId,
                        professionalId,
                        Instant.parse(
                                "2027-11-07T04:00:00Z"
                        ),
                        Instant.parse(
                                "2027-11-08T05:00:00Z"
                        ),
                        excludedBookingId
                );

        verify(occupancyPort, never())
                .findOccupiedIntervals(
                        any(),
                        any(),
                        any(),
                        any()
                );

        verify(occupancyPort, never())
                .findOccupiedIntervalsExcluding(
                        any(),
                        any(),
                        any(),
                        any(),
                        any()
                );
    }

    @Test
    void shouldPreserveExcludedBookingOnTwentyThreeHourDay() {

        configureDate(SPRING_DATE, NEW_YORK);

        configureHours(
                SPRING_DATE,
                "09:00",
                "18:00"
        );

        UUID excludedBookingId = UUID.randomUUID();

        List<AvailableSlot> slots = useCase.execute(
                tenantId,
                professionalId,
                SPRING_DATE,
                60,
                0,
                0,
                15,
                excludedBookingId
        );

        assertFalse(slots.isEmpty());

        verify(occupancyPort)
                .findOccupiedIntervalsExcluding(
                        tenantId,
                        professionalId,
                        Instant.parse(
                                "2027-03-14T05:00:00Z"
                        ),
                        Instant.parse(
                                "2027-03-15T04:00:00Z"
                        ),
                        excludedBookingId
                );
    }

    @Test
    void shouldRejectPreparationStartingExactlyAtCurrentInstant() {

        Instant now = Instant.parse(
                "2027-11-07T06:00:00Z"
        );

        configureClock(NEW_YORK, now);

        configureHours(
                FALL_DATE,
                "00:00",
                "05:00"
        );

        List<AvailableSlot> slots = findSlots(
                FALL_DATE,
                30,
                60,
                0,
                15
        );

        assertFalse(containsSlot(slots, "02:00"));

        assertTrue(containsSlot(slots, "02:15"));
    }

    @Test
    void shouldReturnSlotsOrderedByAbsoluteStart() {

        configureDate(FALL_DATE, NEW_YORK);

        configureHours(
                FALL_DATE,
                "00:00",
                "05:00"
        );

        List<AvailableSlot> slots = findSlots(
                FALL_DATE,
                30,
                0,
                0,
                15
        );

        assertFalse(slots.isEmpty());

        for (int i = 1; i < slots.size(); i++) {

            assertTrue(
                    slots.get(i - 1)
                            .start()
                            .toInstant()
                            .isBefore(
                                    slots.get(i)
                                            .start()
                                            .toInstant()
                            )
            );
        }
    }

    @Test
    void shouldNotGenerateDuplicateSlotsFromMultipleWindows() {

        configureDate(FALL_DATE, NEW_YORK);

        WeeklyHours spa = new WeeklyHours(
                UUID.randomUUID(),
                tenantId,
                null,
                FALL_DATE.getDayOfWeek(),
                LocalTime.MIDNIGHT,
                LocalTime.of(4, 0)
        );

        WeeklyHours professional = new WeeklyHours(
                UUID.randomUUID(),
                tenantId,
                professionalId,
                FALL_DATE.getDayOfWeek(),
                LocalTime.MIDNIGHT,
                LocalTime.of(4, 0)
        );

        when(repository.hours(
                tenantId,
                null,
                FALL_DATE.getDayOfWeek()
        )).thenReturn(List.of(spa, spa));

        when(repository.hours(
                tenantId,
                professionalId,
                FALL_DATE.getDayOfWeek()
        )).thenReturn(List.of(professional));

        List<AvailableSlot> slots = findSlots(
                FALL_DATE,
                30,
                0,
                0,
                30
        );

        assertEquals(6, slots.size());

        assertEquals(
                slots.size(),
                slots.stream()
                        .map(slot -> slot.start().toInstant())
                        .distinct()
                        .count()
        );
    }

    @Test
    void shouldPreserveHistoricalSaoPauloSpringTransition() {

        LocalDate date = LocalDate.of(2018, 11, 4);

        ZoneId zone = ZoneId.of("America/Sao_Paulo");

        configureDate(date, zone);

        configureHours(date, "01:00", "04:00");

        List<AvailableSlot> slots = findSlots(
                date,
                60,
                0,
                0,
                30
        );

        assertEquals(5, slots.size());

        assertEquals(
                OffsetDateTime.parse(
                        "2018-11-04T01:00:00-02:00"
                ),
                slots.getFirst().start()
        );

        verify(occupancyPort).findOccupiedIntervals(
                tenantId,
                professionalId,
                Instant.parse("2018-11-04T03:00:00Z"),
                Instant.parse("2018-11-05T02:00:00Z")
        );
    }

    private void configureDate(
            LocalDate date,
            ZoneId zone
    ) {

        Instant now = date.minusDays(1)
                .atTime(12, 0)
                .atZone(zone)
                .toInstant();

        configureClock(zone, now);
    }

    private void configureClock(
            ZoneId zone,
            Instant now
    ) {

        when(timezonePort.timezone(tenantId))
                .thenReturn(zone);

        Clock clock = Clock.fixed(
                now,
                ZoneOffset.UTC
        );

        useCase = new FindAvailableSlotsUseCase(
                repository,
                timezonePort,
                clock,
                occupancyPort
        );
    }

    private void configureHours(
            LocalDate date,
            String opening,
            String closing
    ) {

        configureHours(
                date,
                opening,
                closing,
                opening,
                closing
        );
    }

    private void configureHours(
            LocalDate date,
            String spaOpening,
            String spaClosing,
            String professionalOpening,
            String professionalClosing
    ) {

        WeeklyHours spaHours = new WeeklyHours(
                UUID.randomUUID(),
                tenantId,
                null,
                date.getDayOfWeek(),
                LocalTime.parse(spaOpening),
                LocalTime.parse(spaClosing)
        );

        WeeklyHours professionalHours = new WeeklyHours(
                UUID.randomUUID(),
                tenantId,
                professionalId,
                date.getDayOfWeek(),
                LocalTime.parse(professionalOpening),
                LocalTime.parse(professionalClosing)
        );

        when(repository.hours(
                tenantId,
                null,
                date.getDayOfWeek()
        )).thenReturn(List.of(spaHours));

        when(repository.hours(
                tenantId,
                professionalId,
                date.getDayOfWeek()
        )).thenReturn(List.of(professionalHours));
    }

    private List<AvailableSlot> findSlots(
            LocalDate date,
            int duration,
            int bufferBefore,
            int bufferAfter,
            int step
    ) {

        return useCase.execute(
                tenantId,
                professionalId,
                date,
                duration,
                bufferBefore,
                bufferAfter,
                step
        );
    }

    private boolean containsSlot(
            List<AvailableSlot> slots,
            String localTime
    ) {

        LocalTime expected = LocalTime.parse(localTime);

        return slots.stream()
                .anyMatch(slot ->
                        slot.start()
                                .toLocalTime()
                                .equals(expected)
                );
    }

    private AvailableSlot requireSlot(
            List<AvailableSlot> slots,
            String localTime
    ) {

        LocalTime expected = LocalTime.parse(localTime);

        return slots.stream()
                .filter(slot ->
                        slot.start()
                                .toLocalTime()
                                .equals(expected)
                )
                .findFirst()
                .orElseThrow(() ->
                        new AssertionError(
                                "Slot esperado não encontrado: "
                                        + localTime
                                        + ". Disponíveis: "
                                        + slots
                        )
                );
    }
}
