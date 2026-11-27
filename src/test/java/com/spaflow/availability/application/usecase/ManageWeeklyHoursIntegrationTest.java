package com.spaflow.availability.application.usecase;

import com.spaflow.availability.application.port.out.AvailabilityRepositoryPort;
import com.spaflow.availability.domain.exception.WeeklyHoursNotFoundException;
import com.spaflow.availability.domain.exception.WeeklyHoursOverlapException;
import com.spaflow.availability.domain.model.WeeklyHours;
import com.spaflow.booking.support.PublicBookingIntegrationTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ManageWeeklyHoursIntegrationTest extends PublicBookingIntegrationTestSupport {

    @Autowired
    private AvailabilityApplicationService service;

    @Autowired
    private AvailabilityRepositoryPort repository;

    private Fixture fixture;

    @BeforeEach
    void prepareHours() {

        fixture = createFixture();

        jdbc.update("""
                        DELETE FROM availability_weekly_hours
                        WHERE tenant_id = ?
                        """,
                fixture.tenantId()
        );
    }

    @Test
    void shouldCreateAndReadEntireWeek() {

        WeeklyHours monday = createHours(
                null,
                DayOfWeek.MONDAY,
                "08:00",
                "12:00"
        );

        WeeklyHours friday = createHours(
                null,
                DayOfWeek.FRIDAY,
                "13:00",
                "18:00"
        );

        assertThat(service.hours(
                fixture.tenantId(),
                null
        )).containsExactly(
                monday,
                friday
        );
    }

    @Test
    void shouldFindIndividualHours() {

        WeeklyHours original = createDefaultHours();

        assertThat(service.findHours(
                fixture.tenantId(),
                original.id()
        )).isEqualTo(original);
    }

    @Test
    void shouldUpdateHoursThroughTransactionalService() {

        WeeklyHours original = createDefaultHours();

        WeeklyHours updated = service.updateHours(
                fixture.tenantId(),
                original.id(),
                DayOfWeek.TUESDAY,
                LocalTime.of(10, 0),
                LocalTime.of(16, 0)
        );

        assertThat(updated.id())
                .isEqualTo(original.id());

        assertThat(updated.professionalId())
                .isEqualTo(original.professionalId());

        assertThat(service.findHours(
                fixture.tenantId(),
                original.id()
        )).isEqualTo(updated);
    }

    @Test
    void shouldRejectOverlapAndPreserveOriginalHours() {

        WeeklyHours original = createDefaultHours();

        createHours(
                fixture.professionalId(),
                DayOfWeek.MONDAY,
                "13:00",
                "18:00"
        );

        assertThatThrownBy(() ->
                service.updateHours(
                        fixture.tenantId(),
                        original.id(),
                        DayOfWeek.MONDAY,
                        LocalTime.of(10, 0),
                        LocalTime.of(14, 0)
                )
        ).isInstanceOf(
                WeeklyHoursOverlapException.class
        );

        assertThat(service.findHours(
                fixture.tenantId(),
                original.id()
        )).isEqualTo(original);
    }

    @Test
    void shouldAllowUpdateAdjacentToAnotherHours() {

        WeeklyHours original = createDefaultHours();

        createHours(
                fixture.professionalId(),
                DayOfWeek.MONDAY,
                "13:00",
                "18:00"
        );

        WeeklyHours updated = service.updateHours(
                fixture.tenantId(),
                original.id(),
                DayOfWeek.MONDAY,
                LocalTime.of(9, 0),
                LocalTime.of(13, 0)
        );

        assertThat(updated.end())
                .isEqualTo(LocalTime.of(13, 0));
    }

    @Test
    void shouldNotFindHoursFromAnotherTenant() {

        WeeklyHours original = createDefaultHours();

        Fixture anotherTenant = createFixture();

        assertThatThrownBy(() ->
                service.findHours(
                        anotherTenant.tenantId(),
                        original.id()
                )
        ).isInstanceOf(
                WeeklyHoursNotFoundException.class
        );
    }

    @Test
    void shouldNotUpdateHoursFromAnotherTenant() {

        WeeklyHours original = createDefaultHours();

        Fixture anotherTenant = createFixture();

        assertThatThrownBy(() ->
                service.updateHours(
                        anotherTenant.tenantId(),
                        original.id(),
                        DayOfWeek.TUESDAY,
                        LocalTime.of(10, 0),
                        LocalTime.of(16, 0)
                )
        ).isInstanceOf(
                WeeklyHoursNotFoundException.class
        );

        assertThat(service.findHours(
                fixture.tenantId(),
                original.id()
        )).isEqualTo(original);
    }

    @Test
    void shouldDeleteHoursThroughTransactionalService() {

        WeeklyHours original = createDefaultHours();

        service.deleteHours(
                fixture.tenantId(),
                original.id()
        );

        assertThat(repository.findHoursById(
                fixture.tenantId(),
                original.id()
        )).isEmpty();
    }

    @Test
    void shouldNotDeleteHoursFromAnotherTenant() {

        WeeklyHours original = createDefaultHours();

        Fixture anotherTenant = createFixture();

        assertThatThrownBy(() ->
                service.deleteHours(
                        anotherTenant.tenantId(),
                        original.id()
                )
        ).isInstanceOf(
                WeeklyHoursNotFoundException.class
        );

        assertThat(repository.findHoursById(
                fixture.tenantId(),
                original.id()
        )).contains(original);
    }

    @Test
    void shouldRejectRepeatedDeletion() {

        WeeklyHours original = createDefaultHours();

        service.deleteHours(
                fixture.tenantId(),
                original.id()
        );

        assertThatThrownBy(() ->
                service.deleteHours(
                        fixture.tenantId(),
                        original.id()
                )
        ).isInstanceOf(
                WeeklyHoursNotFoundException.class
        );
    }

    @Test
    void shouldPreserveHoursWhenUpdateIsUnchanged() {

        WeeklyHours original = createDefaultHours();

        WeeklyHours result = service.updateHours(
                fixture.tenantId(),
                original.id(),
                original.dayOfWeek(),
                original.start(),
                original.end()
        );

        assertThat(result).isEqualTo(original);

        assertThat(service.hours(
                fixture.tenantId(),
                fixture.professionalId()
        )).containsExactly(original);
    }

    private WeeklyHours createDefaultHours() {

        return createHours(
                fixture.professionalId(),
                DayOfWeek.MONDAY,
                "08:00",
                "12:00"
        );
    }

    private WeeklyHours createHours(
            UUID professionalId,
            DayOfWeek day,
            String start,
            String end
    ) {

        return service.addHours(
                fixture.tenantId(),
                professionalId,
                day,
                LocalTime.parse(start),
                LocalTime.parse(end)
        );
    }
}
