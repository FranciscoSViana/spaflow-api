package com.spaflow.availability.adapter.out.persistence;

import com.spaflow.availability.application.port.out.AvailabilityRepositoryPort;
import com.spaflow.availability.domain.model.WeeklyHours;
import com.spaflow.booking.support.PublicBookingIntegrationTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.IllegalTransactionStateException;

import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JdbcAvailabilityRepositoryIntegrationTest extends PublicBookingIntegrationTestSupport {

    @Autowired
    private AvailabilityRepositoryPort repository;

    private Fixture fixture;

    @BeforeEach
    void prepareRepository() {

        fixture = createFixture();

        jdbc.update("""
                        DELETE FROM availability_weekly_hours
                        WHERE tenant_id = ?
                        """,
                fixture.tenantId()
        );
    }

    @Test
    void shouldReturnEntireWeekOrderedByDayAndStart() {

        WeeklyHours friday = saveHours(
                null,
                DayOfWeek.FRIDAY,
                "08:00",
                "12:00"
        );

        WeeklyHours mondayAfternoon = saveHours(
                null,
                DayOfWeek.MONDAY,
                "13:00",
                "18:00"
        );

        WeeklyHours mondayMorning = saveHours(
                null,
                DayOfWeek.MONDAY,
                "08:00",
                "12:00"
        );

        assertThat(repository.hours(
                fixture.tenantId(),
                null
        )).containsExactly(
                mondayMorning,
                mondayAfternoon,
                friday
        );
    }

    @Test
    void shouldKeepSpaAndProfessionalScopesSeparated() {

        WeeklyHours spaHours = saveHours(
                null,
                DayOfWeek.MONDAY,
                "08:00",
                "18:00"
        );

        WeeklyHours professionalHours = saveHours(
                fixture.professionalId(),
                DayOfWeek.MONDAY,
                "09:00",
                "17:00"
        );

        assertThat(repository.hours(
                fixture.tenantId(),
                null
        )).containsExactly(spaHours);

        assertThat(repository.hours(
                fixture.tenantId(),
                fixture.professionalId()
        )).containsExactly(professionalHours);
    }

    @Test
    void shouldReturnEmptyWeekWhenNoHoursExist() {

        assertThat(repository.hours(
                fixture.tenantId(),
                null
        )).isEmpty();
    }

    @Test
    void shouldPreserveExistingDaySpecificQuery() {

        WeeklyHours monday = saveHours(
                null,
                DayOfWeek.MONDAY,
                "08:00",
                "12:00"
        );

        saveHours(
                null,
                DayOfWeek.TUESDAY,
                "08:00",
                "12:00"
        );

        assertThat(repository.hours(
                fixture.tenantId(),
                null,
                DayOfWeek.MONDAY
        )).containsExactly(monday);
    }

    @Test
    void shouldFindHoursByTenantAndId() {

        WeeklyHours hours = saveDefaultHours();

        assertThat(repository.findHoursById(
                fixture.tenantId(),
                hours.id()
        )).contains(hours);
    }

    @Test
    void shouldNotFindHoursFromAnotherTenant() {

        WeeklyHours hours = saveDefaultHours();

        Fixture anotherTenant = createFixture();

        assertThat(repository.findHoursById(
                anotherTenant.tenantId(),
                hours.id()
        )).isEmpty();
    }

    @Test
    void shouldFindHoursForUpdateInsideTransaction() {

        WeeklyHours hours = saveDefaultHours();

        transactions.executeWithoutResult(status -> {

            assertThat(repository.findHoursByIdForUpdate(
                    fixture.tenantId(),
                    hours.id()
            )).contains(hours);
        });
    }

    @Test
    void shouldRequireTransactionForLockedQuery() {

        WeeklyHours hours = saveDefaultHours();

        assertThatThrownBy(() ->
                repository.findHoursByIdForUpdate(
                        fixture.tenantId(),
                        hours.id()
                )
        ).isInstanceOf(
                IllegalTransactionStateException.class
        );
    }

    @Test
    void shouldDetectOverlappingHours() {

        saveDefaultHours();

        assertThat(repository.existsOverlappingHours(
                fixture.tenantId(),
                null,
                DayOfWeek.MONDAY,
                LocalTime.of(10, 0),
                LocalTime.of(14, 0),
                null
        )).isTrue();
    }

    @Test
    void shouldAllowAdjacentHours() {

        saveDefaultHours();

        assertThat(repository.existsOverlappingHours(
                fixture.tenantId(),
                null,
                DayOfWeek.MONDAY,
                LocalTime.of(12, 0),
                LocalTime.of(18, 0),
                null
        )).isFalse();
    }

    @Test
    void shouldExcludeCurrentHoursFromOverlapCheck() {

        WeeklyHours hours = saveDefaultHours();

        assertThat(repository.existsOverlappingHours(
                fixture.tenantId(),
                null,
                DayOfWeek.MONDAY,
                LocalTime.of(9, 0),
                LocalTime.of(11, 0),
                hours.id()
        )).isFalse();
    }

    @Test
    void shouldStillDetectOtherHoursWhenExcludingCurrent() {

        WeeklyHours current = saveDefaultHours();

        saveHours(
                null,
                DayOfWeek.MONDAY,
                "13:00",
                "18:00"
        );

        assertThat(repository.existsOverlappingHours(
                fixture.tenantId(),
                null,
                DayOfWeek.MONDAY,
                LocalTime.of(11, 0),
                LocalTime.of(14, 0),
                current.id()
        )).isTrue();
    }

    @Test
    void shouldIgnoreOtherScopesDuringOverlapCheck() {

        saveDefaultHours();

        assertThat(repository.existsOverlappingHours(
                fixture.tenantId(),
                fixture.professionalId(),
                DayOfWeek.MONDAY,
                LocalTime.of(8, 0),
                LocalTime.of(12, 0),
                null
        )).isFalse();
    }

    @Test
    void shouldUpdateExistingHours() {

        WeeklyHours original = saveDefaultHours();

        WeeklyHours updated = new WeeklyHours(
                original.id(),
                original.tenantId(),
                original.professionalId(),
                DayOfWeek.TUESDAY,
                LocalTime.of(10, 0),
                LocalTime.of(16, 0)
        );

        transactions.executeWithoutResult(status -> {

            assertThat(repository.updateHours(updated))
                    .isTrue();
        });

        assertThat(repository.findHoursById(
                fixture.tenantId(),
                original.id()
        )).contains(updated);
    }

    @Test
    void shouldNotUpdateHoursFromAnotherTenant() {

        WeeklyHours original = saveDefaultHours();

        Fixture anotherTenant = createFixture();

        WeeklyHours invalidUpdate = new WeeklyHours(
                original.id(),
                anotherTenant.tenantId(),
                null,
                DayOfWeek.TUESDAY,
                LocalTime.of(10, 0),
                LocalTime.of(16, 0)
        );

        transactions.executeWithoutResult(status -> {

            assertThat(repository.updateHours(invalidUpdate))
                    .isFalse();
        });

        assertThat(repository.findHoursById(
                fixture.tenantId(),
                original.id()
        )).contains(original);
    }

    @Test
    void shouldNotChangeProfessionalScopeDuringUpdate() {

        WeeklyHours original = saveDefaultHours();

        WeeklyHours invalidUpdate = new WeeklyHours(
                original.id(),
                original.tenantId(),
                fixture.professionalId(),
                original.dayOfWeek(),
                LocalTime.of(9, 0),
                LocalTime.of(11, 0)
        );

        transactions.executeWithoutResult(status -> {

            assertThat(repository.updateHours(invalidUpdate))
                    .isFalse();
        });

        assertThat(repository.findHoursById(
                fixture.tenantId(),
                original.id()
        )).contains(original);
    }

    @Test
    void shouldDeleteExistingHours() {

        WeeklyHours hours = saveDefaultHours();

        transactions.executeWithoutResult(status -> {

            assertThat(repository.deleteHours(
                    fixture.tenantId(),
                    hours.id()
            )).isTrue();
        });

        assertThat(repository.findHoursById(
                fixture.tenantId(),
                hours.id()
        )).isEmpty();
    }

    @Test
    void shouldNotDeleteHoursFromAnotherTenant() {

        WeeklyHours hours = saveDefaultHours();

        Fixture anotherTenant = createFixture();

        transactions.executeWithoutResult(status -> {

            assertThat(repository.deleteHours(
                    anotherTenant.tenantId(),
                    hours.id()
            )).isFalse();
        });

        assertThat(repository.findHoursById(
                fixture.tenantId(),
                hours.id()
        )).contains(hours);
    }

    @Test
    void shouldReturnFalseWhenDeletingUnknownHours() {

        transactions.executeWithoutResult(status -> {

            assertThat(repository.deleteHours(
                    fixture.tenantId(),
                    UUID.randomUUID()
            )).isFalse();
        });
    }

    @Test
    void shouldRollbackHoursUpdate() {

        WeeklyHours original = saveDefaultHours();

        WeeklyHours updated = new WeeklyHours(
                original.id(),
                original.tenantId(),
                original.professionalId(),
                DayOfWeek.TUESDAY,
                LocalTime.of(10, 0),
                LocalTime.of(16, 0)
        );

        transactions.executeWithoutResult(status -> {

            assertThat(repository.updateHours(updated))
                    .isTrue();

            status.setRollbackOnly();
        });

        assertThat(repository.findHoursById(
                fixture.tenantId(),
                original.id()
        )).contains(original);
    }

    @Test
    void shouldRollbackHoursDeletion() {

        WeeklyHours original = saveDefaultHours();

        transactions.executeWithoutResult(status -> {

            assertThat(repository.deleteHours(
                    fixture.tenantId(),
                    original.id()
            )).isTrue();

            status.setRollbackOnly();
        });

        assertThat(repository.findHoursById(
                fixture.tenantId(),
                original.id()
        )).contains(original);
    }

    @Test
    void shouldRequireTransactionForUpdate() {

        WeeklyHours hours = saveDefaultHours();

        assertThatThrownBy(() ->
                repository.updateHours(hours)
        ).isInstanceOf(
                IllegalTransactionStateException.class
        );
    }

    @Test
    void shouldRequireTransactionForDeletion() {

        WeeklyHours hours = saveDefaultHours();

        assertThatThrownBy(() ->
                repository.deleteHours(
                        fixture.tenantId(),
                        hours.id()
                )
        ).isInstanceOf(
                IllegalTransactionStateException.class
        );
    }

    private WeeklyHours saveDefaultHours() {

        return saveHours(
                null,
                DayOfWeek.MONDAY,
                "08:00",
                "12:00"
        );
    }

    private WeeklyHours saveHours(
            UUID professionalId,
            DayOfWeek dayOfWeek,
            String start,
            String end
    ) {

        WeeklyHours hours = new WeeklyHours(
                UUID.randomUUID(),
                fixture.tenantId(),
                professionalId,
                dayOfWeek,
                LocalTime.parse(start),
                LocalTime.parse(end)
        );

        repository.saveHours(hours);

        return hours;
    }
}
