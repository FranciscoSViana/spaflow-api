package com.spaflow.availability.application.usecase;

import com.spaflow.availability.application.port.out.AvailabilityRepositoryPort;
import com.spaflow.availability.domain.exception.WeeklyHoursBookingConflictException;
import com.spaflow.availability.domain.exception.WeeklyHoursConflictException;
import com.spaflow.availability.domain.exception.WeeklyHoursNotFoundException;
import com.spaflow.availability.domain.exception.WeeklyHoursOverlapException;
import com.spaflow.availability.domain.model.WeeklyHours;
import com.spaflow.shared.application.port.out.ScheduleLockPort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ManageWeeklyHoursTest {

    private static final LocalTime START = LocalTime.of(8, 0);

    private static final LocalTime END = LocalTime.of(12, 0);

    private static final LocalTime NEW_START = LocalTime.of(10, 0);

    private static final LocalTime NEW_END = LocalTime.of(16, 0);

    @Mock
    private AvailabilityRepositoryPort repository;

    @Mock
    private ScheduleLockPort scheduleLock;

    @Mock
    private WeeklyHoursBookingProtectionService bookingProtection;

    @Mock
    private TimeBlockBookingProtectionService timeBlockBookingProtection;

    private AvailabilityApplicationService service;

    private UUID tenantId;
    private UUID professionalId;
    private UUID hoursId;

    private WeeklyHours current;

    @BeforeEach
    void setUp() {

        service = new AvailabilityApplicationService(
                repository,
                scheduleLock,
                bookingProtection,
                timeBlockBookingProtection
        );

        tenantId = UUID.randomUUID();
        professionalId = UUID.randomUUID();
        hoursId = UUID.randomUUID();

        current = new WeeklyHours(
                hoursId,
                tenantId,
                professionalId,
                DayOfWeek.MONDAY,
                START,
                END
        );
    }

    // ========================================================
    // Weekly queries
    // ========================================================

    @Test
    void shouldReturnEntireSpaWeek() {

        WeeklyHours spaHours = new WeeklyHours(
                hoursId,
                tenantId,
                null,
                DayOfWeek.MONDAY,
                START,
                END
        );

        when(repository.hours(tenantId, null))
                .thenReturn(List.of(spaHours));

        assertThat(service.hours(tenantId, null))
                .containsExactly(spaHours);

        verify(repository).hours(tenantId, null);

        verifyNoMoreInteractions(repository);
    }

    @Test
    void shouldReturnEntireProfessionalWeek() {

        when(repository.professionalBelongsToTenant(
                tenantId,
                professionalId
        )).thenReturn(true);

        when(repository.hours(
                tenantId,
                professionalId
        )).thenReturn(List.of(current));

        assertThat(service.hours(
                tenantId,
                professionalId
        )).containsExactly(current);
    }

    @Test
    void shouldRejectWeeklyQueryForAnotherTenantProfessional() {

        when(repository.professionalBelongsToTenant(
                tenantId,
                professionalId
        )).thenReturn(false);

        assertThatThrownBy(() ->
                service.hours(tenantId, professionalId)
        ).isInstanceOf(IllegalArgumentException.class);

        verify(repository, never()).hours(
                tenantId,
                professionalId
        );
    }

    @Test
    void shouldReturnEmptyWeeklySchedule() {

        when(repository.hours(tenantId, null))
                .thenReturn(List.of());

        assertThat(service.hours(tenantId, null))
                .isEmpty();
    }

    // ========================================================
    // Individual queries
    // ========================================================

    @Test
    void shouldFindExistingHours() {

        when(repository.findHoursById(
                tenantId,
                hoursId
        )).thenReturn(Optional.of(current));

        assertThat(service.findHours(
                tenantId,
                hoursId
        )).isEqualTo(current);
    }

    @Test
    void shouldRejectUnknownHours() {

        when(repository.findHoursById(
                tenantId,
                hoursId
        )).thenReturn(Optional.empty());

        assertThatThrownBy(() ->
                service.findHours(tenantId, hoursId)
        ).isInstanceOf(
                WeeklyHoursNotFoundException.class
        );
    }

    // ========================================================
    // Updates
    // ========================================================

    @Test
    void shouldUpdateHoursPreservingIdentityAndScope() {

        mockLockedHours();

        WeeklyHours expected = updatedHours();

        when(repository.updateHours(expected))
                .thenReturn(true);

        WeeklyHours result = executeUpdate();

        assertThat(result).isEqualTo(expected);

        assertThat(result.id())
                .isEqualTo(hoursId);

        assertThat(result.tenantId())
                .isEqualTo(tenantId);

        assertThat(result.professionalId())
                .isEqualTo(professionalId);

        var order = inOrder(
                scheduleLock,
                repository,
                bookingProtection
        );

        order.verify(scheduleLock).acquire(tenantId);

        order.verify(repository).findHoursByIdForUpdate(
                tenantId,
                hoursId
        );

        order.verify(repository).existsOverlappingHours(
                tenantId,
                professionalId,
                DayOfWeek.TUESDAY,
                NEW_START,
                NEW_END,
                hoursId
        );

        order.verify(bookingProtection).validateUpdate(
                current,
                expected
        );

        order.verify(repository).updateHours(expected);
    }

    @Test
    void shouldRejectUpdateOfUnknownHours() {

        when(repository.findHoursByIdForUpdate(
                tenantId,
                hoursId
        )).thenReturn(Optional.empty());

        assertThatThrownBy(this::executeUpdate)
                .isInstanceOf(
                        WeeklyHoursNotFoundException.class
                );

        verify(repository, never()).updateHours(any());
    }

    @Test
    void shouldRejectOverlappingUpdate() {

        mockLockedHours();

        when(repository.existsOverlappingHours(
                tenantId,
                professionalId,
                DayOfWeek.TUESDAY,
                NEW_START,
                NEW_END,
                hoursId
        )).thenReturn(true);

        assertThatThrownBy(this::executeUpdate)
                .isInstanceOf(
                        WeeklyHoursOverlapException.class
                );

        verify(repository, never()).updateHours(any());
    }

    @Test
    void shouldRejectUpdateWhenNoRowsAreAffected() {

        mockLockedHours();

        when(repository.updateHours(updatedHours()))
                .thenReturn(false);

        assertThatThrownBy(this::executeUpdate)
                .isInstanceOf(
                        WeeklyHoursConflictException.class
                );
    }

    @Test
    void shouldNotWriteWhenHoursAreUnchanged() {

        mockLockedHours();

        WeeklyHours result = service.updateHours(
                tenantId,
                hoursId,
                current.dayOfWeek(),
                current.start(),
                current.end()
        );

        assertThat(result).isEqualTo(current);

        verify(repository, never()).updateHours(any());

        verifyNoMoreInteractions(repository);
    }

    @Test
    void shouldRejectInvertedTimeRange() {

        mockLockedHours();

        assertThatThrownBy(() ->
                service.updateHours(
                        tenantId,
                        hoursId,
                        DayOfWeek.MONDAY,
                        LocalTime.of(18, 0),
                        LocalTime.of(8, 0)
                )
        ).isInstanceOf(IllegalArgumentException.class);

        verify(repository, never()).updateHours(any());
    }

    @Test
    void shouldRejectEqualStartAndEnd() {

        mockLockedHours();

        assertThatThrownBy(() ->
                service.updateHours(
                        tenantId,
                        hoursId,
                        DayOfWeek.MONDAY,
                        START,
                        START
                )
        ).isInstanceOf(IllegalArgumentException.class);

        verify(repository, never()).updateHours(any());
    }

    @Test
    void shouldPreserveSpaScopeDuringUpdate() {

        WeeklyHours spaHours = new WeeklyHours(
                hoursId,
                tenantId,
                null,
                DayOfWeek.MONDAY,
                START,
                END
        );

        WeeklyHours expected = new WeeklyHours(
                hoursId,
                tenantId,
                null,
                DayOfWeek.TUESDAY,
                NEW_START,
                NEW_END
        );

        when(repository.findHoursByIdForUpdate(
                tenantId,
                hoursId
        )).thenReturn(Optional.of(spaHours));

        when(repository.updateHours(expected))
                .thenReturn(true);

        WeeklyHours result = executeUpdate();

        assertThat(result.professionalId()).isNull();

        assertThat(result).isEqualTo(expected);

        verify(repository).existsOverlappingHours(
                tenantId,
                null,
                DayOfWeek.TUESDAY,
                NEW_START,
                NEW_END,
                hoursId
        );
    }

    // ========================================================
    // Deletions
    // ========================================================

    @Test
    void shouldDeleteExistingHours() {

        mockLockedHours();

        when(repository.deleteHours(
                tenantId,
                hoursId
        )).thenReturn(true);

        service.deleteHours(
                tenantId,
                hoursId
        );

        var order = inOrder(
                scheduleLock,
                repository,
                bookingProtection
        );

        order.verify(scheduleLock).acquire(tenantId);

        order.verify(repository).findHoursByIdForUpdate(
                tenantId,
                hoursId
        );

        order.verify(bookingProtection)
                .validateDeletion(current);

        order.verify(repository).deleteHours(
                tenantId,
                hoursId
        );
    }

    @Test
    void shouldRejectDeletionOfUnknownHours() {

        when(repository.findHoursByIdForUpdate(
                tenantId,
                hoursId
        )).thenReturn(Optional.empty());

        assertThatThrownBy(() ->
                service.deleteHours(tenantId, hoursId)
        ).isInstanceOf(
                WeeklyHoursNotFoundException.class
        );

        verify(repository, never()).deleteHours(
                any(),
                any()
        );
    }

    @Test
    void shouldRejectDeletionWhenNoRowsAreAffected() {

        mockLockedHours();

        when(repository.deleteHours(
                tenantId,
                hoursId
        )).thenReturn(false);

        assertThatThrownBy(() ->
                service.deleteHours(tenantId, hoursId)
        ).isInstanceOf(
                WeeklyHoursConflictException.class
        );
    }

    // ========================================================
    // Required parameters
    // ========================================================

    @Test
    void shouldRejectNullTenantInWeeklyQuery() {

        assertThatThrownBy(() ->
                service.hours(null, professionalId)
        ).isInstanceOf(NullPointerException.class);

        verifyNoInteractions(repository);
    }

    @Test
    void shouldRejectNullHoursIdInUpdate() {

        assertThatThrownBy(() ->
                service.updateHours(
                        tenantId,
                        null,
                        DayOfWeek.MONDAY,
                        START,
                        END
                )
        ).isInstanceOf(NullPointerException.class);

        verifyNoInteractions(repository);
    }

    @Test
    void shouldRejectNullHoursIdInDeletion() {

        assertThatThrownBy(() ->
                service.deleteHours(tenantId, null)
        ).isInstanceOf(NullPointerException.class);

        verifyNoInteractions(repository);
    }

    @Test
    void shouldRejectUpdateWhenBookingsAreAffected() {

        mockLockedHours();

        WeeklyHours candidate = updatedHours();

        UUID bookingId = UUID.randomUUID();

        doThrow(
                new WeeklyHoursBookingConflictException(
                        List.of(bookingId)
                )
        ).when(bookingProtection).validateUpdate(
                current,
                candidate
        );

        assertThatThrownBy(this::executeUpdate)
                .isInstanceOfSatisfying(
                        WeeklyHoursBookingConflictException.class,
                        exception -> {
                            assertThat(
                                    exception.getAffectedBookingIds()
                            ).containsExactly(bookingId);

                            assertThat(
                                    exception.getAffectedBookingCount()
                            ).isEqualTo(1);
                        }
                );

        verify(repository, never()).updateHours(any());

        verify(scheduleLock).acquire(tenantId);
    }

    @Test
    void shouldRejectDeletionWhenBookingsAreAffected() {

        mockLockedHours();

        UUID bookingId = UUID.randomUUID();

        doThrow(
                new WeeklyHoursBookingConflictException(
                        List.of(bookingId)
                )
        ).when(bookingProtection).validateDeletion(current);

        assertThatThrownBy(() ->
                service.deleteHours(tenantId, hoursId)
        ).isInstanceOfSatisfying(
                WeeklyHoursBookingConflictException.class,
                exception -> assertThat(
                        exception.getAffectedBookingIds()
                ).containsExactly(bookingId)
        );

        verify(repository, never()).deleteHours(
                any(),
                any()
        );

        verify(scheduleLock).acquire(tenantId);
    }

    @Test
    void shouldNotValidateBookingsWhenHoursAreUnchanged() {

        mockLockedHours();

        WeeklyHours result = service.updateHours(
                tenantId,
                hoursId,
                current.dayOfWeek(),
                current.start(),
                current.end()
        );

        assertThat(result).isEqualTo(current);

        verify(scheduleLock).acquire(tenantId);

        verifyNoInteractions(bookingProtection);

        verify(repository, never()).updateHours(any());
    }

    @Test
    void shouldNotValidateBookingsWhenHoursOverlap() {

        mockLockedHours();

        when(repository.existsOverlappingHours(
                tenantId,
                professionalId,
                DayOfWeek.TUESDAY,
                NEW_START,
                NEW_END,
                hoursId
        )).thenReturn(true);

        assertThatThrownBy(this::executeUpdate)
                .isInstanceOf(
                        WeeklyHoursOverlapException.class
                );

        verifyNoInteractions(bookingProtection);

        verify(repository, never()).updateHours(any());
    }

    @Test
    void shouldNotAcquireScheduleLockForReadOperations() {

        when(repository.hours(tenantId, null))
                .thenReturn(List.of());

        when(repository.findHoursById(
                tenantId,
                hoursId
        )).thenReturn(Optional.of(current));

        service.hours(tenantId, null);

        service.findHours(tenantId, hoursId);

        verifyNoInteractions(scheduleLock);

        verifyNoInteractions(bookingProtection);
    }

    @Test
    void shouldAcquireLockBeforeCreatingHours() {

        when(repository.professionalBelongsToTenant(
                tenantId,
                professionalId
        )).thenReturn(true);

        when(repository.hours(
                tenantId,
                professionalId,
                DayOfWeek.MONDAY
        )).thenReturn(List.of());

        WeeklyHours created = service.addHours(
                tenantId,
                professionalId,
                DayOfWeek.MONDAY,
                START,
                END
        );

        var order = inOrder(
                scheduleLock,
                repository
        );

        order.verify(scheduleLock).acquire(tenantId);

        order.verify(repository).professionalBelongsToTenant(
                tenantId,
                professionalId
        );

        order.verify(repository).hours(
                tenantId,
                professionalId,
                DayOfWeek.MONDAY
        );

        order.verify(repository).saveHours(created);

        verifyNoInteractions(bookingProtection);
    }

    @Test
    void shouldNotUpdateHoursWhenLockAcquisitionFails() {

        doThrow(new IllegalStateException(
                "Não foi possível adquirir o lock."
        )).when(scheduleLock).acquire(tenantId);

        assertThatThrownBy(this::executeUpdate)
                .isInstanceOf(IllegalStateException.class);

        verifyNoInteractions(repository);

        verifyNoInteractions(bookingProtection);
    }

    @Test
    void shouldNotDeleteHoursWhenLockAcquisitionFails() {

        doThrow(new IllegalStateException(
                "Não foi possível adquirir o lock."
        )).when(scheduleLock).acquire(tenantId);

        assertThatThrownBy(() ->
                service.deleteHours(tenantId, hoursId)
        ).isInstanceOf(IllegalStateException.class);

        verifyNoInteractions(repository);

        verifyNoInteractions(bookingProtection);
    }

    // ========================================================
    // Helpers
    // ========================================================

    private void mockLockedHours() {

        when(repository.findHoursByIdForUpdate(
                tenantId,
                hoursId
        )).thenReturn(Optional.of(current));
    }

    private WeeklyHours updatedHours() {

        return new WeeklyHours(
                hoursId,
                tenantId,
                professionalId,
                DayOfWeek.TUESDAY,
                NEW_START,
                NEW_END
        );
    }

    private WeeklyHours executeUpdate() {

        return service.updateHours(
                tenantId,
                hoursId,
                DayOfWeek.TUESDAY,
                NEW_START,
                NEW_END
        );
    }
}
