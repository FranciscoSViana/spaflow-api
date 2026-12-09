package com.spaflow.availability.application.usecase;

import com.spaflow.availability.application.port.out.TimeBlockManagementRepositoryPort;
import com.spaflow.availability.domain.exception.TimeBlockBookingConflictException;
import com.spaflow.availability.domain.exception.TimeBlockMutationConflictException;
import com.spaflow.availability.domain.exception.TimeBlockNotFoundException;
import com.spaflow.availability.domain.model.TimeBlock;
import com.spaflow.shared.application.port.out.ScheduleLockPort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.spaflow.availability.domain.exception.TimeBlockMutationConflictException.Reason.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class TimeBlockManagementServiceTest {

    private static final Instant NOW =
            Instant.parse("2030-01-10T12:00:00Z");

    @Mock
    private TimeBlockManagementRepositoryPort repository;

    @Mock
    private ScheduleLockPort scheduleLock;

    @Mock
    private TimeBlockBookingProtectionService protection;

    private TimeBlockManagementService service;

    private UUID tenantId;
    private UUID blockId;
    private UUID professionalId;
    private UUID actorId;

    private TimeBlock current;

    @BeforeEach
    void setUp() {

        tenantId = UUID.randomUUID();
        blockId = UUID.randomUUID();
        professionalId = UUID.randomUUID();
        actorId = UUID.randomUUID();

        current = new TimeBlock(
                blockId,
                tenantId,
                professionalId,
                NOW.plusSeconds(7200),
                NOW.plusSeconds(10800),
                "Folga"
        );

        service = new TimeBlockManagementService(
                repository,
                scheduleLock,
                protection,
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }

    @Test
    void shouldFindBlockWithinTenant() {

        when(repository.findById(tenantId, blockId))
                .thenReturn(Optional.of(current));

        assertThat(service.find(tenantId, blockId))
                .isEqualTo(current);
    }

    @Test
    void shouldRejectUnknownBlock() {

        when(repository.findById(tenantId, blockId))
                .thenReturn(Optional.empty());

        assertThatThrownBy(
                () -> service.find(tenantId, blockId)
        ).isInstanceOf(TimeBlockNotFoundException.class);
    }

    @Test
    void shouldUpdatePreservingIdentityAndScope() {

        stubCurrent(current);

        Instant start = NOW.plusSeconds(14400);
        Instant end = NOW.plusSeconds(18000);

        TimeBlock expected = new TimeBlock(
                blockId,
                tenantId,
                professionalId,
                start,
                end,
                "Novo período"
        );

        when(repository.update(expected))
                .thenReturn(true);

        assertThat(service.update(
                tenantId,
                blockId,
                start,
                end,
                "Novo período"
        )).isEqualTo(expected);

        var order = inOrder(
                scheduleLock,
                repository,
                protection
        );

        order.verify(scheduleLock).acquire(tenantId);

        order.verify(repository)
                .findByIdForUpdate(tenantId, blockId);

        order.verify(protection)
                .validateCreation(expected);

        order.verify(repository)
                .update(expected);
    }

    @Test
    void shouldAvoidRepeatedIdenticalUpdate() {

        stubCurrent(current);

        assertThat(service.update(
                tenantId,
                blockId,
                current.start(),
                current.end(),
                current.reason()
        )).isEqualTo(current);

        verify(repository, never()).update(any());

        verifyNoInteractions(protection);
    }

    @Test
    void shouldRejectUpdateConflictingWithBooking() {

        stubCurrent(current);

        doThrow(new TimeBlockBookingConflictException(
                List.of(UUID.randomUUID())
        )).when(protection).validateCreation(any());

        assertThatThrownBy(() -> service.update(
                tenantId,
                blockId,
                NOW.plusSeconds(14400),
                NOW.plusSeconds(18000),
                "Conflito"
        )).isInstanceOf(
                TimeBlockBookingConflictException.class
        );

        verify(repository, never()).update(any());
    }

    @Test
    void shouldRejectNewPeriodInPast() {

        stubCurrent(current);

        assertThatThrownBy(() -> service.update(
                tenantId,
                blockId,
                NOW.minusSeconds(3600),
                NOW.plusSeconds(3600),
                null
        )).isInstanceOfSatisfying(
                TimeBlockMutationConflictException.class,
                exception -> assertThat(exception.reason())
                        .isEqualTo(INVALID_NEW_PERIOD)
        );

        verify(repository, never()).update(any());
    }

    @Test
    void shouldRejectUpdateOfCancelledBlock() {

        stubCurrent(cancelledBlock());

        assertThatThrownBy(() -> service.update(
                tenantId,
                blockId,
                current.start(),
                current.end(),
                "Alteração"
        )).isInstanceOfSatisfying(
                TimeBlockMutationConflictException.class,
                exception -> assertThat(exception.reason())
                        .isEqualTo(ALREADY_CANCELLED)
        );

        verify(repository, never()).update(any());
    }

    @Test
    void shouldCancelAndRegisterActor() {

        stubCurrent(current);

        when(repository.cancel(
                tenantId,
                blockId,
                NOW,
                actorId
        )).thenReturn(true);

        service.cancel(
                tenantId,
                blockId,
                actorId
        );

        var order = inOrder(
                scheduleLock,
                repository
        );

        order.verify(scheduleLock)
                .acquire(tenantId);

        order.verify(repository)
                .findByIdForUpdate(tenantId, blockId);

        order.verify(repository)
                .cancel(tenantId, blockId, NOW, actorId);

        verifyNoInteractions(protection);
    }

    @Test
    void shouldPreserveOriginalCancellationOnRetry() {

        stubCurrent(cancelledBlock());

        service.cancel(
                tenantId,
                blockId,
                UUID.randomUUID()
        );

        verify(repository, never()).cancel(
                any(),
                any(),
                any(),
                any()
        );
    }

    @Test
    void shouldRejectCancellationOfEndedBlock() {

        stubCurrent(new TimeBlock(
                blockId,
                tenantId,
                professionalId,
                NOW.minusSeconds(7200),
                NOW.minusSeconds(3600),
                null
        ));

        assertThatThrownBy(() -> service.cancel(
                tenantId,
                blockId,
                actorId
        )).isInstanceOfSatisfying(
                TimeBlockMutationConflictException.class,
                exception -> assertThat(exception.reason())
                        .isEqualTo(ALREADY_ENDED)
        );

        verify(repository, never()).cancel(
                any(),
                any(),
                any(),
                any()
        );
    }

    @Test
    void shouldRejectCancellationOfStartedBlock() {

        stubCurrent(new TimeBlock(
                blockId,
                tenantId,
                professionalId,
                NOW.minusSeconds(60),
                NOW.plusSeconds(3600),
                null
        ));

        assertThatThrownBy(() -> service.cancel(
                tenantId,
                blockId,
                actorId
        )).isInstanceOfSatisfying(
                TimeBlockMutationConflictException.class,
                exception -> assertThat(exception.reason())
                        .isEqualTo(ALREADY_STARTED)
        );
    }

    @Test
    void shouldRejectCancellationFromAnotherTenant() {

        UUID foreignTenant = UUID.randomUUID();

        when(repository.findByIdForUpdate(
                foreignTenant,
                blockId
        )).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.cancel(
                foreignTenant,
                blockId,
                actorId
        )).isInstanceOf(
                TimeBlockNotFoundException.class
        );

        verify(repository, never()).cancel(
                any(),
                any(),
                any(),
                any()
        );
    }

    @Test
    void shouldRejectFailedUpdate() {

        stubCurrent(current);

        when(repository.update(any()))
                .thenReturn(false);

        assertThatThrownBy(() -> service.update(
                tenantId,
                blockId,
                NOW.plusSeconds(14400),
                NOW.plusSeconds(18000),
                null
        )).isInstanceOfSatisfying(
                TimeBlockMutationConflictException.class,
                exception -> assertThat(exception.reason())
                        .isEqualTo(CONCURRENT_MODIFICATION)
        );
    }

    @Test
    void shouldRejectFailedCancellation() {

        stubCurrent(current);

        when(repository.cancel(
                tenantId,
                blockId,
                NOW,
                actorId
        )).thenReturn(false);

        assertThatThrownBy(() -> service.cancel(
                tenantId,
                blockId,
                actorId
        )).isInstanceOfSatisfying(
                TimeBlockMutationConflictException.class,
                exception -> assertThat(exception.reason())
                        .isEqualTo(CONCURRENT_MODIFICATION)
        );
    }

    private void stubCurrent(TimeBlock block) {

        when(repository.findByIdForUpdate(
                tenantId,
                blockId
        )).thenReturn(Optional.of(block));
    }

    private TimeBlock cancelledBlock() {

        return new TimeBlock(
                current.id(),
                current.tenantId(),
                current.professionalId(),
                current.start(),
                current.end(),
                current.reason(),
                NOW.minusSeconds(60),
                actorId
        );
    }
}
