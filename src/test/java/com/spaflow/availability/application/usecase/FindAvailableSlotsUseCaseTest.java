package com.spaflow.availability.application.usecase;

import com.spaflow.availability.application.port.out.AvailabilityRepositoryPort;
import com.spaflow.availability.application.port.out.BookingOccupancyPort;
import com.spaflow.availability.application.port.out.TenantTimezonePort;
import com.spaflow.availability.domain.model.OccupiedInterval;
import com.spaflow.availability.domain.model.WeeklyHours;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.*;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class FindAvailableSlotsUseCaseTest {

    private AvailabilityRepositoryPort repository;
    private TenantTimezonePort timezonePort;
    private FindAvailableSlotsUseCase useCase;
    private BookingOccupancyPort bookingOccupancyPort;

    private final UUID tenantId = UUID.randomUUID();
    private final UUID professionalId = UUID.randomUUID();

    private final ZoneId zone = ZoneId.of("America/Sao_Paulo");

    private final LocalDate date = LocalDate.of(2026, 11, 23);

    @BeforeEach
    void setUp() {

        repository = mock(AvailabilityRepositoryPort.class);

        timezonePort = mock(TenantTimezonePort.class);

        bookingOccupancyPort = mock(BookingOccupancyPort.class);

        Clock clock = Clock.fixed(
                Instant.parse("2026-11-22T12:00:00Z"),
                ZoneId.of("UTC")
        );

        useCase = new FindAvailableSlotsUseCase(
                repository,
                timezonePort,
                clock,
                bookingOccupancyPort
        );

        when(repository.professionalBelongsToTenant(
                tenantId,
                professionalId
        )).thenReturn(true);

        when(timezonePort.timezone(tenantId))
                .thenReturn(zone);

        when(repository.blocks(
                eq(tenantId),
                eq(professionalId),
                any(Instant.class),
                any(Instant.class)
        )).thenReturn(List.of());
    }

    @Test
    void shouldReturnSlotsWithinWorkingHours() {

        configureHours(
                LocalTime.of(9, 0),
                LocalTime.of(18, 0),
                LocalTime.of(10, 0),
                LocalTime.of(12, 0)
        );

        var slots = useCase.execute(
                tenantId,
                professionalId,
                date,
                60,
                0,
                0,
                30
        );

        assertEquals(3, slots.size());

        assertEquals(
                LocalTime.of(10, 0),
                slots.getFirst().start().toLocalTime()
        );

        assertEquals(
                LocalTime.of(11, 0),
                slots.getLast().start().toLocalTime()
        );
    }

    @Test
    void shouldReturnEmptyWhenProfessionalDoesNotWork() {

        when(repository.hours(
                tenantId,
                null,
                DayOfWeek.MONDAY
        )).thenReturn(List.of());

        var slots = useCase.execute(
                tenantId,
                professionalId,
                date,
                60,
                0,
                0,
                15
        );

        assertTrue(slots.isEmpty());
    }

    @Test
    void shouldRejectProfessionalFromAnotherTenant() {

        when(repository.professionalBelongsToTenant(
                tenantId,
                professionalId
        )).thenReturn(false);

        assertThrows(
                IllegalArgumentException.class,
                () -> useCase.execute(
                        tenantId,
                        professionalId,
                        date,
                        60,
                        0,
                        0,
                        15
                )
        );

        verify(repository, never()).hours(
                any(),
                any(),
                any()
        );
    }

    @Test
    void shouldRespectBufferAfter() {

        configureHours(
                LocalTime.of(9, 0),
                LocalTime.of(18, 0),
                LocalTime.of(10, 0),
                LocalTime.of(12, 0)
        );

        var slots = useCase.execute(
                tenantId,
                professionalId,
                date,
                60,
                0,
                15,
                30
        );

        assertEquals(2, slots.size());
    }

    @Test
    void shouldExcludeSlotsOccupiedByExistingBookings() {

        configureHours(
                LocalTime.of(9, 0),
                LocalTime.of(18, 0),
                LocalTime.of(10, 0),
                LocalTime.of(12, 0)
        );

        Instant occupiedStart = date
                .atTime(10, 30)
                .atZone(zone)
                .toInstant();

        Instant occupiedEnd = date
                .atTime(11, 30)
                .atZone(zone)
                .toInstant();

        when(bookingOccupancyPort.findOccupiedIntervals(
                eq(tenantId),
                eq(professionalId),
                any(Instant.class),
                any(Instant.class)
        )).thenReturn(List.of(
                new OccupiedInterval(
                        occupiedStart,
                        occupiedEnd
                )
        ));

        var slots = useCase.execute(
                tenantId,
                professionalId,
                date,
                60,
                0,
                0,
                30
        );

        assertTrue(slots.isEmpty());

        verify(bookingOccupancyPort).findOccupiedIntervals(
                eq(tenantId),
                eq(professionalId),
                any(Instant.class),
                any(Instant.class)
        );
    }

    @Test
    void shouldAlignServiceStartToSlotGridWithBufferBefore() {

        configureHours(
                LocalTime.of(8, 0),
                LocalTime.of(18, 0),
                LocalTime.of(8, 0),
                LocalTime.of(18, 0)
        );

        var slots = useCase.execute(
                tenantId,
                professionalId,
                date,
                60,
                10,
                15,
                15
        );

        assertFalse(slots.isEmpty());

        assertEquals(
                LocalTime.of(8, 15),
                slots.getFirst().start().toLocalTime()
        );

        assertEquals(
                LocalTime.of(9, 15),
                slots.getFirst().end().toLocalTime()
        );

        assertTrue(
                slots.stream().allMatch(slot ->
                        slot.start().getMinute() % 15 == 0
                )
        );
    }

    @Test
    void shouldAlignSlotsWhenWorkingHoursStartOutsideGrid() {

        configureHours(
                LocalTime.of(8, 5),
                LocalTime.of(18, 0),
                LocalTime.of(8, 5),
                LocalTime.of(18, 0)
        );

        var slots = useCase.execute(
                tenantId,
                professionalId,
                date,
                60,
                0,
                0,
                15
        );

        assertFalse(slots.isEmpty());

        assertEquals(
                LocalTime.of(8, 15),
                slots.getFirst().start().toLocalTime()
        );
    }

    @Test
    void shouldNotAllowBufferBeforeOutsideWorkingHours() {

        configureHours(
                LocalTime.of(8, 0),
                LocalTime.of(18, 0),
                LocalTime.of(9, 0),
                LocalTime.of(17, 0)
        );

        var slots = useCase.execute(
                tenantId,
                professionalId,
                date,
                60,
                20,
                0,
                15
        );

        assertFalse(slots.isEmpty());

        assertEquals(
                LocalTime.of(9, 30),
                slots.getFirst().start().toLocalTime()
        );

        assertTrue(
                slots.stream().noneMatch(slot ->
                        slot.start().toLocalTime().isBefore(
                                LocalTime.of(9, 20)
                        )
                )
        );
    }

    @Test
    void shouldNotAllowBufferAfterOutsideWorkingHours() {

        configureHours(
                LocalTime.of(8, 0),
                LocalTime.of(18, 0),
                LocalTime.of(9, 0),
                LocalTime.of(17, 0)
        );

        var slots = useCase.execute(
                tenantId,
                professionalId,
                date,
                60,
                0,
                20,
                15
        );

        assertFalse(slots.isEmpty());

        assertEquals(
                LocalTime.of(15, 30),
                slots.getLast().start().toLocalTime()
        );

        assertEquals(
                LocalTime.of(16, 30),
                slots.getLast().end().toLocalTime()
        );

        assertTrue(
                slots.stream().allMatch(slot ->
                        !slot.end()
                                .toLocalTime()
                                .plusMinutes(20)
                                .isAfter(LocalTime.of(17, 0))
                )
        );
    }

    @Test
    void shouldRejectConflictOnlyInBufferBefore() {

        configureHours(
                LocalTime.of(8, 0),
                LocalTime.of(18, 0),
                LocalTime.of(8, 0),
                LocalTime.of(18, 0)
        );

        configureOccupiedInterval(
                LocalTime.of(13, 0),
                LocalTime.of(14, 0)
        );

        var slots = useCase.execute(
                tenantId,
                professionalId,
                date,
                60,
                10,
                0,
                15
        );

        assertTrue(
                slots.stream().noneMatch(slot ->
                        slot.start().toLocalTime().equals(
                                LocalTime.of(14, 0)
                        )
                )
        );

        assertTrue(
                slots.stream().anyMatch(slot ->
                        slot.start().toLocalTime().equals(
                                LocalTime.of(14, 15)
                        )
                )
        );
    }

    @Test
    void shouldRejectConflictOnlyInBufferAfter() {

        configureHours(
                LocalTime.of(8, 0),
                LocalTime.of(18, 0),
                LocalTime.of(8, 0),
                LocalTime.of(18, 0)
        );

        configureOccupiedInterval(
                LocalTime.of(15, 0),
                LocalTime.of(16, 0)
        );

        var slots = useCase.execute(
                tenantId,
                professionalId,
                date,
                60,
                0,
                15,
                15
        );

        assertTrue(
                slots.stream().noneMatch(slot ->
                        slot.start().toLocalTime().equals(
                                LocalTime.of(14, 0)
                        )
                )
        );

        assertTrue(
                slots.stream().anyMatch(slot ->
                        slot.start().toLocalTime().equals(
                                LocalTime.of(13, 45)
                        )
                )
        );
    }

    @Test
    void shouldAllowAdjacentOccupiedIntervals() {

        configureHours(
                LocalTime.of(8, 0),
                LocalTime.of(18, 0),
                LocalTime.of(8, 0),
                LocalTime.of(18, 0)
        );

        configureOccupiedInterval(
                LocalTime.of(14, 0),
                LocalTime.of(15, 15)
        );

        var slots = useCase.execute(
                tenantId,
                professionalId,
                date,
                60,
                15,
                15,
                15
        );

        // Ocupação: 12:30 até 14:00.
        assertTrue(
                slots.stream().anyMatch(slot ->
                        slot.start().toLocalTime().equals(
                                LocalTime.of(12, 45)
                        )
                )
        );

        // Ocupação: 15:15 até 16:45.
        assertTrue(
                slots.stream().anyMatch(slot ->
                        slot.start().toLocalTime().equals(
                                LocalTime.of(15, 30)
                        )
                )
        );

        // Ocupação: 15:00 até 16:30.
        // Existe sobreposição de 15 minutos.
        assertTrue(
                slots.stream().noneMatch(slot ->
                        slot.start().toLocalTime().equals(
                                LocalTime.of(15, 15)
                        )
                )
        );
    }

    @Test
    void shouldRespectCompleteOccupiedIntervalWithBothBuffers() {

        configureHours(
                LocalTime.of(8, 0),
                LocalTime.of(18, 0),
                LocalTime.of(8, 0),
                LocalTime.of(18, 0)
        );

        configureOccupiedInterval(
                LocalTime.of(13, 50),
                LocalTime.of(15, 15)
        );

        var slots = useCase.execute(
                tenantId,
                professionalId,
                date,
                60,
                10,
                15,
                15
        );

        assertTrue(
                slots.stream().noneMatch(slot ->
                        slot.start().toLocalTime().equals(
                                LocalTime.of(15, 15)
                        )
                )
        );

        assertTrue(
                slots.stream().anyMatch(slot ->
                        slot.start().toLocalTime().equals(
                                LocalTime.of(15, 30)
                        )
                )
        );

        assertTrue(
                slots.stream().allMatch(slot -> {

                    Instant occupiedStart = slot.start()
                            .toInstant()
                            .minusSeconds(10 * 60L);

                    Instant occupiedEnd = slot.end()
                            .toInstant()
                            .plusSeconds(15 * 60L);

                    Instant existingStart = date
                            .atTime(13, 50)
                            .atZone(zone)
                            .toInstant();

                    Instant existingEnd = date
                            .atTime(15, 15)
                            .atZone(zone)
                            .toInstant();

                    return !occupiedStart.isBefore(existingEnd)
                            || !existingStart.isBefore(occupiedEnd);
                })
        );
    }

    @Test
    void shouldExcludeCurrentBookingWhenCalculatingRescheduleSlots() {

        configureHours(
                LocalTime.of(8, 0),
                LocalTime.of(18, 0),
                LocalTime.of(8, 0),
                LocalTime.of(18, 0)
        );

        UUID bookingId = UUID.randomUUID();

        when(
                bookingOccupancyPort.findOccupiedIntervalsExcluding(
                        eq(tenantId),
                        eq(professionalId),
                        any(Instant.class),
                        any(Instant.class),
                        eq(bookingId)
                )
        ).thenReturn(List.of());

        var slots = useCase.execute(
                tenantId,
                professionalId,
                date,
                60,
                10,
                15,
                15,
                bookingId
        );

        assertFalse(slots.isEmpty());

        assertTrue(
                slots.stream().anyMatch(slot ->
                        slot.start().toLocalTime().equals(
                                LocalTime.of(14, 0)
                        )
                )
        );

        verify(bookingOccupancyPort)
                .findOccupiedIntervalsExcluding(
                        eq(tenantId),
                        eq(professionalId),
                        any(Instant.class),
                        any(Instant.class),
                        eq(bookingId)
                );

        verify(bookingOccupancyPort, never())
                .findOccupiedIntervals(
                        any(),
                        any(),
                        any(),
                        any()
                );
    }

    @ParameterizedTest(
            name = "Duração={0}, anterior={1}, posterior={2}, step={3}"
    )
    @CsvSource({
            "-1, 0, 0, 15",
            "0, 0, 0, 15",
            "1, 0, 0, 15",
            "4, 0, 0, 15",
            "481, 0, 0, 15",
            "1440, 0, 0, 15",
            "60, -1, 0, 15",
            "60, 241, 0, 15",
            "60, 0, -1, 15",
            "60, 0, 241, 15",
            "60, 0, 0, -1",
            "60, 0, 0, 0",
            "60, 0, 0, 4",
            "60, 0, 0, 121"
    })
    void shouldRejectInvalidAvailabilityParameters(
            int durationMinutes,
            int bufferBeforeMinutes,
            int bufferAfterMinutes,
            int stepMinutes
    ) {

        assertThrows(
                IllegalArgumentException.class,
                () -> useCase.execute(
                        tenantId,
                        professionalId,
                        date,
                        durationMinutes,
                        bufferBeforeMinutes,
                        bufferAfterMinutes,
                        stepMinutes
                )
        );

        verifyNoInteractions(
                repository,
                timezonePort,
                bookingOccupancyPort
        );
    }

    @ParameterizedTest(
            name = "Escrita: duração={0}, anterior={1}, posterior={2}, step={3}"
    )
    @CsvSource({
            "4, 0, 0, 15",
            "481, 0, 0, 15",
            "60, -1, 0, 15",
            "60, 241, 0, 15",
            "60, 0, -1, 15",
            "60, 0, 241, 15",
            "60, 0, 0, 4",
            "60, 0, 0, 121"
    })
    void shouldRejectInvalidPhysicalAvailabilityParameters(
            int durationMinutes,
            int bufferBeforeMinutes,
            int bufferAfterMinutes,
            int stepMinutes
    ) {

        assertThrows(
                IllegalArgumentException.class,
                () -> useCase.executeForWrite(
                        tenantId,
                        professionalId,
                        date,
                        durationMinutes,
                        bufferBeforeMinutes,
                        bufferAfterMinutes,
                        stepMinutes,
                        null
                )
        );

        verifyNoInteractions(
                repository,
                timezonePort,
                bookingOccupancyPort
        );
    }

    @Test
    void shouldReturnSlotsForMinimumServiceDuration() {

        configureHours(
                LocalTime.of(9, 0),
                LocalTime.of(9, 15),
                LocalTime.of(9, 0),
                LocalTime.of(9, 15)
        );

        var slots = useCase.execute(
                tenantId,
                professionalId,
                date,
                5,
                0,
                0,
                5
        );

        assertEquals(3, slots.size());

        assertEquals(
                List.of(
                        LocalTime.of(9, 0),
                        LocalTime.of(9, 5),
                        LocalTime.of(9, 10)
                ),
                slots.stream()
                        .map(slot -> slot.start().toLocalTime())
                        .toList()
        );

        assertEquals(
                LocalTime.of(9, 15),
                slots.getLast().end().toLocalTime()
        );

        assertTrue(
                slots.stream().allMatch(slot ->
                        Duration.between(
                                slot.start().toInstant(),
                                slot.end().toInstant()
                        ).toMinutes() == 5
                )
        );
    }

    @Test
    void shouldReturnSlotForMaximumServiceDuration() {

        configureHours(
                LocalTime.of(8, 0),
                LocalTime.of(16, 0),
                LocalTime.of(8, 0),
                LocalTime.of(16, 0)
        );

        var slots = useCase.execute(
                tenantId,
                professionalId,
                date,
                480,
                0,
                0,
                15
        );

        assertEquals(1, slots.size());

        assertEquals(
                LocalTime.of(8, 0),
                slots.getFirst().start().toLocalTime()
        );

        assertEquals(
                LocalTime.of(16, 0),
                slots.getFirst().end().toLocalTime()
        );

        assertEquals(
                480L,
                Duration.between(
                        slots.getFirst().start().toInstant(),
                        slots.getFirst().end().toInstant()
                ).toMinutes()
        );
    }

    @Test
    void shouldReturnSlotsUsingMaximumSlotStep() {

        configureHours(
                LocalTime.of(8, 0),
                LocalTime.of(16, 0),
                LocalTime.of(8, 0),
                LocalTime.of(16, 0)
        );

        var slots = useCase.execute(
                tenantId,
                professionalId,
                date,
                60,
                0,
                0,
                120
        );

        assertEquals(4, slots.size());

        assertEquals(
                List.of(
                        LocalTime.of(8, 0),
                        LocalTime.of(10, 0),
                        LocalTime.of(12, 0),
                        LocalTime.of(14, 0)
                ),
                slots.stream()
                        .map(slot -> slot.start().toLocalTime())
                        .toList()
        );

        assertEquals(
                LocalTime.of(15, 0),
                slots.getLast().end().toLocalTime()
        );
    }

    @Test
    void shouldReturnSlotForMaximumCombinedOccupiedDuration() {

        configureHours(
                LocalTime.of(6, 0),
                LocalTime.of(22, 0),
                LocalTime.of(6, 0),
                LocalTime.of(22, 0)
        );

        var slots = useCase.execute(
                tenantId,
                professionalId,
                date,
                480,
                240,
                240,
                15
        );

        assertEquals(1, slots.size());

        var slot = slots.getFirst();

        assertEquals(
                LocalTime.of(10, 0),
                slot.start().toLocalTime()
        );

        assertEquals(
                LocalTime.of(18, 0),
                slot.end().toLocalTime()
        );

        assertEquals(
                LocalTime.of(6, 0),
                slot.start()
                        .minusMinutes(240)
                        .toLocalTime()
        );

        assertEquals(
                LocalTime.of(22, 0),
                slot.end()
                        .plusMinutes(240)
                        .toLocalTime()
        );

        assertEquals(
                960L,
                Duration.between(
                        slot.start().minusMinutes(240).toInstant(),
                        slot.end().plusMinutes(240).toInstant()
                ).toMinutes()
        );
    }

    @Test
    void shouldReturnEmptyWhenWorkingWindowIsOneMinuteTooShort() {

        configureHours(
                LocalTime.of(6, 0),
                LocalTime.of(21, 59),
                LocalTime.of(6, 0),
                LocalTime.of(21, 59)
        );

        var slots = useCase.execute(
                tenantId,
                professionalId,
                date,
                480,
                240,
                240,
                15
        );

        assertTrue(slots.isEmpty());
    }

    @Test
    void shouldRejectMaximumOccupationWhenProfessionalWindowIsTooShort() {

        configureHours(
                LocalTime.of(6, 0),
                LocalTime.of(22, 0),
                LocalTime.of(7, 0),
                LocalTime.of(22, 0)
        );

        var slots = useCase.execute(
                tenantId,
                professionalId,
                date,
                480,
                240,
                240,
                15
        );

        assertTrue(slots.isEmpty());
    }

    @Test
    void shouldReturnPhysicalSlotForMaximumCombinedOccupiedDuration() {

        configureHours(
                LocalTime.of(6, 0),
                LocalTime.of(22, 0),
                LocalTime.of(6, 0),
                LocalTime.of(22, 0)
        );

        var slots = useCase.executeForWrite(
                tenantId,
                professionalId,
                date,
                480,
                240,
                240,
                15,
                null
        );

        assertEquals(1, slots.size());

        assertEquals(
                LocalTime.of(10, 0),
                slots.getFirst().start().toLocalTime()
        );

        assertEquals(
                LocalTime.of(18, 0),
                slots.getFirst().end().toLocalTime()
        );

        verify(bookingOccupancyPort, times(1))
                .findPhysicalOccupiedIntervals(
                        eq(tenantId),
                        eq(professionalId),
                        any(Instant.class),
                        any(Instant.class),
                        isNull()
                );

        verifyNoMoreInteractions(bookingOccupancyPort);
    }

    @ParameterizedTest
    @CsvSource({
            "06:00, 06:01",
            "21:59, 22:00"
    })
    void shouldRejectMaximumOccupationWhenOnlyBufferConflicts(
            String conflictStart,
            String conflictEnd
    ) {

        configureHours(
                LocalTime.of(6, 0),
                LocalTime.of(22, 0),
                LocalTime.of(6, 0),
                LocalTime.of(22, 0)
        );

        Instant occupiedStart = date
                .atTime(LocalTime.parse(conflictStart))
                .atZone(zone)
                .toInstant();

        Instant occupiedEnd = date
                .atTime(LocalTime.parse(conflictEnd))
                .atZone(zone)
                .toInstant();

        when(bookingOccupancyPort.findPhysicalOccupiedIntervals(
                eq(tenantId),
                eq(professionalId),
                any(Instant.class),
                any(Instant.class),
                isNull()
        )).thenReturn(
                List.of(
                        new OccupiedInterval(
                                occupiedStart,
                                occupiedEnd
                        )
                )
        );

        var slots = useCase.executeForWrite(
                tenantId,
                professionalId,
                date,
                480,
                240,
                240,
                15,
                null
        );

        assertTrue(slots.isEmpty());
    }

    private void configureOccupiedInterval(
            LocalTime start,
            LocalTime end
    ) {

        Instant occupiedStart = date
                .atTime(start)
                .atZone(zone)
                .toInstant();

        Instant occupiedEnd = date
                .atTime(end)
                .atZone(zone)
                .toInstant();

        when(bookingOccupancyPort.findOccupiedIntervals(
                eq(tenantId),
                eq(professionalId),
                any(Instant.class),
                any(Instant.class)
        )).thenReturn(
                List.of(
                        new OccupiedInterval(
                                occupiedStart,
                                occupiedEnd
                        )
                )
        );
    }

    private void configureHours(
            LocalTime spaStart,
            LocalTime spaEnd,
            LocalTime professionalStart,
            LocalTime professionalEnd
    ) {

        when(repository.hours(
                tenantId,
                null,
                DayOfWeek.MONDAY
        )).thenReturn(List.of(
                new WeeklyHours(
                        UUID.randomUUID(),
                        tenantId,
                        null,
                        DayOfWeek.MONDAY,
                        spaStart,
                        spaEnd
                )
        ));

        when(repository.hours(
                tenantId,
                professionalId,
                DayOfWeek.MONDAY
        )).thenReturn(List.of(
                new WeeklyHours(
                        UUID.randomUUID(),
                        tenantId,
                        professionalId,
                        DayOfWeek.MONDAY,
                        professionalStart,
                        professionalEnd
                )
        ));
    }
}
