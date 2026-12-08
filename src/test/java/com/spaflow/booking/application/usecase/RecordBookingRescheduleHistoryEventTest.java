package com.spaflow.booking.application.usecase;

import com.spaflow.booking.application.port.out.BookingRescheduleHistoryRepositoryPort;
import com.spaflow.booking.domain.event.BookingRescheduledEvent;
import com.spaflow.booking.domain.model.BookingActor;
import com.spaflow.booking.domain.model.BookingRescheduleHistory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class RecordBookingRescheduleHistoryEventTest {

    private static final Instant NOW =
            Instant.parse("2026-12-07T15:00:00Z");

    private static final UUID TENANT_ID =
            UUID.randomUUID();

    private static final UUID BOOKING_ID =
            UUID.randomUUID();

    private static final UUID ACTOR_ID =
            UUID.randomUUID();

    private static final Instant OLD_START =
            NOW.plusSeconds(3600);

    private static final Instant OLD_END =
            OLD_START.plusSeconds(3600);

    private static final Instant NEW_START =
            OLD_START.plusSeconds(7200);

    private static final Instant NEW_END =
            NEW_START.plusSeconds(3600);

    private BookingRescheduleHistoryRepositoryPort repository;

    private ApplicationEventPublisher publisher;

    private RecordBookingRescheduleHistoryUseCase useCase;

    @BeforeEach
    void setUp() {

        repository = mock(
                BookingRescheduleHistoryRepositoryPort.class
        );

        publisher = mock(
                ApplicationEventPublisher.class
        );

        useCase =
                new RecordBookingRescheduleHistoryUseCase(
                        repository,
                        Clock.fixed(NOW, ZoneOffset.UTC),
                        publisher
                );
    }

    @Test
    void shouldPublishAfterPersistingHistory() {

        executeReschedule();

        var order = inOrder(repository, publisher);

        order.verify(repository).save(
                any(BookingRescheduleHistory.class)
        );

        order.verify(publisher).publishEvent(
                expectedEvent()
        );
    }

    @Test
    void shouldPublishOnlyOnceForLegacyEntryPoint() {

        useCase.execute(
                TENANT_ID,
                BOOKING_ID,
                OLD_START,
                OLD_END,
                NEW_START,
                NEW_END,
                ACTOR_ID,
                "Reagendamento administrativo"
        );

        verify(publisher, times(1))
                .publishEvent(expectedEvent());
    }

    @Test
    void shouldPublishForCustomerReschedule() {

        useCase.executeWithActor(
                TENANT_ID,
                BOOKING_ID,
                OLD_START,
                OLD_END,
                NEW_START,
                NEW_END,
                BookingActor.customer(ACTOR_ID),
                "Reagendamento pelo cliente"
        );

        verify(publisher)
                .publishEvent(expectedEvent());
    }

    @Test
    void shouldNotPublishWhenHistoryPersistenceFails() {

        doThrow(
                new IllegalStateException(
                        "Persistence failure"
                )
        ).when(repository).save(
                any(BookingRescheduleHistory.class)
        );

        assertThatThrownBy(
                this::executeReschedule
        ).isInstanceOf(
                IllegalStateException.class
        );

        verifyNoInteractions(publisher);
    }

    @Test
    void shouldPropagateEventPublicationFailure() {

        doThrow(
                new IllegalStateException(
                        "Event publication failed"
                )
        ).when(publisher).publishEvent(
                expectedEvent()
        );

        assertThatThrownBy(
                this::executeReschedule
        ).isInstanceOf(
                IllegalStateException.class
        );
    }

    private void executeReschedule() {

        useCase.executeWithActor(
                TENANT_ID,
                BOOKING_ID,
                OLD_START,
                OLD_END,
                NEW_START,
                NEW_END,
                BookingActor.admin(ACTOR_ID),
                "Reagendamento administrativo"
        );
    }

    private BookingRescheduledEvent expectedEvent() {

        return new BookingRescheduledEvent(
                TENANT_ID,
                BOOKING_ID,
                OLD_START,
                OLD_END,
                NEW_START,
                NEW_END,
                NOW
        );
    }
}
