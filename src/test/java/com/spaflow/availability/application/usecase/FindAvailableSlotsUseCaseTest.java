package com.spaflow.availability.application.usecase;

import com.spaflow.availability.application.port.out.AvailabilityRepositoryPort;
import com.spaflow.availability.application.port.out.BookingOccupancyPort;
import com.spaflow.availability.application.port.out.TenantTimezonePort;
import com.spaflow.availability.domain.model.OccupiedInterval;
import com.spaflow.availability.domain.model.WeeklyHours;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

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

    private final ZoneId zone =
            ZoneId.of("America/Sao_Paulo");

    private final LocalDate date =
            LocalDate.of(2026, 11, 23);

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
