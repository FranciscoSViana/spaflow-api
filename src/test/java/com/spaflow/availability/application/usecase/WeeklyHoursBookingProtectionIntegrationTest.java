package com.spaflow.availability.application.usecase;

import com.spaflow.availability.application.port.out.AvailabilityRepositoryPort;
import com.spaflow.availability.domain.exception.WeeklyHoursBookingConflictException;
import com.spaflow.availability.domain.model.WeeklyHours;
import com.spaflow.booking.support.PublicBookingIntegrationTestSupport;
import com.spaflow.shared.application.port.out.ScheduleLockPort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.IllegalTransactionStateException;

import java.sql.Timestamp;
import java.time.DayOfWeek;
import java.time.LocalTime;

import static org.assertj.core.api.Assertions.*;

class WeeklyHoursBookingProtectionIntegrationTest
        extends PublicBookingIntegrationTestSupport {

    @Autowired
    private WeeklyHoursBookingProtectionService protection;

    @Autowired
    private AvailabilityRepositoryPort availability;

    @Autowired
    private ScheduleLockPort scheduleLock;

    private Fixture fixture;

    private PublicBookingFixture booking;

    private WeeklyHours spaHours;

    private WeeklyHours professionalHours;

    @BeforeEach
    void prepareBooking() throws Exception {

        fixture = createFixture();

        booking = createPublicBooking(fixture);

        DayOfWeek day = fixture.start()
                .atZone(ZONE)
                .getDayOfWeek();

        spaHours = availability.hours(
                fixture.tenantId(),
                null,
                day
        ).getFirst();

        professionalHours = availability.hours(
                fixture.tenantId(),
                fixture.professionalId(),
                day
        ).getFirst();

        setStatus("CONFIRMED");
    }

    // =====================================================
    // CONTRATO TRANSACIONAL
    // =====================================================

    @Test
    void shouldRejectValidationOutsideTransaction() {

        assertThatThrownBy(() ->
                protection.validateDeletion(spaHours)
        ).isInstanceOf(
                IllegalTransactionStateException.class
        );
    }

    // =====================================================
    // EXPEDIENTES DO SPA
    // =====================================================

    @Test
    void shouldRejectSpaHoursReductionAffectingBooking() {

        WeeklyHours candidate = change(
                spaHours,
                spaHours.dayOfWeek(),
                "08:00",
                "12:00"
        );

        assertBookingConflict(() ->
                validateUpdate(spaHours, candidate)
        );

        assertHoursUnchanged(spaHours);
    }

    @Test
    void shouldAllowSpaHoursReductionPreservingBooking() {

        WeeklyHours candidate = change(
                spaHours,
                spaHours.dayOfWeek(),
                "08:00",
                "16:00"
        );

        assertThatCode(() ->
                validateUpdate(spaHours, candidate)
        ).doesNotThrowAnyException();

        assertHoursUnchanged(spaHours);
    }

    @Test
    void shouldAllowSpaHoursExpansion() {

        WeeklyHours candidate = change(
                spaHours,
                spaHours.dayOfWeek(),
                "07:00",
                "21:00"
        );

        assertThatCode(() ->
                validateUpdate(spaHours, candidate)
        ).doesNotThrowAnyException();

        assertHoursUnchanged(spaHours);
    }

    @Test
    void shouldRejectSpaHoursDeletion() {

        assertBookingConflict(() ->
                validateDeletion(spaHours)
        );

        assertHoursUnchanged(spaHours);
    }

    // =====================================================
    // EXPEDIENTES DO PROFISSIONAL
    // =====================================================

    @Test
    void shouldRejectProfessionalHoursReduction() {

        WeeklyHours candidate = change(
                professionalHours,
                professionalHours.dayOfWeek(),
                "08:00",
                "12:00"
        );

        assertBookingConflict(() ->
                validateUpdate(
                        professionalHours,
                        candidate
                )
        );

        assertHoursUnchanged(professionalHours);
    }

    @Test
    void shouldRejectProfessionalHoursDeletion() {

        assertBookingConflict(() ->
                validateDeletion(professionalHours)
        );

        assertHoursUnchanged(professionalHours);
    }

    @Test
    void shouldRejectChangingDayOfWeek() {

        WeeklyHours candidate = change(
                professionalHours,
                professionalHours.dayOfWeek().plus(1),
                "08:00",
                "20:00"
        );

        assertBookingConflict(() ->
                validateUpdate(
                        professionalHours,
                        candidate
                )
        );

        assertHoursUnchanged(professionalHours);
    }

    // =====================================================
    // TIMEZONE E BUFFERS
    // =====================================================

    @Test
    void shouldRespectTenantLocalTimeInsteadOfUtc() {

        // A fixture possui agendamento às 14h em São Paulo.
        // O mesmo instante corresponde às 17h UTC.

        WeeklyHours candidate = change(
                spaHours,
                spaHours.dayOfWeek(),
                "13:00",
                "16:00"
        );

        assertThatCode(() ->
                validateUpdate(spaHours, candidate)
        ).doesNotThrowAnyException();
    }

    @Test
    void shouldRejectReductionAffectingBeforeBuffer() {

        configureBuffers();

        WeeklyHours candidate = change(
                spaHours,
                spaHours.dayOfWeek(),
                "14:00",
                "20:00"
        );

        assertBookingConflict(() ->
                validateUpdate(spaHours, candidate)
        );
    }

    @Test
    void shouldRejectReductionAffectingAfterBuffer() {

        configureBuffers();

        WeeklyHours candidate = change(
                spaHours,
                spaHours.dayOfWeek(),
                "08:00",
                "15:00"
        );

        assertBookingConflict(() ->
                validateUpdate(spaHours, candidate)
        );
    }

    @Test
    void shouldAllowExactOccupiedIntervalBoundaries() {

        configureBuffers();

        WeeklyHours candidate = change(
                spaHours,
                spaHours.dayOfWeek(),
                "13:45",
                "15:15"
        );

        assertThatCode(() ->
                validateUpdate(spaHours, candidate)
        ).doesNotThrowAnyException();
    }

    @Test
    void shouldAllowHoursNotAlignedWithBookingGrid() {

        WeeklyHours candidate = change(
                spaHours,
                spaHours.dayOfWeek(),
                "08:07",
                "20:00"
        );

        assertThatCode(() ->
                validateUpdate(spaHours, candidate)
        ).doesNotThrowAnyException();
    }

    // =====================================================
    // ESTADOS DOS AGENDAMENTOS
    // =====================================================

    @Test
    void shouldAllowDeletionAfterBookingCancellation() {

        setStatus("CANCELLED");

        assertThatCode(() ->
                validateDeletion(spaHours)
        ).doesNotThrowAnyException();
    }

    @Test
    void shouldAllowDeletionAfterBookingExpiration() {

        setStatus("EXPIRED");

        assertThatCode(() ->
                validateDeletion(spaHours)
        ).doesNotThrowAnyException();
    }

    @Test
    void shouldProtectPendingBooking() {

        setStatus("PENDING_CONFIRMATION");

        assertBookingConflict(() ->
                validateDeletion(spaHours)
        );
    }

    // =====================================================
    // ISOLAMENTO E MÚLTIPLAS RESERVAS
    // =====================================================

    @Test
    void shouldNotProtectBookingsFromAnotherTenant() {

        Fixture anotherTenant = createFixture();

        WeeklyHours anotherSpaHours = availability.hours(
                anotherTenant.tenantId(),
                null,
                anotherTenant.start()
                        .atZone(ZONE)
                        .getDayOfWeek()
        ).getFirst();

        assertThatCode(() ->
                validateDeletion(anotherSpaHours)
        ).doesNotThrowAnyException();

        assertHoursUnchanged(spaHours);
    }

    @Test
    void shouldReportMultipleAffectedBookings()
            throws Exception {

        Fixture secondFixture = new Fixture(
                fixture.tenantId(),
                fixture.slug(),
                fixture.serviceId(),
                fixture.professionalId(),
                fixture.start().plusSeconds(7200)
        );

        PublicBookingFixture secondBooking =
                createPublicBooking(secondFixture);

        WeeklyHours candidate = change(
                spaHours,
                spaHours.dayOfWeek(),
                "08:00",
                "12:00"
        );

        assertThatThrownBy(() ->
                validateUpdate(spaHours, candidate)
        ).isInstanceOfSatisfying(
                WeeklyHoursBookingConflictException.class,
                exception -> {

                    assertThat(
                            exception.getAffectedBookingCount()
                    ).isEqualTo(2);

                    assertThat(
                            exception.getAffectedBookingIds()
                    ).containsExactly(
                            booking.bookingId(),
                            secondBooking.bookingId()
                    );
                }
        );

        assertHoursUnchanged(spaHours);
    }

    // =====================================================
    // INCONSISTÊNCIAS PREEXISTENTES
    // =====================================================

    @Test
    void shouldAllowCorrectionOfPreviouslyUncoveredBooking() {

        int updated = jdbc.update("""
                        UPDATE availability_weekly_hours
                           SET end_time = ?
                         WHERE tenant_id = ?
                           AND id = ?
                        """,
                LocalTime.of(12, 0),
                fixture.tenantId(),
                spaHours.id()
        );

        assertThat(updated).isEqualTo(1);

        WeeklyHours persisted = availability.findHoursById(
                fixture.tenantId(),
                spaHours.id()
        ).orElseThrow();

        WeeklyHours candidate = change(
                persisted,
                persisted.dayOfWeek(),
                "08:00",
                "20:00"
        );

        assertThatCode(() ->
                validateUpdate(persisted, candidate)
        ).doesNotThrowAnyException();
    }

    // =====================================================
    // SUPORTE TRANSACIONAL
    // =====================================================

    private void validateUpdate(
            WeeklyHours current,
            WeeklyHours candidate
    ) {

        transactions.executeWithoutResult(status -> {

            scheduleLock.acquire(current.tenantId());

            protection.validateUpdate(
                    current,
                    candidate
            );
        });
    }

    private void validateDeletion(WeeklyHours current) {

        transactions.executeWithoutResult(status -> {

            scheduleLock.acquire(current.tenantId());

            protection.validateDeletion(current);
        });
    }

    private void assertBookingConflict(Runnable operation) {

        assertThatThrownBy(operation::run)
                .isInstanceOfSatisfying(
                        WeeklyHoursBookingConflictException.class,
                        exception -> assertThat(
                                exception.getAffectedBookingIds()
                        ).containsExactly(booking.bookingId())
                );
    }

    private void assertHoursUnchanged(WeeklyHours expected) {

        assertThat(
                availability.findHoursById(
                        expected.tenantId(),
                        expected.id()
                )
        ).contains(expected);
    }

    private WeeklyHours change(
            WeeklyHours current,
            DayOfWeek day,
            String start,
            String end
    ) {

        return new WeeklyHours(
                current.id(),
                current.tenantId(),
                current.professionalId(),
                day,
                LocalTime.parse(start),
                LocalTime.parse(end)
        );
    }

    private void setStatus(String status) {

        int updated = jdbc.update("""
                        UPDATE appointments
                           SET status = ?,
                               updated_at = clock_timestamp()
                         WHERE tenant_id = ?
                           AND id = ?
                        """,
                status,
                fixture.tenantId(),
                booking.bookingId()
        );

        assertThat(updated).isEqualTo(1);
    }

    private void configureBuffers() {

        int updated = jdbc.update("""
                        UPDATE appointments
                           SET buffer_before_minutes_snapshot = 15,
                               buffer_after_minutes_snapshot = 15,
                               occupied_start_at = ?,
                               occupied_end_at = ?,
                               updated_at = clock_timestamp()
                         WHERE tenant_id = ?
                           AND id = ?
                        """,
                Timestamp.from(
                        fixture.start().minusSeconds(900)
                ),
                Timestamp.from(
                        fixture.start().plusSeconds(4500)
                ),
                fixture.tenantId(),
                booking.bookingId()
        );

        assertThat(updated).isEqualTo(1);
    }
}
