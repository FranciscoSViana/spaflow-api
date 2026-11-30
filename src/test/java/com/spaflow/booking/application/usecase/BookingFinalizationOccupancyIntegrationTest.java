package com.spaflow.booking.application.usecase;

import com.spaflow.availability.application.port.out.BookingOccupancyPort;
import com.spaflow.availability.application.port.out.ProtectedBookingQueryPort;
import com.spaflow.availability.domain.model.ProtectedBooking;
import com.spaflow.booking.application.port.out.BookingHistoryRepositoryPort;
import com.spaflow.booking.application.port.out.BookingRepositoryPort;
import com.spaflow.booking.domain.exception.BookingNotFoundException;
import com.spaflow.booking.domain.model.Booking;
import com.spaflow.booking.domain.model.BookingStatus;
import com.spaflow.booking.support.PublicBookingIntegrationTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import static org.assertj.core.api.Assertions.*;

class BookingFinalizationOccupancyIntegrationTest extends PublicBookingIntegrationTestSupport {

    @Autowired
    private CompleteBookingUseCase completeBooking;

    @Autowired
    private MarkBookingNoShowUseCase markNoShow;

    @Autowired
    private BookingRepositoryPort bookings;

    @Autowired
    private BookingHistoryRepositoryPort history;

    @Autowired
    private BookingOccupancyPort occupancy;

    @Autowired
    private ProtectedBookingQueryPort protectedBookings;

    // =====================================================
    // COMPLETED
    // =====================================================

    @Test
    void shouldPreserveOccupiedIntervalAfterCompletion()
            throws Exception {

        Scenario scenario = prepareCompletedScenario();

        Booking original = scenario.booking();

        Booking completed = completeBooking.execute(
                original.tenantId(),
                original.id(),
                null
        );

        assertThat(completed.status())
                .isEqualTo(BookingStatus.COMPLETED);

        assertSchedulePreserved(original, completed);

        Booking persisted = reload(original);

        assertThat(persisted.status())
                .isEqualTo(BookingStatus.COMPLETED);

        assertSchedulePreserved(original, persisted);

        assertThat(
                occupancy.findOccupiedIntervals(
                        original.tenantId(),
                        original.professionalId(),
                        original.end(),
                        original.occupiedEnd()
                )
        ).hasSize(1);

        assertFinalizationHistory(
                original,
                BookingStatus.COMPLETED
        );
    }

    @Test
    void shouldProtectCompletedBookingDuringBufferAfter()
            throws Exception {

        Scenario scenario = prepareCompletedScenario();

        Booking original = scenario.booking();

        completeBooking.execute(
                original.tenantId(),
                original.id(),
                null
        );

        assertThat(
                protectedBookings.findActiveBookings(
                        original.tenantId(),
                        original.professionalId(),
                        scenario.referenceTime()
                )
        ).extracting(ProtectedBooking::bookingId)
                .containsExactly(original.id());
    }

    @Test
    void shouldDetectConflictOnlyInCompletedBufferAfter()
            throws Exception {

        Scenario scenario = prepareCompletedScenario();

        Booking original = scenario.booking();

        completeBooking.execute(
                original.tenantId(),
                original.id(),
                null
        );

        Instant from = scenario.referenceTime()
                .plusSeconds(300);

        Instant to = from.plusSeconds(900);

        assertThat(from).isAfter(original.end());

        assertThat(to).isBefore(original.occupiedEnd());

        assertThat(
                protectedBookings.findConflictingBookings(
                        original.tenantId(),
                        original.professionalId(),
                        from,
                        to,
                        scenario.referenceTime()
                )
        ).extracting(ProtectedBooking::bookingId)
                .containsExactly(original.id());
    }

    @Test
    void shouldReleaseLogicalOccupancyAtExactOccupiedEnd()
            throws Exception {

        Scenario scenario = prepareCompletedScenario();

        Booking original = scenario.booking();

        completeBooking.execute(
                original.tenantId(),
                original.id(),
                null
        );

        Instant from = original.occupiedEnd();

        Instant to = from.plusSeconds(3600);

        assertThat(
                occupancy.findOccupiedIntervals(
                        original.tenantId(),
                        original.professionalId(),
                        from,
                        to
                )
        ).isEmpty();

        assertThat(
                protectedBookings.findActiveBookings(
                        original.tenantId(),
                        original.professionalId(),
                        from
                )
        ).isEmpty();

        assertThat(
                protectedBookings.findConflictingBookings(
                        original.tenantId(),
                        original.professionalId(),
                        from,
                        to,
                        scenario.referenceTime()
                )
        ).isEmpty();

        assertThat(reload(original).status())
                .isEqualTo(BookingStatus.COMPLETED);
    }

    @Test
    void shouldCompleteWithoutBuffers()
            throws Exception {

        Scenario scenario = prepareScenario(
                65,
                0,
                0
        );

        Booking original = scenario.booking();

        Booking completed = completeBooking.execute(
                original.tenantId(),
                original.id(),
                null
        );

        assertThat(completed.status())
                .isEqualTo(BookingStatus.COMPLETED);

        assertThat(completed.occupiedEnd())
                .isEqualTo(completed.end());

        assertSchedulePreserved(original, completed);

        assertThat(
                protectedBookings.findActiveBookings(
                        original.tenantId(),
                        original.professionalId(),
                        scenario.referenceTime()
                )
        ).isEmpty();

        assertFinalizationHistory(
                original,
                BookingStatus.COMPLETED
        );
    }

    // =====================================================
    // NO_SHOW
    // =====================================================

    @Test
    void shouldReleaseOccupancyAfterNoShow()
            throws Exception {

        Scenario scenario = prepareNoShowScenario();

        Booking original = scenario.booking();

        Instant from = scenario.referenceTime()
                .plusSeconds(300);

        Instant to = from.plusSeconds(900);

        assertThat(
                occupancy.findOccupiedIntervals(
                        original.tenantId(),
                        original.professionalId(),
                        from,
                        to
                )
        ).hasSize(1);

        Booking noShow = markNoShow.execute(
                original.tenantId(),
                original.id(),
                null
        );

        assertThat(noShow.status())
                .isEqualTo(BookingStatus.NO_SHOW);

        assertSchedulePreserved(original, noShow);

        assertThat(
                occupancy.findOccupiedIntervals(
                        original.tenantId(),
                        original.professionalId(),
                        from,
                        to
                )
        ).isEmpty();

        assertThat(
                protectedBookings.findActiveBookings(
                        original.tenantId(),
                        original.professionalId(),
                        scenario.referenceTime()
                )
        ).isEmpty();

        assertThat(
                protectedBookings.findConflictingBookings(
                        original.tenantId(),
                        original.professionalId(),
                        from,
                        to,
                        scenario.referenceTime()
                )
        ).isEmpty();

        assertFinalizationHistory(
                original,
                BookingStatus.NO_SHOW
        );
    }

    // =====================================================
    // PROTEÇÃO FÍSICA NO POSTGRESQL
    // =====================================================

    @Test
    void shouldRejectPhysicalOverlapWithCompletedBuffer()
            throws Exception {

        Scenario scenario = prepareCompletedScenario();

        Booking original = scenario.booking();

        completeBooking.execute(
                original.tenantId(),
                original.id(),
                null
        );

        Booking candidate = createCandidate(scenario);

        Instant target = scenario.referenceTime()
                .plusSeconds(900);

        assertThat(target).isAfter(original.end());

        assertThat(target).isBefore(original.occupiedEnd());

        Throwable failure = catchThrowable(
                () -> moveCandidate(candidate, target)
        );

        assertThat(failure)
                .isInstanceOf(
                        DataIntegrityViolationException.class
                );

        assertSqlState(failure, "23P01");

        assertThat(reload(candidate))
                .isEqualTo(candidate);

        assertThat(reload(original).status())
                .isEqualTo(BookingStatus.COMPLETED);
    }

    @Test
    void shouldAllowPhysicalAdjacencyAfterCompletedBuffer()
            throws Exception {

        Scenario scenario = prepareCompletedScenario();

        Booking original = scenario.booking();

        completeBooking.execute(
                original.tenantId(),
                original.id(),
                null
        );

        Booking candidate = createCandidate(scenario);

        Instant target = original.occupiedEnd();

        moveCandidate(candidate, target);

        Booking persisted = reload(candidate);

        assertThat(persisted.occupiedStart())
                .isEqualTo(original.occupiedEnd());

        assertThat(persisted.status())
                .isEqualTo(BookingStatus.CONFIRMED);
    }

    @Test
    void shouldAllowPhysicalOverlapAfterNoShow()
            throws Exception {

        Scenario scenario = prepareNoShowScenario();

        Booking original = scenario.booking();

        markNoShow.execute(
                original.tenantId(),
                original.id(),
                null
        );

        Booking candidate = createCandidate(scenario);

        Instant target = scenario.referenceTime()
                .plusSeconds(900);

        assertThat(target)
                .isBefore(original.occupiedEnd());

        moveCandidate(candidate, target);

        assertThat(reload(candidate).start())
                .isEqualTo(target);

        assertThat(reload(original).status())
                .isEqualTo(BookingStatus.NO_SHOW);
    }

    // =====================================================
    // ISOLAMENTO MULTI-TENANT
    // =====================================================

    @Test
    void shouldNotFinalizeOrExposeBookingToAnotherTenant()
            throws Exception {

        Scenario scenario = prepareCompletedScenario();

        Booking original = scenario.booking();

        Fixture anotherTenant = createFixture();

        assertThatThrownBy(
                () -> completeBooking.execute(
                        anotherTenant.tenantId(),
                        original.id(),
                        null
                )
        ).isInstanceOf(BookingNotFoundException.class);

        assertThat(reload(original).status())
                .isEqualTo(BookingStatus.CONFIRMED);

        completeBooking.execute(
                original.tenantId(),
                original.id(),
                null
        );

        assertThat(
                occupancy.findOccupiedIntervals(
                        anotherTenant.tenantId(),
                        original.professionalId(),
                        original.end(),
                        original.occupiedEnd()
                )
        ).isEmpty();

        assertThat(
                protectedBookings.findActiveBookings(
                        anotherTenant.tenantId(),
                        null,
                        scenario.referenceTime()
                )
        ).isEmpty();

        assertFinalizationHistory(
                original,
                BookingStatus.COMPLETED
        );
    }

    // =====================================================
    // FIXTURES
    // =====================================================

    private Scenario prepareCompletedScenario()
            throws Exception {

        return prepareScenario(
                65,
                15,
                120
        );
    }

    private Scenario prepareNoShowScenario()
            throws Exception {

        return prepareScenario(
                30,
                15,
                120
        );
    }

    private Scenario prepareScenario(
            int minutesSinceStart,
            int bufferBefore,
            int bufferAfter
    ) throws Exception {

        Fixture fixture = createFixture();

        PublicBookingFixture created =
                createPublicBooking(fixture);

        Instant referenceTime = databaseNow();

        Instant start = referenceTime.minus(
                minutesSinceStart,
                ChronoUnit.MINUTES
        );

        Instant end = start.plus(
                60,
                ChronoUnit.MINUTES
        );

        Instant occupiedStart = start.minus(
                bufferBefore,
                ChronoUnit.MINUTES
        );

        Instant occupiedEnd = end.plus(
                bufferAfter,
                ChronoUnit.MINUTES
        );

        int updated = jdbc.update("""
                        UPDATE appointments
                           SET status = 'CONFIRMED',
                               start_at = ?,
                               end_at = ?,
                               occupied_start_at = ?,
                               occupied_end_at = ?,
                               buffer_before_minutes_snapshot = ?,
                               buffer_after_minutes_snapshot = ?,
                               updated_at = clock_timestamp()
                         WHERE tenant_id = ?
                           AND id = ?
                        """,
                Timestamp.from(start),
                Timestamp.from(end),
                Timestamp.from(occupiedStart),
                Timestamp.from(occupiedEnd),
                bufferBefore,
                bufferAfter,
                fixture.tenantId(),
                created.bookingId()
        );

        assertThat(updated).isEqualTo(1);

        Booking booking = bookings.findById(
                fixture.tenantId(),
                created.bookingId()
        ).orElseThrow();

        return new Scenario(
                fixture,
                booking,
                referenceTime
        );
    }

    private Booking createCandidate(Scenario scenario)
            throws Exception {

        PublicBookingFixture created =
                createPublicBooking(scenario.fixture());

        int updated = jdbc.update("""
                        UPDATE appointments
                           SET status = 'CONFIRMED',
                               updated_at = clock_timestamp()
                         WHERE tenant_id = ?
                           AND id = ?
                        """,
                scenario.fixture().tenantId(),
                created.bookingId()
        );

        assertThat(updated).isEqualTo(1);

        Booking candidate = bookings.findById(
                scenario.fixture().tenantId(),
                created.bookingId()
        ).orElseThrow();

        assertThat(candidate.bufferBeforeMinutesSnapshot())
                .isZero();

        assertThat(candidate.bufferAfterMinutesSnapshot())
                .isZero();

        return candidate;
    }

    private void moveCandidate(
            Booking candidate,
            Instant target
    ) {

        Instant end = target.plus(
                candidate.durationMinutesSnapshot(),
                ChronoUnit.MINUTES
        );

        Instant occupiedStart = target.minus(
                candidate.bufferBeforeMinutesSnapshot(),
                ChronoUnit.MINUTES
        );

        Instant occupiedEnd = end.plus(
                candidate.bufferAfterMinutesSnapshot(),
                ChronoUnit.MINUTES
        );

        int updated = jdbc.update("""
                        UPDATE appointments
                           SET start_at = ?,
                               end_at = ?,
                               occupied_start_at = ?,
                               occupied_end_at = ?,
                               updated_at = clock_timestamp(),
                               schedule_revision =
                                   schedule_revision + 1
                         WHERE tenant_id = ?
                           AND id = ?
                        """,
                Timestamp.from(target),
                Timestamp.from(end),
                Timestamp.from(occupiedStart),
                Timestamp.from(occupiedEnd),
                candidate.tenantId(),
                candidate.id()
        );

        assertThat(updated).isEqualTo(1);
    }

    // =====================================================
    // ASSERTIONS
    // =====================================================

    private void assertSchedulePreserved(
            Booking original,
            Booking updated
    ) {

        assertThat(updated.id())
                .isEqualTo(original.id());

        assertThat(updated.tenantId())
                .isEqualTo(original.tenantId());

        assertThat(updated.customerId())
                .isEqualTo(original.customerId());

        assertThat(updated.professionalId())
                .isEqualTo(original.professionalId());

        assertThat(updated.serviceId())
                .isEqualTo(original.serviceId());

        assertThat(updated.start())
                .isEqualTo(original.start());

        assertThat(updated.end())
                .isEqualTo(original.end());

        assertThat(updated.occupiedStart())
                .isEqualTo(original.occupiedStart());

        assertThat(updated.occupiedEnd())
                .isEqualTo(original.occupiedEnd());

        assertThat(updated.serviceNameSnapshot())
                .isEqualTo(original.serviceNameSnapshot());

        assertThat(updated.durationMinutesSnapshot())
                .isEqualTo(original.durationMinutesSnapshot());

        assertThat(updated.bufferBeforeMinutesSnapshot())
                .isEqualTo(
                        original.bufferBeforeMinutesSnapshot()
                );

        assertThat(updated.bufferAfterMinutesSnapshot())
                .isEqualTo(
                        original.bufferAfterMinutesSnapshot()
                );

        assertThat(updated.priceSnapshot())
                .isEqualByComparingTo(
                        original.priceSnapshot()
                );

        assertThat(updated.scheduleRevision())
                .isEqualTo(original.scheduleRevision());

        assertThat(updated.createdAt())
                .isEqualTo(original.createdAt());

        assertThat(updated.updatedAt())
                .isAfterOrEqualTo(original.updatedAt());
    }

    private void assertFinalizationHistory(
            Booking original,
            BookingStatus expectedStatus
    ) {

        assertThat(
                history.findByBookingId(
                        original.tenantId(),
                        original.id()
                )
        ).filteredOn(
                        item -> item.newStatus() == expectedStatus
                ).singleElement()
                .satisfies(item -> {

                    assertThat(item.previousStatus())
                            .isEqualTo(
                                    BookingStatus.CONFIRMED
                            );

                    assertThat(item.newStatus())
                            .isEqualTo(expectedStatus);
                });
    }

    private void assertSqlState(
            Throwable failure,
            String expectedState
    ) {

        Throwable current = failure;

        while (current != null) {

            if (current instanceof java.sql.SQLException sql) {

                if (expectedState.equals(sql.getSQLState())) {
                    return;
                }
            }

            current = current.getCause();
        }

        fail(
                "SQLSTATE esperado não encontrado: "
                        + expectedState
        );
    }

    private Booking reload(Booking booking) {

        return bookings.findById(
                booking.tenantId(),
                booking.id()
        ).orElseThrow();
    }

    private Instant databaseNow() {

        Timestamp timestamp = jdbc.queryForObject(
                "SELECT clock_timestamp()",
                Timestamp.class
        );

        assertThat(timestamp).isNotNull();

        return timestamp.toInstant()
                .truncatedTo(ChronoUnit.MICROS);
    }

    private record Scenario(
            Fixture fixture,
            Booking booking,
            Instant referenceTime
    ) {
    }
}
