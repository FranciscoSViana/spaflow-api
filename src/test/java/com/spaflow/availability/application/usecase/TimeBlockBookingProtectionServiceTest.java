package com.spaflow.availability.application.usecase;

import com.spaflow.availability.application.port.out.ProtectedBookingQueryPort;
import com.spaflow.availability.domain.exception.TimeBlockBookingConflictException;
import com.spaflow.availability.domain.model.ProtectedBooking;
import com.spaflow.availability.domain.model.TimeBlock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TimeBlockBookingProtectionServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-27T12:00:00Z");

    private static final Instant START = NOW.plusSeconds(3600);

    private static final Instant END = START.plusSeconds(3600);

    @Mock
    private ProtectedBookingQueryPort bookings;

    private TimeBlockBookingProtectionService service;

    private UUID tenantId;

    private UUID professionalId;

    @BeforeEach
    void setUp() {

        tenantId = UUID.randomUUID();

        professionalId = UUID.randomUUID();

        Clock clock = Clock.fixed(
                NOW,
                ZoneOffset.UTC
        );

        service = new TimeBlockBookingProtectionService(
                bookings,
                clock
        );
    }

    @Test
    void shouldAllowBlockWithoutConflicts() {

        TimeBlock block = createBlock(professionalId);

        when(bookings.findConflictingBookings(
                tenantId,
                professionalId,
                START,
                END,
                NOW
        )).thenReturn(List.of());

        assertThatCode(() ->
                service.validateCreation(block)
        ).doesNotThrowAnyException();

        verify(bookings).findConflictingBookings(
                tenantId,
                professionalId,
                START,
                END,
                NOW
        );
    }

    @Test
    void shouldRejectProfessionalBlockWithBooking() {

        TimeBlock block = createBlock(professionalId);

        ProtectedBooking booking = createBooking(
                tenantId,
                professionalId
        );

        when(bookings.findConflictingBookings(
                tenantId,
                professionalId,
                START,
                END,
                NOW
        )).thenReturn(List.of(booking));

        assertThatThrownBy(() ->
                service.validateCreation(block)
        ).isInstanceOfSatisfying(
                TimeBlockBookingConflictException.class,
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
    void shouldRejectSpaBlockWithMultipleBookings() {

        TimeBlock block = createBlock(null);

        ProtectedBooking first = createBooking(
                tenantId,
                professionalId
        );

        ProtectedBooking second = createBooking(
                tenantId,
                UUID.randomUUID()
        );

        when(bookings.findConflictingBookings(
                tenantId,
                null,
                START,
                END,
                NOW
        )).thenReturn(List.of(first, second));

        assertThatThrownBy(() ->
                service.validateCreation(block)
        ).isInstanceOfSatisfying(
                TimeBlockBookingConflictException.class,
                exception -> assertThat(
                        exception.getAffectedBookingIds()
                ).containsExactly(
                        first.bookingId(),
                        second.bookingId()
                )
        );
    }

    @Test
    void shouldRejectInconsistentTenantScope() {

        TimeBlock block = createBlock(professionalId);

        ProtectedBooking booking = createBooking(
                UUID.randomUUID(),
                professionalId
        );

        when(bookings.findConflictingBookings(
                tenantId,
                professionalId,
                START,
                END,
                NOW
        )).thenReturn(List.of(booking));

        assertThatThrownBy(() ->
                service.validateCreation(block)
        ).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void shouldRejectInconsistentProfessionalScope() {

        TimeBlock block = createBlock(professionalId);

        ProtectedBooking booking = createBooking(
                tenantId,
                UUID.randomUUID()
        );

        when(bookings.findConflictingBookings(
                tenantId,
                professionalId,
                START,
                END,
                NOW
        )).thenReturn(List.of(booking));

        assertThatThrownBy(() ->
                service.validateCreation(block)
        ).isInstanceOf(IllegalStateException.class);
    }

    private TimeBlock createBlock(
            UUID professionalId
    ) {

        return new TimeBlock(
                UUID.randomUUID(),
                tenantId,
                professionalId,
                START,
                END,
                "Manutenção"
        );
    }

    private ProtectedBooking createBooking(
            UUID tenantId,
            UUID professionalId
    ) {

        return new ProtectedBooking(
                UUID.randomUUID(),
                tenantId,
                professionalId,
                START,
                END
        );
    }
}
