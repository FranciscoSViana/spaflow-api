package com.spaflow.booking.application.usecase;

import com.spaflow.availability.application.port.out.TenantTimezonePort;
import com.spaflow.availability.application.usecase.FindAvailableSlotsUseCase;
import com.spaflow.availability.domain.model.AvailableSlot;
import com.spaflow.booking.application.port.out.BookingPolicyRepositoryPort;
import com.spaflow.booking.application.port.out.BookingRepositoryPort;
import com.spaflow.booking.application.port.out.ServiceSnapshot;
import com.spaflow.booking.domain.exception.BookingConflictException;
import com.spaflow.booking.domain.model.Booking;
import com.spaflow.booking.domain.model.BookingStatus;
import com.spaflow.shared.application.port.out.ScheduleLockPort;
import com.spaflow.tenant.application.port.out.TenantSettingsRepositoryPort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.*;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CreateBookingUseCaseTest {

    private static final Instant NOW = Instant.parse("2026-11-22T12:00:00Z");
    private static final Instant START = Instant.parse("2026-11-25T14:00:00Z");

    @Mock
    private TenantSettingsRepositoryPort tenantSettingsRepository;

    @Mock
    private BookingRepositoryPort repository;

    @Mock
    private FindAvailableSlotsUseCase findAvailableSlots;

    @Mock
    private TenantTimezonePort timezonePort;

    @Mock
    private RecordBookingStatusHistoryUseCase historyUseCase;

    @Mock
    private ExpireProfessionalPendingBookingsUseCase expireProfessionalPendingBookings;

    @Mock
    private BookingPolicyRepositoryPort bookingPolicyRepository;

    @Mock
    private RecordBookingPolicyOverrideAuditUseCase overrideAuditUseCase;

    @Mock
    private ScheduleLockPort scheduleLock;

    private final UUID tenantId = UUID.randomUUID();
    private final UUID customerId = UUID.randomUUID();
    private final UUID professionalId = UUID.randomUUID();
    private final UUID serviceId = UUID.randomUUID();
    private final UUID changedBy = UUID.randomUUID();

    private CreateBookingUseCase useCase;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        useCase = new CreateBookingUseCase(
                tenantSettingsRepository,
                repository,
                findAvailableSlots,
                timezonePort,
                clock,
                historyUseCase,
                expireProfessionalPendingBookings,
                bookingPolicyRepository,
                overrideAuditUseCase,
                scheduleLock
        );
    }

    private Booking create(Instant start) {
        return useCase.execute(tenantId, customerId, professionalId, serviceId,
                start, "Mensagem de teste", changedBy);
    }

    private void validDependencies() {
        when(repository.customerExists(tenantId, customerId)).thenReturn(true);
        when(repository.findServiceSnapshot(tenantId, professionalId, serviceId))
                .thenReturn(Optional.of(new ServiceSnapshot(serviceId, "Massagem", 60, 10, 5,
                        new BigDecimal("150.00"))));
        when(timezonePort.timezone(tenantId)).thenReturn(ZoneId.of("America/Sao_Paulo"));
        when(findAvailableSlots.execute(eq(tenantId), eq(professionalId), any(LocalDate.class),
                eq(60), eq(10), eq(5), eq(15)))
                .thenReturn(List.of(new AvailableSlot(
                        OffsetDateTime.ofInstant(START, ZoneOffset.ofHours(-3)),
                        OffsetDateTime.ofInstant(START.plusSeconds(3600), ZoneOffset.ofHours(-3)))));
    }

    @Test
    void shouldRejectPastOrCurrentStart() {
        assertThrows(IllegalArgumentException.class, () -> create(NOW));
        assertThrows(IllegalArgumentException.class, () -> create(NOW.minusSeconds(60)));
        verifyNoInteractions(repository, findAvailableSlots, expireProfessionalPendingBookings);
    }

    @Test
    void shouldRejectMissingCustomer() {
        when(repository.customerExists(tenantId, customerId)).thenReturn(false);
        assertThrows(IllegalArgumentException.class, () -> create(START));
        verify(repository, never()).save(any());
    }

    @Test
    void shouldRejectUnavailableService() {
        when(repository.customerExists(tenantId, customerId)).thenReturn(true);
        when(repository.findServiceSnapshot(tenantId, professionalId, serviceId))
                .thenReturn(Optional.empty());
        assertThrows(IllegalArgumentException.class, () -> create(START));
        verify(repository, never()).save(any());
    }

    @Test
    void shouldRejectInvalidDuration() {
        when(repository.customerExists(tenantId, customerId)).thenReturn(true);
        when(repository.findServiceSnapshot(tenantId, professionalId, serviceId))
                .thenReturn(Optional.of(new ServiceSnapshot(serviceId, "Massagem", 481, 0, 0,
                        BigDecimal.TEN)));
        assertThrows(IllegalArgumentException.class, () -> create(START));
        verifyNoInteractions(expireProfessionalPendingBookings, findAvailableSlots);
    }

    @Test
    void shouldRejectNegativeBuffers() {
        when(repository.customerExists(tenantId, customerId)).thenReturn(true);
        when(repository.findServiceSnapshot(tenantId, professionalId, serviceId))
                .thenReturn(Optional.of(new ServiceSnapshot(serviceId, "Massagem", 60, -1, 0,
                        BigDecimal.TEN)));
        assertThrows(IllegalArgumentException.class, () -> create(START));
        verifyNoInteractions(expireProfessionalPendingBookings, findAvailableSlots);
    }

    @Test
    void shouldRejectUnavailableSlotAfterExpirationAttempt() {

        when(repository.customerExists(
                tenantId, customerId
        )).thenReturn(true);

        when(repository.findServiceSnapshot(
                tenantId, professionalId, serviceId
        )).thenReturn(Optional.of(
                new ServiceSnapshot(
                        serviceId,
                        "Massagem",
                        60,
                        10,
                        5,
                        new BigDecimal("150.00")
                )
        ));

        when(timezonePort.timezone(tenantId))
                .thenReturn(ZoneId.of("America/Sao_Paulo"));

        when(findAvailableSlots.execute(
                eq(tenantId),
                eq(professionalId),
                any(LocalDate.class),
                eq(60),
                eq(10),
                eq(5),
                eq(15)
        )).thenReturn(List.of());

        assertThrows(
                BookingConflictException.class,
                () -> create(START)
        );

        InOrder order = inOrder(
                expireProfessionalPendingBookings,
                findAvailableSlots
        );

        order.verify(expireProfessionalPendingBookings).execute(
                tenantId,
                professionalId,
                START.minusSeconds(600),
                START.plusSeconds(3900)
        );

        order.verify(findAvailableSlots).execute(
                eq(tenantId),
                eq(professionalId),
                any(LocalDate.class),
                eq(60),
                eq(10),
                eq(5),
                eq(15)
        );

        verify(repository, never()).save(any());
        verifyNoInteractions(historyUseCase);
    }

    @Test
    void shouldExpireBeforeCheckingAvailabilityAndSaveWithDefaultTtl() {
        validDependencies();
        when(tenantSettingsRepository.findByTenantId(tenantId)).thenReturn(Optional.empty());
        when(repository.save(any(Booking.class))).thenAnswer(invocation -> invocation.getArgument(0));

        Booking booking = create(START);

        assertEquals(BookingStatus.PENDING_CONFIRMATION, booking.status());
        assertEquals(START, booking.start());
        assertEquals(START.plusSeconds(3600), booking.end());
        assertEquals(START.minusSeconds(600), booking.occupiedStart());
        assertEquals(START.plusSeconds(3900), booking.occupiedEnd());
        assertEquals(NOW.plusSeconds(1800), booking.expiresAt());
        assertEquals(new BigDecimal("150.00"), booking.priceSnapshot());

        InOrder order = inOrder(expireProfessionalPendingBookings, findAvailableSlots,
                repository, historyUseCase);
        order.verify(expireProfessionalPendingBookings).execute(
                tenantId, professionalId, START.minusSeconds(600), START.plusSeconds(3900));
        order.verify(findAvailableSlots).execute(eq(tenantId), eq(professionalId),
                any(LocalDate.class), eq(60), eq(10), eq(5), eq(15));
        order.verify(repository).save(any(Booking.class));
        order.verify(historyUseCase).execute(eq(tenantId), eq(booking.id()),
                isNull(), eq(BookingStatus.PENDING_CONFIRMATION), eq(changedBy), isNull());
    }

    @Test
    void shouldNotWriteCreationHistoryWhenSaveFails() {
        validDependencies();
        when(tenantSettingsRepository.findByTenantId(tenantId)).thenReturn(Optional.empty());
        when(repository.save(any(Booking.class))).thenThrow(new BookingConflictException("Conflito"));
        assertThrows(BookingConflictException.class, () -> create(START));
        verifyNoInteractions(historyUseCase);
    }
}
