package com.spaflow.booking.application.usecase;

import com.spaflow.availability.application.port.out.TenantTimezonePort;
import com.spaflow.availability.application.usecase.FindAvailableSlotsUseCase;
import com.spaflow.availability.domain.model.AvailableSlot;
import com.spaflow.booking.application.port.out.BookingPolicyRepositoryPort;
import com.spaflow.booking.application.port.out.BookingRepositoryPort;
import com.spaflow.booking.application.service.BookingRescheduleService;
import com.spaflow.booking.domain.exception.BookingConflictException;
import com.spaflow.booking.domain.exception.BookingNotFoundException;
import com.spaflow.booking.domain.model.Booking;
import com.spaflow.booking.domain.model.BookingPolicy;
import com.spaflow.booking.domain.model.BookingStatus;
import com.spaflow.shared.application.port.out.ScheduleLockPort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class RescheduleBookingUseCaseTest {

    private static final long EXPECTED_SCHEDULE_REVISION = 3L;

    private static final ZoneId ZONE = ZoneId.of("America/Sao_Paulo");

    private static final String REASON = "Cliente solicitou reagendamento";

    @Mock
    private BookingRepositoryPort repository;

    @Mock
    private FindAvailableSlotsUseCase findAvailableSlots;

    @Mock
    private TenantTimezonePort timezonePort;

    @Mock
    private RecordBookingRescheduleHistoryUseCase historyUseCase;

    @Mock
    private ExpireProfessionalPendingBookingsUseCase expireProfessionalPendingBookings;

    @Mock
    private BookingPolicyRepositoryPort bookingPolicyRepository;

    @Mock
    private RecordBookingPolicyOverrideAuditUseCase overrideAuditUseCase;

    @Mock
    private ScheduleLockPort scheduleLock;

    private RescheduleBookingUseCase useCase;

    private final Clock clock = Clock.fixed(
            Instant.parse("2026-11-20T12:00:00Z"),
            ZoneId.of("UTC")
    );

    private final UUID tenantId = UUID.randomUUID();

    private final UUID bookingId = UUID.randomUUID();

    private final UUID changedBy = UUID.randomUUID();

    private final UUID professionalId = UUID.randomUUID();

    private final UUID serviceId = UUID.randomUUID();

    private final Instant requestedStart = Instant.parse("2026-11-23T18:00:00Z");

    private final Instant previousStart = Instant.parse("2026-11-23T13:00:00Z");

    private final Instant previousEnd = Instant.parse("2026-11-23T14:15:00Z");

    private final Instant newEnd = Instant.parse("2026-11-23T19:15:00Z");

    private final Instant previousUpdatedAt = Instant.parse("2026-11-19T12:00:00Z");

    private final LocalDate requestedDate = requestedStart.atZone(ZONE).toLocalDate();

    @BeforeEach
    void setUp() {

        BookingRescheduleService rescheduleService =
                new BookingRescheduleService(
                        repository,
                        findAvailableSlots,
                        timezonePort,
                        historyUseCase,
                        expireProfessionalPendingBookings
                );

        useCase = new RescheduleBookingUseCase(
                repository,
                bookingPolicyRepository,
                rescheduleService,
                overrideAuditUseCase,
                clock,
                scheduleLock
        );
    }

    // =========================================================
    // VALIDAÇÕES EXISTENTES
    // =========================================================

    @Test
    void shouldRejectRescheduleWhenSlotIsUnavailable() {

        prepareBooking();

        when(findAvailableSlots.executeForWrite(
                tenantId,
                professionalId,
                requestedDate,
                75,
                0,
                0,
                15,
                bookingId
        )).thenReturn(List.of());

        when(expireProfessionalPendingBookings.execute(
                tenantId,
                professionalId,
                requestedStart,
                newEnd
        )).thenReturn(0);

        BookingConflictException exception = assertThrows(
                BookingConflictException.class,
                this::executeReschedule
        );

        assertEquals(
                "O novo horário não está disponível.",
                exception.getMessage()
        );

        InOrder order = inOrder(
                scheduleLock,
                expireProfessionalPendingBookings,
                findAvailableSlots
        );

        order.verify(scheduleLock).acquire(tenantId);

        verifyExpirationInOrder(order);

        verifyAvailabilityInOrder(order);

        verifyExpirationInOrder(order);

        verifyAvailabilityInOrder(order);

        order.verifyNoMoreInteractions();

        verify(expireProfessionalPendingBookings, times(2))
                .execute(
                        tenantId,
                        professionalId,
                        requestedStart,
                        newEnd
                );

        verify(findAvailableSlots, times(2))
                .executeForWrite(
                        tenantId,
                        professionalId,
                        requestedDate,
                        75,
                        0,
                        0,
                        15,
                        bookingId
                );

        assertNoScheduleWritten();
    }

    @Test
    void shouldRejectWhenBookingDoesNotExist() {

        when(repository.findById(
                tenantId,
                bookingId
        )).thenReturn(Optional.empty());

        assertThrows(
                BookingNotFoundException.class,
                this::executeReschedule
        );

        verifyNoInteractions(
                findAvailableSlots,
                timezonePort,
                historyUseCase,
                expireProfessionalPendingBookings,
                overrideAuditUseCase
        );
    }

    @Test
    void shouldRejectReasonLongerThan500Characters() {

        String reason = "A".repeat(501);

        assertThrows(
                IllegalArgumentException.class,
                () -> useCase.execute(
                        tenantId,
                        bookingId,
                        requestedStart,
                        changedBy,
                        reason
                )
        );

        verifyNoInteractions(
                repository,
                findAvailableSlots,
                timezonePort,
                historyUseCase,
                expireProfessionalPendingBookings,
                overrideAuditUseCase
        );
    }

    @Test
    void shouldRejectConcurrentScheduleUpdate() {

        Booking current = prepareBooking();

        prepareScheduleUpdate(current);

        prepareAvailableSlot();

        stubScheduleUpdate(false);

        BookingConflictException exception = assertThrows(
                BookingConflictException.class,
                this::executeReschedule
        );

        assertTrue(
                exception.getMessage().contains(
                        "alterado por outra operação"
                )
        );

        verifyScheduleUpdate();

        verifyNoInteractions(
                historyUseCase,
                overrideAuditUseCase
        );
    }

    @Test
    void shouldPropagateExceptionWhenHistoryFails() {

        Booking current = prepareBooking();

        prepareScheduleUpdate(current);

        prepareHistory(current);

        prepareAvailableSlot();

        stubScheduleUpdate(true);

        doThrow(new IllegalStateException(
                "Falha simulada na auditoria"
        )).when(historyUseCase).execute(
                tenantId,
                bookingId,
                previousStart,
                previousEnd,
                requestedStart,
                newEnd,
                changedBy,
                REASON
        );

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                this::executeReschedule
        );

        assertEquals(
                "Falha simulada na auditoria",
                exception.getMessage()
        );

        verifyScheduleUpdate();

        verifyRescheduleHistory();

        verifyNoInteractions(overrideAuditUseCase);
    }

    @Test
    void shouldRescheduleAndRecordHistorySuccessfully() {

        Booking current = prepareBooking();

        prepareScheduleUpdate(current);

        prepareHistory(current);

        prepareAvailableSlot();

        stubScheduleUpdate(true);

        Booking result = executeReschedule();

        assertRescheduledBooking(result);

        InOrder order = inOrder(
                scheduleLock,
                expireProfessionalPendingBookings,
                findAvailableSlots,
                repository,
                historyUseCase
        );

        order.verify(scheduleLock).acquire(tenantId);

        verifyExpirationInOrder(order);

        verifyAvailabilityInOrder(order);

        verifyScheduleUpdateInOrder(order);

        verifyHistoryInOrder(order);

        verify(expireProfessionalPendingBookings, times(1))
                .execute(
                        tenantId,
                        professionalId,
                        requestedStart,
                        newEnd
                );

        verify(findAvailableSlots, times(1))
                .executeForWrite(
                        tenantId,
                        professionalId,
                        requestedDate,
                        75,
                        0,
                        0,
                        15,
                        bookingId
                );

        verifyScheduleUpdate();

        verifyRescheduleHistory();
    }

    // =========================================================
    // RECUPERAÇÃO DA FRONTEIRA DE EXPIRAÇÃO
    // =========================================================

    @Test
    void shouldRecoverRescheduleWhenPendingBookingExpiresAfterFirstCleanup() {

        Booking current = prepareBooking();

        prepareScheduleUpdate(current);

        prepareHistory(current);

        stubRecoveryExpiration();

        stubRecoveryAvailability();

        stubScheduleUpdate(true);

        Booking result = executeReschedule();

        assertRescheduledBooking(result);

        InOrder order = inOrder(
                scheduleLock,
                expireProfessionalPendingBookings,
                findAvailableSlots,
                repository,
                historyUseCase
        );

        order.verify(scheduleLock).acquire(tenantId);

        // Primeira expiração direcionada.
        verifyExpirationInOrder(order);

        // Primeira consulta: horário indisponível.
        verifyAvailabilityInOrder(order);

        // Segunda expiração: pendência expirada.
        verifyExpirationInOrder(order);

        // Segunda consulta: horário disponível.
        verifyAvailabilityInOrder(order);

        // Uma única atualização da agenda.
        verifyScheduleUpdateInOrder(order);

        // Um único histórico de reagendamento.
        verifyHistoryInOrder(order);

        order.verifyNoMoreInteractions();

        verifyRecoveryInvocationCounts();

        verifyScheduleUpdate();

        verifyRescheduleHistory();
    }

    @Test
    void shouldRejectRescheduleWhenConflictRemainsAfterSecondExpiration() {

        prepareBooking();

        stubRecoveryExpiration();

        when(findAvailableSlots.executeForWrite(
                tenantId,
                professionalId,
                requestedDate,
                75,
                0,
                0,
                15,
                bookingId
        )).thenReturn(List.of());

        BookingConflictException exception = assertThrows(
                BookingConflictException.class,
                this::executeReschedule
        );

        assertEquals(
                "O novo horário não está disponível.",
                exception.getMessage()
        );

        InOrder order = inOrder(
                expireProfessionalPendingBookings,
                findAvailableSlots
        );

        verifyExpirationInOrder(order);

        verifyAvailabilityInOrder(order);

        verifyExpirationInOrder(order);

        verifyAvailabilityInOrder(order);

        order.verifyNoMoreInteractions();

        verifyRecoveryInvocationCounts();

        assertNoScheduleWritten();
    }

    @Test
    void shouldNotRetryScheduleUpdateWhenPersistenceFailsAfterRecovery() {

        Booking current = prepareBooking();

        prepareScheduleUpdate(current);

        stubRecoveryExpiration();

        stubRecoveryAvailability();

        when(repository.updateScheduleIfCurrent(
                tenantId,
                bookingId,
                BookingStatus.PENDING_CONFIRMATION,
                previousStart,
                previousUpdatedAt,
                EXPECTED_SCHEDULE_REVISION,
                requestedStart,
                newEnd,
                requestedStart,
                newEnd,
                clock.instant()
        )).thenThrow(new BookingConflictException(
                "Conflito durante a atualização da agenda."
        ));

        BookingConflictException exception = assertThrows(
                BookingConflictException.class,
                this::executeReschedule
        );

        assertEquals(
                "Conflito durante a atualização da agenda.",
                exception.getMessage()
        );

        verifyRecoveryInvocationCounts();

        verifyScheduleUpdate();

        verifyNoInteractions(
                historyUseCase,
                overrideAuditUseCase
        );
    }

    @Test
    void shouldNotExecuteSecondCleanupWhenFirstCleanupReleasesDestination() {

        Booking current = prepareBooking();

        prepareScheduleUpdate(current);

        prepareHistory(current);

        when(expireProfessionalPendingBookings.execute(
                tenantId,
                professionalId,
                requestedStart,
                newEnd
        )).thenReturn(1);

        prepareAvailableSlot();

        stubScheduleUpdate(true);

        Booking result = executeReschedule();

        assertRescheduledBooking(result);

        verify(expireProfessionalPendingBookings, times(1))
                .execute(
                        tenantId,
                        professionalId,
                        requestedStart,
                        newEnd
                );

        verify(findAvailableSlots, times(1))
                .executeForWrite(
                        tenantId,
                        professionalId,
                        requestedDate,
                        75,
                        0,
                        0,
                        15,
                        bookingId
                );

        verifyScheduleUpdate();

        verifyRescheduleHistory();
    }

    // =========================================================
    // PREPARAÇÃO DOS CENÁRIOS
    // =========================================================

    private Booking executeReschedule() {

        return useCase.execute(
                tenantId,
                bookingId,
                requestedStart,
                changedBy,
                REASON
        );
    }

    private Booking prepareBooking() {

        Booking current = mock(Booking.class);

        Booking updated = mock(Booking.class);

        when(repository.findById(
                tenantId,
                bookingId
        )).thenReturn(Optional.of(current));

        when(bookingPolicyRepository.findByTenantId(
                tenantId
        )).thenReturn(
                Optional.of(BookingPolicy.defaults())
        );

        when(current.start())
                .thenReturn(previousStart);

        when(current.reschedule(
                requestedStart,
                clock.instant()
        )).thenReturn(updated);

        when(current.professionalId())
                .thenReturn(professionalId);

        when(current.serviceId())
                .thenReturn(serviceId);

        when(repository.isOperationallyEligible(
                tenantId,
                professionalId,
                serviceId
        )).thenReturn(true);

        when(current.durationMinutesSnapshot())
                .thenReturn(75);

        when(timezonePort.timezone(tenantId))
                .thenReturn(ZONE);

        when(updated.occupiedStart())
                .thenReturn(requestedStart);

        when(updated.occupiedEnd())
                .thenReturn(newEnd);

        return current;
    }

    private void prepareScheduleUpdate(Booking current) {

        Booking updated = current.reschedule(
                requestedStart,
                clock.instant()
        );

        when(current.status())
                .thenReturn(
                        BookingStatus.PENDING_CONFIRMATION
                );

        when(current.updatedAt())
                .thenReturn(previousUpdatedAt);

        when(current.scheduleRevision())
                .thenReturn(EXPECTED_SCHEDULE_REVISION);

        when(updated.start())
                .thenReturn(requestedStart);

        when(updated.end())
                .thenReturn(newEnd);
    }

    private void prepareHistory(Booking current) {

        when(current.end())
                .thenReturn(previousEnd);
    }

    private AvailableSlot availableSlot() {

        return new AvailableSlot(
                requestedStart.atZone(ZONE)
                        .toOffsetDateTime(),
                newEnd.atZone(ZONE)
                        .toOffsetDateTime()
        );
    }

    private void prepareAvailableSlot() {

        when(findAvailableSlots.executeForWrite(
                tenantId,
                professionalId,
                requestedDate,
                75,
                0,
                0,
                15,
                bookingId
        )).thenReturn(
                List.of(availableSlot())
        );
    }

    private void stubRecoveryExpiration() {

        when(expireProfessionalPendingBookings.execute(
                tenantId,
                professionalId,
                requestedStart,
                newEnd
        )).thenReturn(0, 1);
    }

    private void stubRecoveryAvailability() {

        when(findAvailableSlots.executeForWrite(
                tenantId,
                professionalId,
                requestedDate,
                75,
                0,
                0,
                15,
                bookingId
        ))
                .thenReturn(List.of())
                .thenReturn(List.of(availableSlot()));
    }

    private void stubScheduleUpdate(boolean result) {

        when(repository.updateScheduleIfCurrent(
                tenantId,
                bookingId,
                BookingStatus.PENDING_CONFIRMATION,
                previousStart,
                previousUpdatedAt,
                EXPECTED_SCHEDULE_REVISION,
                requestedStart,
                newEnd,
                requestedStart,
                newEnd,
                clock.instant()
        )).thenReturn(result);
    }

    // =========================================================
    // VERIFICAÇÕES
    // =========================================================

    private void assertRescheduledBooking(Booking result) {

        assertNotNull(result);

        assertEquals(
                requestedStart,
                result.start()
        );

        assertEquals(
                newEnd,
                result.end()
        );

        assertEquals(
                requestedStart,
                result.occupiedStart()
        );

        assertEquals(
                newEnd,
                result.occupiedEnd()
        );
    }

    private void verifyExpirationInOrder(InOrder order) {

        order.verify(
                expireProfessionalPendingBookings,
                calls(1)
        ).execute(
                tenantId,
                professionalId,
                requestedStart,
                newEnd
        );
    }

    private void verifyAvailabilityInOrder(InOrder order) {

        order.verify(
                findAvailableSlots,
                calls(1)
        ).executeForWrite(
                tenantId,
                professionalId,
                requestedDate,
                75,
                0,
                0,
                15,
                bookingId
        );
    }

    private void verifyScheduleUpdateInOrder(InOrder order) {

        order.verify(repository)
                .updateScheduleIfCurrent(
                        tenantId,
                        bookingId,
                        BookingStatus.PENDING_CONFIRMATION,
                        previousStart,
                        previousUpdatedAt,
                        EXPECTED_SCHEDULE_REVISION,
                        requestedStart,
                        newEnd,
                        requestedStart,
                        newEnd,
                        clock.instant()
                );
    }

    private void verifyHistoryInOrder(InOrder order) {

        order.verify(historyUseCase).execute(
                tenantId,
                bookingId,
                previousStart,
                previousEnd,
                requestedStart,
                newEnd,
                changedBy,
                REASON
        );
    }

    private void verifyScheduleUpdate() {

        verify(repository, times(1))
                .updateScheduleIfCurrent(
                        tenantId,
                        bookingId,
                        BookingStatus.PENDING_CONFIRMATION,
                        previousStart,
                        previousUpdatedAt,
                        EXPECTED_SCHEDULE_REVISION,
                        requestedStart,
                        newEnd,
                        requestedStart,
                        newEnd,
                        clock.instant()
                );
    }

    private void verifyRescheduleHistory() {

        verify(historyUseCase, times(1)).execute(
                tenantId,
                bookingId,
                previousStart,
                previousEnd,
                requestedStart,
                newEnd,
                changedBy,
                REASON
        );
    }

    private void verifyRecoveryInvocationCounts() {

        verify(expireProfessionalPendingBookings, times(2))
                .execute(
                        tenantId,
                        professionalId,
                        requestedStart,
                        newEnd
                );

        verify(findAvailableSlots, times(2))
                .executeForWrite(
                        tenantId,
                        professionalId,
                        requestedDate,
                        75,
                        0,
                        0,
                        15,
                        bookingId
                );
    }

    private void assertNoScheduleWritten() {

        verify(repository, never())
                .updateScheduleIfCurrent(
                        any(),
                        any(),
                        any(),
                        any(),
                        any(),
                        anyLong(),
                        any(),
                        any(),
                        any(),
                        any(),
                        any()
                );

        verifyNoInteractions(
                historyUseCase,
                overrideAuditUseCase
        );
    }
}
