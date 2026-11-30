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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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

    private static final Instant OCCUPIED_START = START.minusSeconds(600);

    private static final Instant OCCUPIED_END = START.plusSeconds(3900);

    private static final ZoneId ZONE = ZoneId.of("America/Sao_Paulo");

    private static final LocalDate LOCAL_DATE = START.atZone(ZONE).toLocalDate();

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

    // =========================================================
    // VALIDAÇÕES INICIAIS
    // =========================================================

    @Test
    void shouldRejectPastOrCurrentStart() {

        assertThrows(
                IllegalArgumentException.class,
                () -> create(NOW)
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> create(NOW.minusSeconds(60))
        );

        verifyNoInteractions(
                repository,
                findAvailableSlots,
                expireProfessionalPendingBookings
        );
    }

    @Test
    void shouldRejectMissingCustomer() {

        when(repository.customerExists(
                tenantId,
                customerId
        )).thenReturn(false);

        assertThrows(
                IllegalArgumentException.class,
                () -> create(START)
        );

        verify(repository, never()).save(any());

        verifyNoInteractions(
                findAvailableSlots,
                expireProfessionalPendingBookings,
                historyUseCase,
                overrideAuditUseCase
        );
    }

    @Test
    void shouldRejectUnavailableService() {

        when(repository.customerExists(
                tenantId,
                customerId
        )).thenReturn(true);

        when(repository.findServiceSnapshot(
                tenantId,
                professionalId,
                serviceId
        )).thenReturn(Optional.empty());

        assertThrows(
                IllegalArgumentException.class,
                () -> create(START)
        );

        verify(repository, never()).save(any());

        verifyNoInteractions(
                findAvailableSlots,
                expireProfessionalPendingBookings,
                historyUseCase,
                overrideAuditUseCase
        );
    }

    @Test
    void shouldRejectInvalidDuration() {

        when(repository.customerExists(
                tenantId,
                customerId
        )).thenReturn(true);

        when(repository.findServiceSnapshot(
                tenantId,
                professionalId,
                serviceId
        )).thenReturn(Optional.of(
                new ServiceSnapshot(
                        serviceId,
                        "Massagem",
                        481,
                        0,
                        0,
                        BigDecimal.TEN
                )
        ));

        assertThrows(
                IllegalArgumentException.class,
                () -> create(START)
        );

        verifyNoInteractions(
                expireProfessionalPendingBookings,
                findAvailableSlots
        );

        verify(repository, never()).save(any());
    }

    @Test
    void shouldRejectNegativeBuffers() {

        when(repository.customerExists(
                tenantId,
                customerId
        )).thenReturn(true);

        when(repository.findServiceSnapshot(
                tenantId,
                professionalId,
                serviceId
        )).thenReturn(Optional.of(
                new ServiceSnapshot(
                        serviceId,
                        "Massagem",
                        60,
                        -1,
                        0,
                        BigDecimal.TEN
                )
        ));

        assertThrows(
                IllegalArgumentException.class,
                () -> create(START)
        );

        verifyNoInteractions(
                expireProfessionalPendingBookings,
                findAvailableSlots
        );

        verify(repository, never()).save(any());
    }

    // =========================================================
    // DISPONIBILIDADE E FLUXO NORMAL
    // =========================================================

    @Test
    void shouldRejectUnavailableSlotAfterExpirationAttempt() {

        stubValidDependencies();

        when(findAvailableSlots.executeForWrite(
                tenantId,
                professionalId,
                LOCAL_DATE,
                60,
                10,
                5,
                15,
                null
        )).thenReturn(List.of());

        when(expireProfessionalPendingBookings.execute(
                tenantId,
                professionalId,
                OCCUPIED_START,
                OCCUPIED_END
        )).thenReturn(0);

        BookingConflictException exception = assertThrows(
                BookingConflictException.class,
                () -> create(START)
        );

        assertEquals(
                "O horário solicitado não está disponível.",
                exception.getMessage()
        );

        InOrder order = inOrder(
                scheduleLock,
                expireProfessionalPendingBookings,
                findAvailableSlots
        );

        order.verify(scheduleLock).acquire(tenantId);

        verifyExpirationInOrder(order);

        verifyPhysicalAvailabilityInOrder(order);

        verifyExpirationInOrder(order);

        verifyPhysicalAvailabilityInOrder(order);

        order.verifyNoMoreInteractions();

        verify(expireProfessionalPendingBookings, times(2))
                .execute(
                        tenantId,
                        professionalId,
                        OCCUPIED_START,
                        OCCUPIED_END
                );

        verify(findAvailableSlots, times(2))
                .executeForWrite(
                        tenantId,
                        professionalId,
                        LOCAL_DATE,
                        60,
                        10,
                        5,
                        15,
                        null
                );

        assertNoBookingWritten();
    }

    @Test
    void shouldExpireBeforeCheckingAvailabilityAndSaveWithDefaultTtl() {

        stubValidDependencies();

        stubAvailableSlot();

        stubSuccessfulPersistence();

        Booking booking = create(START);

        assertCreatedBooking(booking);

        InOrder order = inOrder(
                scheduleLock,
                expireProfessionalPendingBookings,
                findAvailableSlots,
                repository,
                historyUseCase
        );

        order.verify(scheduleLock).acquire(tenantId);

        verifyExpirationInOrder(order);

        verifyPhysicalAvailabilityInOrder(order);

        order.verify(repository)
                .save(any(Booking.class));

        verifyCreationHistoryInOrder(order, booking);

        verify(expireProfessionalPendingBookings, times(1))
                .execute(
                        tenantId,
                        professionalId,
                        OCCUPIED_START,
                        OCCUPIED_END
                );

        verify(findAvailableSlots, times(1))
                .executeForWrite(
                        tenantId,
                        professionalId,
                        LOCAL_DATE,
                        60,
                        10,
                        5,
                        15,
                        null
                );

        verify(repository, times(1))
                .save(any(Booking.class));
    }

    @Test
    void shouldNotWriteCreationHistoryWhenSaveFails() {

        stubValidDependencies();

        stubAvailableSlot();

        when(tenantSettingsRepository.findByTenantId(
                tenantId
        )).thenReturn(Optional.empty());

        when(repository.save(any(Booking.class)))
                .thenThrow(
                        new BookingConflictException("Conflito")
                );

        assertThrows(
                BookingConflictException.class,
                () -> create(START)
        );

        verify(repository, times(1))
                .save(any(Booking.class));

        verifyNoInteractions(
                historyUseCase,
                overrideAuditUseCase
        );
    }

    // =========================================================
    // RECUPERAÇÃO DA FRONTEIRA DE EXPIRAÇÃO
    // =========================================================

    @Test
    void shouldRecoverSlotWhenPendingBookingExpiresAfterFirstCleanup() {

        stubValidDependencies();

        when(expireProfessionalPendingBookings.execute(
                tenantId,
                professionalId,
                OCCUPIED_START,
                OCCUPIED_END
        )).thenReturn(0, 1);

        when(findAvailableSlots.executeForWrite(
                tenantId,
                professionalId,
                LOCAL_DATE,
                60,
                10,
                5,
                15,
                null
        ))
                .thenReturn(List.of())
                .thenReturn(List.of(availableSlot()));

        stubSuccessfulPersistence();

        Booking booking = create(START);

        assertCreatedBooking(booking);

        InOrder order = inOrder(
                scheduleLock,
                expireProfessionalPendingBookings,
                findAvailableSlots,
                repository,
                historyUseCase
        );

        order.verify(scheduleLock).acquire(tenantId);

        // Primeira expiração: nenhuma reserva vencida.
        verifyExpirationInOrder(order);

        // Primeira consulta: horário fisicamente ocupado.
        verifyPhysicalAvailabilityInOrder(order);

        // Segunda expiração: reserva anterior expirada.
        verifyExpirationInOrder(order);

        // Segunda consulta: horário liberado.
        verifyPhysicalAvailabilityInOrder(order);

        order.verify(repository)
                .save(any(Booking.class));

        verifyCreationHistoryInOrder(order, booking);

        order.verifyNoMoreInteractions();

        verifyRecoveryInvocationCounts();

        verify(repository, times(1))
                .save(any(Booking.class));

        verify(historyUseCase, times(1)).execute(
                eq(tenantId),
                eq(booking.id()),
                isNull(),
                eq(BookingStatus.PENDING_CONFIRMATION),
                eq(changedBy),
                isNull()
        );
    }

    @Test
    void shouldRejectSlotWhenConflictRemainsAfterSecondExpiration() {

        stubValidDependencies();

        when(expireProfessionalPendingBookings.execute(
                tenantId,
                professionalId,
                OCCUPIED_START,
                OCCUPIED_END
        )).thenReturn(0, 1);

        when(findAvailableSlots.executeForWrite(
                tenantId,
                professionalId,
                LOCAL_DATE,
                60,
                10,
                5,
                15,
                null
        )).thenReturn(List.of());

        BookingConflictException exception = assertThrows(
                BookingConflictException.class,
                () -> create(START)
        );

        assertEquals(
                "O horário solicitado não está disponível.",
                exception.getMessage()
        );

        InOrder order = inOrder(
                expireProfessionalPendingBookings,
                findAvailableSlots
        );

        verifyExpirationInOrder(order);

        verifyPhysicalAvailabilityInOrder(order);

        verifyExpirationInOrder(order);

        verifyPhysicalAvailabilityInOrder(order);

        order.verifyNoMoreInteractions();

        verifyRecoveryInvocationCounts();

        assertNoBookingWritten();
    }

    @Test
    void shouldNotRetryPersistenceWhenSaveFailsAfterRecovery() {

        stubValidDependencies();

        when(expireProfessionalPendingBookings.execute(
                tenantId,
                professionalId,
                OCCUPIED_START,
                OCCUPIED_END
        )).thenReturn(0, 1);

        when(findAvailableSlots.executeForWrite(
                tenantId,
                professionalId,
                LOCAL_DATE,
                60,
                10,
                5,
                15,
                null
        ))
                .thenReturn(List.of())
                .thenReturn(List.of(availableSlot()));

        when(tenantSettingsRepository.findByTenantId(
                tenantId
        )).thenReturn(Optional.empty());

        when(repository.save(any(Booking.class)))
                .thenThrow(new BookingConflictException(
                        "Conflito durante a persistência."
                ));

        BookingConflictException exception = assertThrows(
                BookingConflictException.class,
                () -> create(START)
        );

        assertEquals(
                "Conflito durante a persistência.",
                exception.getMessage()
        );

        verifyRecoveryInvocationCounts();

        verify(repository, times(1))
                .save(any(Booking.class));

        verifyNoInteractions(
                historyUseCase,
                overrideAuditUseCase
        );
    }

    @Test
    void shouldNotExecuteSecondCleanupWhenFirstCleanupReleasesSlot() {

        stubValidDependencies();

        when(expireProfessionalPendingBookings.execute(
                tenantId,
                professionalId,
                OCCUPIED_START,
                OCCUPIED_END
        )).thenReturn(1);

        stubAvailableSlot();

        stubSuccessfulPersistence();

        Booking booking = create(START);

        assertCreatedBooking(booking);

        verify(expireProfessionalPendingBookings, times(1))
                .execute(
                        tenantId,
                        professionalId,
                        OCCUPIED_START,
                        OCCUPIED_END
                );

        verify(findAvailableSlots, times(1))
                .executeForWrite(
                        tenantId,
                        professionalId,
                        LOCAL_DATE,
                        60,
                        10,
                        5,
                        15,
                        null
                );

        verify(repository, times(1))
                .save(any(Booking.class));

        verify(historyUseCase, times(1)).execute(
                eq(tenantId),
                eq(booking.id()),
                isNull(),
                eq(BookingStatus.PENDING_CONFIRMATION),
                eq(changedBy),
                isNull()
        );
    }

    @ParameterizedTest(
            name = "Rejeitar duração={0}, buffer anterior={1}, buffer posterior={2}"
    )
    @CsvSource({
            "-1, 0, 0",
            "0, 0, 0",
            "1, 0, 0",
            "4, 0, 0",
            "481, 0, 0",
            "1440, 0, 0",
            "60, -1, 0",
            "60, 241, 0",
            "60, 0, -1",
            "60, 0, 241",
            "60, 241, 241",
            "481, 241, 241"
    })
    void shouldRejectInvalidServiceSnapshotBeforeScheduleOperations(
            int durationMinutes,
            int bufferBeforeMinutes,
            int bufferAfterMinutes
    ) {

        when(repository.customerExists(
                tenantId,
                customerId
        )).thenReturn(true);

        when(repository.findServiceSnapshot(
                tenantId,
                professionalId,
                serviceId
        )).thenReturn(
                Optional.of(
                        new ServiceSnapshot(
                                serviceId,
                                "Massagem",
                                durationMinutes,
                                bufferBeforeMinutes,
                                bufferAfterMinutes,
                                new BigDecimal("150.00")
                        )
                )
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> create(START)
        );

        verify(repository, never()).save(any());

        verifyNoInteractions(
                expireProfessionalPendingBookings,
                findAvailableSlots,
                tenantSettingsRepository,
                historyUseCase,
                overrideAuditUseCase
        );
    }

    @ParameterizedTest(
            name = "Aceitar duração={0}, buffer anterior={1}, buffer posterior={2}"
    )
    @CsvSource({
            "5, 0, 0",
            "480, 0, 0",
            "60, 240, 0",
            "60, 0, 240",
            "60, 240, 240",
            "5, 240, 240",
            "480, 240, 240",
            "480, 240, 0",
            "480, 0, 240"
    })
    void shouldCreateBookingWithValidDurationBoundaries(
            int durationMinutes,
            int bufferBeforeMinutes,
            int bufferAfterMinutes
    ) {

        Instant expectedEnd = START.plusSeconds(
                durationMinutes * 60L
        );

        Instant expectedOccupiedStart = START.minusSeconds(
                bufferBeforeMinutes * 60L
        );

        Instant expectedOccupiedEnd = expectedEnd.plusSeconds(
                bufferAfterMinutes * 60L
        );

        when(repository.customerExists(
                tenantId,
                customerId
        )).thenReturn(true);

        when(repository.findServiceSnapshot(
                tenantId,
                professionalId,
                serviceId
        )).thenReturn(
                Optional.of(
                        new ServiceSnapshot(
                                serviceId,
                                "Massagem",
                                durationMinutes,
                                bufferBeforeMinutes,
                                bufferAfterMinutes,
                                new BigDecimal("150.00")
                        )
                )
        );

        when(timezonePort.timezone(
                tenantId
        )).thenReturn(ZONE);

        when(findAvailableSlots.executeForWrite(
                tenantId,
                professionalId,
                LOCAL_DATE,
                durationMinutes,
                bufferBeforeMinutes,
                bufferAfterMinutes,
                15,
                null
        )).thenReturn(
                List.of(
                        new AvailableSlot(
                                START.atZone(ZONE).toOffsetDateTime(),
                                expectedEnd.atZone(ZONE).toOffsetDateTime()
                        )
                )
        );

        when(tenantSettingsRepository.findByTenantId(
                tenantId
        )).thenReturn(Optional.empty());

        when(repository.save(
                any(Booking.class)
        )).thenAnswer(
                invocation -> invocation.getArgument(0)
        );

        Booking booking = create(START);

        assertEquals(
                BookingStatus.PENDING_CONFIRMATION,
                booking.status()
        );

        assertEquals(tenantId, booking.tenantId());
        assertEquals(customerId, booking.customerId());
        assertEquals(professionalId, booking.professionalId());
        assertEquals(serviceId, booking.serviceId());

        assertEquals(START, booking.start());
        assertEquals(expectedEnd, booking.end());

        assertEquals(
                expectedOccupiedStart,
                booking.occupiedStart()
        );

        assertEquals(
                expectedOccupiedEnd,
                booking.occupiedEnd()
        );

        assertEquals(
                durationMinutes,
                booking.durationMinutesSnapshot()
        );

        assertEquals(
                bufferBeforeMinutes,
                booking.bufferBeforeMinutesSnapshot()
        );

        assertEquals(
                bufferAfterMinutes,
                booking.bufferAfterMinutesSnapshot()
        );

        assertEquals(
                new BigDecimal("150.00"),
                booking.priceSnapshot()
        );

        assertEquals(
                NOW.plusSeconds(1800),
                booking.expiresAt()
        );

        assertEquals(
                0L,
                booking.scheduleRevision()
        );

        InOrder order = inOrder(
                scheduleLock,
                expireProfessionalPendingBookings,
                findAvailableSlots,
                repository,
                historyUseCase
        );

        order.verify(scheduleLock).acquire(tenantId);

        order.verify(expireProfessionalPendingBookings)
                .execute(
                        tenantId,
                        professionalId,
                        expectedOccupiedStart,
                        expectedOccupiedEnd
                );

        order.verify(findAvailableSlots)
                .executeForWrite(
                        tenantId,
                        professionalId,
                        LOCAL_DATE,
                        durationMinutes,
                        bufferBeforeMinutes,
                        bufferAfterMinutes,
                        15,
                        null
                );

        order.verify(repository).save(any(Booking.class));

        order.verify(historyUseCase).execute(
                tenantId,
                booking.id(),
                null,
                BookingStatus.PENDING_CONFIRMATION,
                changedBy,
                null
        );

        verify(repository, times(1))
                .save(any(Booking.class));

        verify(expireProfessionalPendingBookings, times(1))
                .execute(
                        tenantId,
                        professionalId,
                        expectedOccupiedStart,
                        expectedOccupiedEnd
                );

        verify(findAvailableSlots, times(1))
                .executeForWrite(
                        tenantId,
                        professionalId,
                        LOCAL_DATE,
                        durationMinutes,
                        bufferBeforeMinutes,
                        bufferAfterMinutes,
                        15,
                        null
                );
    }

    // =========================================================
    // HELPERS
    // =========================================================

    private Booking create(Instant start) {

        return useCase.execute(
                tenantId,
                customerId,
                professionalId,
                serviceId,
                start,
                "Mensagem de teste",
                changedBy
        );
    }

    private void stubValidDependencies() {

        when(repository.customerExists(
                tenantId,
                customerId
        )).thenReturn(true);

        when(repository.findServiceSnapshot(
                tenantId,
                professionalId,
                serviceId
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
                .thenReturn(ZONE);
    }

    private AvailableSlot availableSlot() {

        return new AvailableSlot(
                START.atZone(ZONE).toOffsetDateTime(),
                START.plusSeconds(3600)
                        .atZone(ZONE)
                        .toOffsetDateTime()
        );
    }

    private void stubAvailableSlot() {

        when(findAvailableSlots.executeForWrite(
                tenantId,
                professionalId,
                LOCAL_DATE,
                60,
                10,
                5,
                15,
                null
        )).thenReturn(
                List.of(availableSlot())
        );
    }

    private void stubSuccessfulPersistence() {

        when(tenantSettingsRepository.findByTenantId(
                tenantId
        )).thenReturn(Optional.empty());

        when(repository.save(any(Booking.class)))
                .thenAnswer(
                        invocation -> invocation.getArgument(0)
                );
    }

    private void assertCreatedBooking(Booking booking) {

        assertEquals(
                tenantId,
                booking.tenantId()
        );

        assertEquals(
                customerId,
                booking.customerId()
        );

        assertEquals(
                professionalId,
                booking.professionalId()
        );

        assertEquals(
                serviceId,
                booking.serviceId()
        );

        assertEquals(
                BookingStatus.PENDING_CONFIRMATION,
                booking.status()
        );

        assertEquals(
                START,
                booking.start()
        );

        assertEquals(
                START.plusSeconds(3600),
                booking.end()
        );

        assertEquals(
                OCCUPIED_START,
                booking.occupiedStart()
        );

        assertEquals(
                OCCUPIED_END,
                booking.occupiedEnd()
        );

        assertEquals(
                NOW.plusSeconds(1800),
                booking.expiresAt()
        );

        assertEquals(
                "Massagem",
                booking.serviceNameSnapshot()
        );

        assertEquals(
                60,
                booking.durationMinutesSnapshot()
        );

        assertEquals(
                10,
                booking.bufferBeforeMinutesSnapshot()
        );

        assertEquals(
                5,
                booking.bufferAfterMinutesSnapshot()
        );

        assertEquals(
                new BigDecimal("150.00"),
                booking.priceSnapshot()
        );
    }

    private void verifyExpirationInOrder(InOrder order) {

        order.verify(
                expireProfessionalPendingBookings,
                calls(1)
        ).execute(
                tenantId,
                professionalId,
                OCCUPIED_START,
                OCCUPIED_END
        );
    }

    private void verifyPhysicalAvailabilityInOrder(
            InOrder order
    ) {

        order.verify(
                findAvailableSlots,
                calls(1)
        ).executeForWrite(
                tenantId,
                professionalId,
                LOCAL_DATE,
                60,
                10,
                5,
                15,
                null
        );
    }

    private void verifyCreationHistoryInOrder(
            InOrder order,
            Booking booking
    ) {

        order.verify(historyUseCase).execute(
                eq(tenantId),
                eq(booking.id()),
                isNull(),
                eq(BookingStatus.PENDING_CONFIRMATION),
                eq(changedBy),
                isNull()
        );
    }

    private void verifyRecoveryInvocationCounts() {

        verify(expireProfessionalPendingBookings, times(2))
                .execute(
                        tenantId,
                        professionalId,
                        OCCUPIED_START,
                        OCCUPIED_END
                );

        verify(findAvailableSlots, times(2))
                .executeForWrite(
                        tenantId,
                        professionalId,
                        LOCAL_DATE,
                        60,
                        10,
                        5,
                        15,
                        null
                );
    }

    private void assertNoBookingWritten() {

        verify(repository, never())
                .save(any(Booking.class));

        verifyNoInteractions(
                tenantSettingsRepository,
                historyUseCase,
                overrideAuditUseCase
        );
    }
}
