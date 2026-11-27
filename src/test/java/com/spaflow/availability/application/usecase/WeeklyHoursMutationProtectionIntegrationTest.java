package com.spaflow.availability.application.usecase;

import com.spaflow.availability.application.port.out.AvailabilityRepositoryPort;
import com.spaflow.availability.domain.exception.WeeklyHoursBookingConflictException;
import com.spaflow.availability.domain.model.WeeklyHours;
import com.spaflow.booking.support.PublicBookingIntegrationTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WeeklyHoursMutationProtectionIntegrationTest extends PublicBookingIntegrationTestSupport {

    @Autowired
    private AvailabilityApplicationService service;

    @Autowired
    private AvailabilityRepositoryPort repository;

    @Test
    void shouldRejectSpaHoursReductionAffectingBooking() throws Exception {

        Fixture fixture = createFixture();

        var booking = createPublicBooking(fixture);

        WeeklyHours original = findHours(
                fixture,
                null
        );

        assertThatThrownBy(() ->
                service.updateHours(
                        fixture.tenantId(),
                        original.id(),
                        original.dayOfWeek(),
                        original.start(),
                        LocalTime.of(12, 0)
                )
        ).isInstanceOfSatisfying(
                WeeklyHoursBookingConflictException.class,
                exception -> assertThat(
                        exception.getAffectedBookingIds()
                ).containsExactly(booking.bookingId())
        );

        assertThat(service.findHours(
                fixture.tenantId(),
                original.id()
        )).isEqualTo(original);

        assertBookingStillActive(booking.bookingId());
    }

    @Test
    void shouldRejectProfessionalHoursReductionAffectingBooking() throws Exception {

        Fixture fixture = createFixture();

        var booking = createPublicBooking(fixture);

        WeeklyHours original = findHours(
                fixture,
                fixture.professionalId()
        );

        assertThatThrownBy(() ->
                service.updateHours(
                        fixture.tenantId(),
                        original.id(),
                        original.dayOfWeek(),
                        original.start(),
                        LocalTime.of(12, 0)
                )
        ).isInstanceOfSatisfying(
                WeeklyHoursBookingConflictException.class,
                exception -> assertThat(
                        exception.getAffectedBookingIds()
                ).containsExactly(booking.bookingId())
        );

        assertThat(service.findHours(
                fixture.tenantId(),
                original.id()
        )).isEqualTo(original);

        assertBookingStillActive(booking.bookingId());
    }

    @Test
    void shouldRejectSpaHoursDeletionAffectingBooking() throws Exception {

        Fixture fixture = createFixture();

        var booking = createPublicBooking(fixture);

        WeeklyHours original = findHours(
                fixture,
                null
        );

        assertThatThrownBy(() ->
                service.deleteHours(
                        fixture.tenantId(),
                        original.id()
                )
        ).isInstanceOfSatisfying(
                WeeklyHoursBookingConflictException.class,
                exception -> assertThat(
                        exception.getAffectedBookingIds()
                ).containsExactly(booking.bookingId())
        );

        assertThat(repository.findHoursById(
                fixture.tenantId(),
                original.id()
        )).contains(original);

        assertBookingStillActive(booking.bookingId());
    }

    @Test
    void shouldRejectProfessionalHoursDeletionAffectingBooking() throws Exception {

        Fixture fixture = createFixture();

        var booking = createPublicBooking(fixture);

        WeeklyHours original = findHours(
                fixture,
                fixture.professionalId()
        );

        assertThatThrownBy(() ->
                service.deleteHours(
                        fixture.tenantId(),
                        original.id()
                )
        ).isInstanceOfSatisfying(
                WeeklyHoursBookingConflictException.class,
                exception -> assertThat(
                        exception.getAffectedBookingIds()
                ).containsExactly(booking.bookingId())
        );

        assertThat(repository.findHoursById(
                fixture.tenantId(),
                original.id()
        )).contains(original);

        assertBookingStillActive(booking.bookingId());
    }

    @Test
    void shouldAllowHoursExpansionPreservingBooking() throws Exception {

        Fixture fixture = createFixture();

        var booking = createPublicBooking(fixture);

        WeeklyHours original = findHours(
                fixture,
                null
        );

        WeeklyHours updated = service.updateHours(
                fixture.tenantId(),
                original.id(),
                original.dayOfWeek(),
                LocalTime.of(7, 0),
                LocalTime.of(21, 0)
        );

        assertThat(updated.start())
                .isEqualTo(LocalTime.of(7, 0));

        assertThat(updated.end())
                .isEqualTo(LocalTime.of(21, 0));

        assertThat(service.findHours(
                fixture.tenantId(),
                original.id()
        )).isEqualTo(updated);

        assertBookingStillActive(booking.bookingId());
    }

    @Test
    void shouldAllowHoursReductionPreservingBooking() throws Exception {

        Fixture fixture = createFixture();

        var booking = createPublicBooking(fixture);

        WeeklyHours original = findHours(
                fixture,
                fixture.professionalId()
        );

        WeeklyHours updated = service.updateHours(
                fixture.tenantId(),
                original.id(),
                original.dayOfWeek(),
                LocalTime.of(10, 0),
                LocalTime.of(18, 0)
        );

        assertThat(updated.start())
                .isEqualTo(LocalTime.of(10, 0));

        assertThat(updated.end())
                .isEqualTo(LocalTime.of(18, 0));

        assertThat(service.findHours(
                fixture.tenantId(),
                original.id()
        )).isEqualTo(updated);

        assertBookingStillActive(booking.bookingId());
    }

    @Test
    void shouldAllowHoursDeletionWithoutBookings() {

        Fixture fixture = createFixture();

        WeeklyHours original = findHours(
                fixture,
                null
        );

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
    void shouldNotConsiderBookingsFromAnotherTenant() throws Exception {

        Fixture firstTenant = createFixture();

        var booking = createPublicBooking(firstTenant);

        Fixture secondTenant = createFixture();

        WeeklyHours original = findHours(
                secondTenant,
                null
        );

        service.deleteHours(
                secondTenant.tenantId(),
                original.id()
        );

        assertThat(repository.findHoursById(
                secondTenant.tenantId(),
                original.id()
        )).isEmpty();

        assertBookingStillActive(booking.bookingId());
    }

    private WeeklyHours findHours(
            Fixture fixture,
            UUID professionalId
    ) {

        var hours = repository.hours(
                fixture.tenantId(),
                professionalId
        );

        assertThat(hours).hasSize(1);

        return hours.getFirst();
    }

    private void assertBookingStillActive(UUID bookingId) {

        String status = jdbc.queryForObject(
                """
                        SELECT status::text
                        FROM appointments
                        WHERE id = ?
                        """,
                String.class,
                bookingId
        );

        assertThat(status).isIn(
                "PENDING_CONFIRMATION",
                "CONFIRMED"
        );
    }
}
