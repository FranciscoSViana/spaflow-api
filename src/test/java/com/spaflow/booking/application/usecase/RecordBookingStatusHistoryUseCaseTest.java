package com.spaflow.booking.application.usecase;

import com.spaflow.booking.application.port.out.BookingHistoryRepositoryPort;
import com.spaflow.booking.domain.event.BookingStatusChangedEvent;
import com.spaflow.booking.domain.model.BookingActor;
import com.spaflow.booking.domain.model.BookingActorType;
import com.spaflow.booking.domain.model.BookingStatus;
import com.spaflow.booking.domain.model.BookingStatusHistory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class RecordBookingStatusHistoryUseCaseTest {

    private static final Instant DATABASE_TIME =
            Instant.parse("2026-12-07T15:00:00.123456Z");

    private static final Instant JVM_TIME =
            DATABASE_TIME.plusSeconds(300);

    @Mock
    private BookingHistoryRepositoryPort repository;

    @Mock
    private Clock clock;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    private RecordBookingStatusHistoryUseCase useCase;

    private UUID tenantId;

    private UUID bookingId;

    @BeforeEach
    void setUp() {

        tenantId = UUID.randomUUID();

        bookingId = UUID.randomUUID();

        useCase = new RecordBookingStatusHistoryUseCase(
                repository,
                clock,
                eventPublisher
        );
    }

    @Test
    void shouldPreserveExplicitTransitionTimestamp() {

        useCase.execute(
                tenantId,
                bookingId,
                BookingStatus.PENDING_CONFIRMATION,
                BookingStatus.EXPIRED,
                null,
                "Expiração automática.",
                DATABASE_TIME
        );

        BookingStatusHistory history = captureHistory();

        assertEquals(DATABASE_TIME, history.changedAt());

        assertEquals(tenantId, history.tenantId());

        assertEquals(bookingId, history.bookingId());

        assertEquals(
                BookingStatus.PENDING_CONFIRMATION,
                history.previousStatus()
        );

        assertEquals(
                BookingStatus.EXPIRED,
                history.newStatus()
        );

        verifyNoInteractions(clock);
    }

    @Test
    void shouldPreserveMicrosecondPrecision() {

        useCase.execute(
                tenantId,
                bookingId,
                BookingStatus.PENDING_CONFIRMATION,
                BookingStatus.EXPIRED,
                null,
                null,
                DATABASE_TIME
        );

        BookingStatusHistory history = captureHistory();

        assertEquals(
                123456000,
                history.changedAt().getNano()
        );

        assertEquals(
                DATABASE_TIME,
                history.changedAt()
        );

        verifyNoInteractions(clock);
    }

    @Test
    void shouldPreserveAdministrativeActor() {

        UUID userId = UUID.randomUUID();

        useCase.execute(
                tenantId,
                bookingId,
                BookingStatus.PENDING_CONFIRMATION,
                BookingStatus.CONFIRMED,
                userId,
                "Confirmação administrativa.",
                DATABASE_TIME
        );

        BookingStatusHistory history = captureHistory();

        assertEquals(
                userId,
                history.changedBy()
        );

        assertEquals(
                BookingActorType.ADMIN_USER,
                history.actorType()
        );

        assertNull(history.actorCustomerId());

        assertEquals(
                DATABASE_TIME,
                history.changedAt()
        );

        verifyNoInteractions(clock);
    }

    @Test
    void shouldPreservePublicCustomerActor() {

        UUID customerId = UUID.randomUUID();

        useCase.executeWithActor(
                tenantId,
                bookingId,
                BookingStatus.CONFIRMED,
                BookingStatus.CANCELLED,
                BookingActor.customer(customerId),
                "Cancelamento público.",
                DATABASE_TIME
        );

        BookingStatusHistory history = captureHistory();

        assertEquals(
                BookingActorType.PUBLIC_CUSTOMER,
                history.actorType()
        );

        assertEquals(
                customerId,
                history.actorCustomerId()
        );

        assertNull(history.changedBy());

        assertEquals(
                DATABASE_TIME,
                history.changedAt()
        );

        verifyNoInteractions(clock);
    }

    @Test
    void shouldPreserveSystemActor() {

        useCase.executeWithActor(
                tenantId,
                bookingId,
                BookingStatus.PENDING_CONFIRMATION,
                BookingStatus.EXPIRED,
                BookingActor.system(),
                "Expiração automática.",
                DATABASE_TIME
        );

        BookingStatusHistory history = captureHistory();

        assertEquals(
                BookingActorType.SYSTEM,
                history.actorType()
        );

        assertNull(history.changedBy());

        assertNull(history.actorCustomerId());

        assertEquals(
                DATABASE_TIME,
                history.changedAt()
        );

        verifyNoInteractions(clock);
    }

    @Test
    void shouldMaintainLegacyMethodCompatibility() {

        when(clock.instant())
                .thenReturn(JVM_TIME);

        useCase.execute(
                tenantId,
                bookingId,
                BookingStatus.PENDING_CONFIRMATION,
                BookingStatus.EXPIRED,
                null,
                "Expiração automática."
        );

        BookingStatusHistory history = captureHistory();

        assertEquals(
                JVM_TIME,
                history.changedAt()
        );

        verify(clock).instant();
    }

    @Test
    void shouldMaintainLegacyActorMethodCompatibility() {

        UUID customerId = UUID.randomUUID();

        when(clock.instant())
                .thenReturn(JVM_TIME);

        useCase.executeWithActor(
                tenantId,
                bookingId,
                BookingStatus.CONFIRMED,
                BookingStatus.CANCELLED,
                BookingActor.customer(customerId),
                "Cancelamento público."
        );

        BookingStatusHistory history = captureHistory();

        assertEquals(
                JVM_TIME,
                history.changedAt()
        );

        assertEquals(
                customerId,
                history.actorCustomerId()
        );

        verify(clock).instant();
    }

    @Test
    void shouldRejectNullTransitionTimestamp() {

        assertThrows(
                NullPointerException.class,
                () -> useCase.execute(
                        tenantId,
                        bookingId,
                        BookingStatus.PENDING_CONFIRMATION,
                        BookingStatus.EXPIRED,
                        null,
                        null,
                        null
                )
        );

        verifyNoInteractions(
                repository,
                clock,
                eventPublisher
        );
    }

    @Test
    void shouldRejectNullActorTransitionTimestamp() {

        assertThrows(
                NullPointerException.class,
                () -> useCase.executeWithActor(
                        tenantId,
                        bookingId,
                        BookingStatus.CONFIRMED,
                        BookingStatus.CANCELLED,
                        BookingActor.customer(
                                UUID.randomUUID()
                        ),
                        null,
                        null
                )
        );

        verifyNoInteractions(
                repository,
                clock,
                eventPublisher
        );
    }

    @Test
    void shouldRejectNullActor() {

        assertThrows(
                NullPointerException.class,
                () -> useCase.executeWithActor(
                        tenantId,
                        bookingId,
                        BookingStatus.CONFIRMED,
                        BookingStatus.CANCELLED,
                        null,
                        null,
                        DATABASE_TIME
                )
        );

        verifyNoInteractions(
                repository,
                clock,
                eventPublisher
        );
    }

    @Test
    void shouldPropagatePersistenceFailure() {

        IllegalStateException failure =
                new IllegalStateException(
                        "Falha ao persistir histórico."
                );

        doThrow(failure)
                .when(repository)
                .save(any(BookingStatusHistory.class));

        IllegalStateException exception =
                assertThrows(
                        IllegalStateException.class,
                        () -> useCase.execute(
                                tenantId,
                                bookingId,
                                BookingStatus.PENDING_CONFIRMATION,
                                BookingStatus.EXPIRED,
                                null,
                                null,
                                DATABASE_TIME
                        )
                );

        assertSame(
                failure,
                exception
        );

        verifyNoInteractions(
                clock,
                eventPublisher
        );
    }

    @Test
    void shouldPreserveLegacyUnspecifiedActorWithExplicitTimestamp() {

        useCase.execute(
                tenantId,
                bookingId,
                BookingStatus.PENDING_CONFIRMATION,
                BookingStatus.EXPIRED,
                null,
                "Operação legada.",
                DATABASE_TIME
        );

        BookingStatusHistory history = captureHistory();

        assertEquals(
                BookingActorType.LEGACY_UNSPECIFIED,
                history.actorType()
        );

        assertNull(history.changedBy());

        assertNull(history.actorCustomerId());

        assertEquals(
                DATABASE_TIME,
                history.changedAt()
        );

        verifyNoInteractions(clock);
    }

    @Test
    void shouldPreserveLegacyUnspecifiedActorWithJvmClock() {

        when(clock.instant())
                .thenReturn(JVM_TIME);

        useCase.execute(
                tenantId,
                bookingId,
                BookingStatus.PENDING_CONFIRMATION,
                BookingStatus.EXPIRED,
                null,
                "Operação legada."
        );

        BookingStatusHistory history = captureHistory();

        assertEquals(
                BookingActorType.LEGACY_UNSPECIFIED,
                history.actorType()
        );

        assertNull(history.changedBy());

        assertNull(history.actorCustomerId());

        assertEquals(
                JVM_TIME,
                history.changedAt()
        );

        verify(clock).instant();
    }

    // =====================================================
    // F4.3.A - Publicação dos eventos de agendamento
    // =====================================================

    @Test
    void shouldPublishCreationEventAfterPersistingHistory() {

        useCase.execute(
                tenantId,
                bookingId,
                null,
                BookingStatus.PENDING_CONFIRMATION,
                null,
                "Criação do agendamento.",
                DATABASE_TIME
        );

        BookingStatusChangedEvent expected =
                new BookingStatusChangedEvent(
                        tenantId,
                        bookingId,
                        null,
                        BookingStatus.PENDING_CONFIRMATION,
                        DATABASE_TIME
                );

        var order = inOrder(
                repository,
                eventPublisher
        );

        order.verify(repository)
                .save(any(BookingStatusHistory.class));

        order.verify(eventPublisher)
                .publishEvent(expected);

        verifyNoMoreInteractions(eventPublisher);

        verifyNoInteractions(clock);
    }

    @Test
    void shouldPublishConfirmationEventWithExplicitTimestamp() {

        UUID userId = UUID.randomUUID();

        useCase.executeWithActor(
                tenantId,
                bookingId,
                BookingStatus.PENDING_CONFIRMATION,
                BookingStatus.CONFIRMED,
                BookingActor.admin(userId),
                "Confirmação administrativa.",
                DATABASE_TIME
        );

        verify(eventPublisher).publishEvent(
                new BookingStatusChangedEvent(
                        tenantId,
                        bookingId,
                        BookingStatus.PENDING_CONFIRMATION,
                        BookingStatus.CONFIRMED,
                        DATABASE_TIME
                )
        );

        verifyNoMoreInteractions(eventPublisher);

        verifyNoInteractions(clock);
    }

    @Test
    void shouldPublishPublicCancellationEventOnlyOnce() {

        UUID customerId = UUID.randomUUID();

        when(clock.instant())
                .thenReturn(JVM_TIME);

        useCase.executeWithActor(
                tenantId,
                bookingId,
                BookingStatus.CONFIRMED,
                BookingStatus.CANCELLED,
                BookingActor.customer(customerId),
                "Cancelamento público."
        );

        verify(eventPublisher, times(1))
                .publishEvent(
                        new BookingStatusChangedEvent(
                                tenantId,
                                bookingId,
                                BookingStatus.CONFIRMED,
                                BookingStatus.CANCELLED,
                                JVM_TIME
                        )
                );

        verifyNoMoreInteractions(eventPublisher);

        verify(clock, times(1)).instant();
    }

    @Test
    void shouldPublishLegacyTransitionOnlyOnce() {

        when(clock.instant())
                .thenReturn(JVM_TIME);

        useCase.execute(
                tenantId,
                bookingId,
                BookingStatus.PENDING_CONFIRMATION,
                BookingStatus.CONFIRMED,
                UUID.randomUUID(),
                "Confirmação administrativa."
        );

        verify(eventPublisher, times(1))
                .publishEvent(
                        new BookingStatusChangedEvent(
                                tenantId,
                                bookingId,
                                BookingStatus.PENDING_CONFIRMATION,
                                BookingStatus.CONFIRMED,
                                JVM_TIME
                        )
                );

        verifyNoMoreInteractions(eventPublisher);

        verify(clock, times(1)).instant();
    }

    @Test
    void shouldPropagateEventPublicationFailure() {

        BookingStatusChangedEvent expected =
                new BookingStatusChangedEvent(
                        tenantId,
                        bookingId,
                        BookingStatus.PENDING_CONFIRMATION,
                        BookingStatus.CONFIRMED,
                        DATABASE_TIME
                );

        IllegalStateException failure =
                new IllegalStateException(
                        "Falha ao publicar evento."
                );

        doThrow(failure)
                .when(eventPublisher)
                .publishEvent(expected);

        IllegalStateException exception =
                assertThrows(
                        IllegalStateException.class,
                        () -> useCase.execute(
                                tenantId,
                                bookingId,
                                BookingStatus.PENDING_CONFIRMATION,
                                BookingStatus.CONFIRMED,
                                UUID.randomUUID(),
                                "Confirmação administrativa.",
                                DATABASE_TIME
                        )
                );

        assertSame(
                failure,
                exception
        );

        var order = inOrder(
                repository,
                eventPublisher
        );

        order.verify(repository)
                .save(any(BookingStatusHistory.class));

        order.verify(eventPublisher)
                .publishEvent(expected);

        verifyNoInteractions(clock);
    }

    private BookingStatusHistory captureHistory() {

        ArgumentCaptor<BookingStatusHistory> captor =
                ArgumentCaptor.forClass(
                        BookingStatusHistory.class
                );

        verify(repository)
                .save(captor.capture());

        return captor.getValue();
    }
}
