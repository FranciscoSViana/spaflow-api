package com.spaflow.booking.application.usecase;

import com.spaflow.availability.application.port.out.BookingOccupancyPort;
import com.spaflow.availability.application.port.out.ProtectedBookingQueryPort;
import com.spaflow.availability.domain.model.OccupiedInterval;
import com.spaflow.availability.domain.model.ProtectedBooking;
import com.spaflow.booking.application.port.out.BookingHistoryRepositoryPort;
import com.spaflow.booking.application.port.out.BookingRepositoryPort;
import com.spaflow.booking.domain.exception.BookingNotFoundException;
import com.spaflow.booking.domain.model.Booking;
import com.spaflow.booking.domain.model.BookingActorType;
import com.spaflow.booking.domain.model.BookingStatus;
import com.spaflow.booking.support.PublicBookingIntegrationTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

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

    private final UUID finalizationActorId = UUID.randomUUID();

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
                finalizationActorId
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
                finalizationActorId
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
                finalizationActorId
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
                finalizationActorId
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
                finalizationActorId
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
                finalizationActorId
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
                finalizationActorId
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
                finalizationActorId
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
                finalizationActorId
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
                        finalizationActorId
                )
        ).isInstanceOf(BookingNotFoundException.class);

        assertThat(reload(original).status())
                .isEqualTo(BookingStatus.CONFIRMED);

        completeBooking.execute(
                original.tenantId(),
                original.id(),
                finalizationActorId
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

    @Test
    void shouldAllowExactAdjacencyBeforeCompletedOccupiedStart()
            throws Exception {

        Scenario scenario = prepareCompletedScenario();

        Booking original = scenario.booking();

        Booking completed = completeBooking.execute(
                original.tenantId(),
                original.id(),
                finalizationActorId
        );

        Instant to = completed.occupiedStart();

        Instant from = to.minus(
                60,
                ChronoUnit.MINUTES
        );

        assertOccupancy(
                completed,
                from,
                to,
                false
        );

        assertSchedulePreserved(original, completed);

        assertFinalizationHistory(
                original,
                BookingStatus.COMPLETED
        );
    }

    @Test
    void shouldAllowExactAdjacencyAfterCompletedOccupiedEnd()
            throws Exception {

        Scenario scenario = prepareCompletedScenario();

        Booking original = scenario.booking();

        Booking completed = completeBooking.execute(
                original.tenantId(),
                original.id(),
                finalizationActorId
        );

        Instant from = completed.occupiedEnd();

        Instant to = from.plus(
                60,
                ChronoUnit.MINUTES
        );

        assertOccupancy(
                completed,
                from,
                to,
                false
        );

        assertSchedulePreserved(original, completed);

        assertFinalizationHistory(
                original,
                BookingStatus.COMPLETED
        );
    }

    @Test
    void shouldDetectOneMicrosecondOverlapAtCompletedOccupiedStart()
            throws Exception {

        Scenario scenario = prepareCompletedScenario();

        Booking original = scenario.booking();

        Booking completed = completeBooking.execute(
                original.tenantId(),
                original.id(),
                finalizationActorId
        );

        Instant boundary = completed.occupiedStart();

        assertThat(boundary.getNano() % 1_000)
                .isZero();

        Instant from = boundary.minus(
                60,
                ChronoUnit.MINUTES
        );

        Instant to = boundary.plus(
                1,
                ChronoUnit.MICROS
        );

        assertOccupancy(
                completed,
                from,
                to,
                true
        );

        assertOccupancy(
                completed,
                from,
                boundary,
                false
        );

        assertFinalizationHistory(
                original,
                BookingStatus.COMPLETED
        );
    }

    @Test
    void shouldDetectOneMicrosecondOverlapAtCompletedOccupiedEnd()
            throws Exception {

        Scenario scenario = prepareCompletedScenario();

        Booking original = scenario.booking();

        Booking completed = completeBooking.execute(
                original.tenantId(),
                original.id(),
                finalizationActorId
        );

        Instant boundary = completed.occupiedEnd();

        assertThat(boundary.getNano() % 1_000)
                .isZero();

        Instant from = boundary.minus(
                1,
                ChronoUnit.MICROS
        );

        Instant to = boundary.plus(
                60,
                ChronoUnit.MINUTES
        );

        assertOccupancy(
                completed,
                from,
                to,
                true
        );

        assertOccupancy(
                completed,
                boundary,
                to,
                false
        );

        assertFinalizationHistory(
                original,
                BookingStatus.COMPLETED
        );
    }

    @Test
    void shouldPreserveCompletedBufferBeforeInBothOccupancyQueries()
            throws Exception {

        Scenario scenario = prepareScenario(
                65,
                15,
                120
        );

        Booking original = scenario.booking();

        Booking completed = completeBooking.execute(
                original.tenantId(),
                original.id(),
                finalizationActorId
        );

        Instant from = completed.occupiedStart();

        Instant to = completed.start();

        assertThat(from)
                .isBefore(to);

        assertThat(
                completed.bufferBeforeMinutesSnapshot()
        ).isEqualTo(15);

        assertOccupancy(
                completed,
                from,
                to,
                true
        );

        assertSchedulePreserved(original, completed);

        assertFinalizationHistory(
                original,
                BookingStatus.COMPLETED
        );
    }

    @Test
    void shouldPreserveCompletedBufferAfterInAllOccupancyQueries()
            throws Exception {

        Scenario scenario = prepareScenario(
                65,
                15,
                120
        );

        Booking original = scenario.booking();

        Booking completed = completeBooking.execute(
                original.tenantId(),
                original.id(),
                finalizationActorId
        );

        Instant from = completed.end();

        Instant to = completed.occupiedEnd();

        assertThat(from)
                .isBefore(to);

        assertThat(
                completed.bufferAfterMinutesSnapshot()
        ).isEqualTo(120);

        assertOccupancy(
                completed,
                from,
                to,
                true
        );

        assertThat(
                protectedBookings.findConflictingBookings(
                        completed.tenantId(),
                        completed.professionalId(),
                        from,
                        to,
                        scenario.referenceTime()
                )
        ).extracting(ProtectedBooking::bookingId)
                .containsExactly(completed.id());

        assertSchedulePreserved(original, completed);

        assertFinalizationHistory(
                original,
                BookingStatus.COMPLETED
        );
    }

    @Test
    void shouldReleaseEntireOccupiedIntervalAfterNoShow()
            throws Exception {

        Scenario scenario = prepareScenario(
                30,
                15,
                120
        );

        Booking original = scenario.booking();

        assertThat(original.occupiedStart())
                .isBefore(original.start());

        assertThat(original.end())
                .isBefore(original.occupiedEnd());

        // Antes da finalização: buffer anterior.
        assertOccupancy(
                original,
                original.occupiedStart(),
                original.start(),
                true
        );

        // Antes da finalização: atendimento.
        assertOccupancy(
                original,
                original.start(),
                original.end(),
                true
        );

        // Antes da finalização: buffer posterior.
        assertOccupancy(
                original,
                original.end(),
                original.occupiedEnd(),
                true
        );

        Booking noShow = markNoShow.execute(
                original.tenantId(),
                original.id(),
                finalizationActorId
        );

        assertThat(noShow.status())
                .isEqualTo(BookingStatus.NO_SHOW);

        // Depois da finalização: buffer anterior.
        assertOccupancy(
                noShow,
                noShow.occupiedStart(),
                noShow.start(),
                false
        );

        // Depois da finalização: atendimento.
        assertOccupancy(
                noShow,
                noShow.start(),
                noShow.end(),
                false
        );

        // Depois da finalização: buffer posterior.
        assertOccupancy(
                noShow,
                noShow.end(),
                noShow.occupiedEnd(),
                false
        );

        // Depois da finalização: intervalo completo.
        assertOccupancy(
                noShow,
                noShow.occupiedStart(),
                noShow.occupiedEnd(),
                false
        );

        assertThat(
                protectedBookings.findActiveBookings(
                        noShow.tenantId(),
                        noShow.professionalId(),
                        scenario.referenceTime()
                )
        ).isEmpty();

        assertThat(
                protectedBookings.findConflictingBookings(
                        noShow.tenantId(),
                        noShow.professionalId(),
                        noShow.occupiedStart(),
                        noShow.occupiedEnd(),
                        scenario.referenceTime()
                )
        ).isEmpty();

        assertSchedulePreserved(original, noShow);

        assertFinalizationHistory(
                original,
                BookingStatus.NO_SHOW
        );
    }

    @Test
    void shouldExcludeOnlyRequestedCompletedBookingFromOccupancy()
            throws Exception {

        Scenario scenario = prepareCompletedScenario();

        Booking original = scenario.booking();

        Booking completed = completeBooking.execute(
                original.tenantId(),
                original.id(),
                finalizationActorId
        );

        Instant from = completed.occupiedStart();

        Instant to = completed.occupiedEnd();

        OccupiedInterval expected = new OccupiedInterval(
                from,
                to
        );

        assertOccupancy(
                completed,
                from,
                to,
                true
        );

        assertThat(
                occupancy.findOccupiedIntervalsExcluding(
                        completed.tenantId(),
                        completed.professionalId(),
                        from,
                        to,
                        completed.id()
                )
        ).isEmpty();

        assertThat(
                occupancy.findPhysicalOccupiedIntervals(
                        completed.tenantId(),
                        completed.professionalId(),
                        from,
                        to,
                        completed.id()
                )
        ).isEmpty();

        UUID unrelatedBookingId = UUID.randomUUID();

        assertThat(
                occupancy.findOccupiedIntervalsExcluding(
                        completed.tenantId(),
                        completed.professionalId(),
                        from,
                        to,
                        unrelatedBookingId
                )
        ).containsExactly(expected);

        assertThat(
                occupancy.findPhysicalOccupiedIntervals(
                        completed.tenantId(),
                        completed.professionalId(),
                        from,
                        to,
                        unrelatedBookingId
                )
        ).containsExactly(expected);

        // A exclusão é apenas um filtro de consulta.
        // Não pode modificar o agendamento persistido.
        assertThat(reload(original))
                .isEqualTo(completed);

        assertFinalizationHistory(
                original,
                BookingStatus.COMPLETED
        );
    }

    @Test
    void shouldEnforceCompletedOccupancyBoundariesOnDirectInsert()
            throws Exception {

        Scenario scenario = prepareScenario(
                65,
                15,
                120
        );

        Booking original = scenario.booking();

        Booking completed = completeBooking.execute(
                original.tenantId(),
                original.id(),
                finalizationActorId
        );

        Instant occupiedStart = completed.occupiedStart();

        Instant occupiedEnd = completed.occupiedEnd();

        UUID overlappingBeforeId = UUID.randomUUID();

        Instant overlappingBeforeStart = occupiedStart
                .minus(60, ChronoUnit.MINUTES)
                .plus(1, ChronoUnit.MICROS);

        Throwable beforeFailure = catchThrowable(
                () -> insertConfirmedCandidateDirectly(
                        completed,
                        overlappingBeforeId,
                        overlappingBeforeStart
                )
        );

        assertThat(beforeFailure)
                .isInstanceOf(
                        DataIntegrityViolationException.class
                );

        assertSqlState(
                beforeFailure,
                "23P01"
        );

        assertThat(
                bookings.findById(
                        completed.tenantId(),
                        overlappingBeforeId
                )
        ).isEmpty();

        UUID overlappingAfterId = UUID.randomUUID();

        Instant overlappingAfterStart = occupiedEnd.minus(
                1,
                ChronoUnit.MICROS
        );

        Throwable afterFailure = catchThrowable(
                () -> insertConfirmedCandidateDirectly(
                        completed,
                        overlappingAfterId,
                        overlappingAfterStart
                )
        );

        assertThat(afterFailure)
                .isInstanceOf(
                        DataIntegrityViolationException.class
                );

        assertSqlState(
                afterFailure,
                "23P01"
        );

        assertThat(
                bookings.findById(
                        completed.tenantId(),
                        overlappingAfterId
                )
        ).isEmpty();

        // Adjacência anterior exata.
        UUID adjacentBeforeId = UUID.randomUUID();

        Instant adjacentBeforeStart = occupiedStart.minus(
                60,
                ChronoUnit.MINUTES
        );

        insertConfirmedCandidateDirectly(
                completed,
                adjacentBeforeId,
                adjacentBeforeStart
        );

        Booking adjacentBefore = bookings.findById(
                completed.tenantId(),
                adjacentBeforeId
        ).orElseThrow();

        assertThat(adjacentBefore.occupiedEnd())
                .isEqualTo(occupiedStart);

        // Adjacência posterior exata.
        UUID adjacentAfterId = UUID.randomUUID();

        insertConfirmedCandidateDirectly(
                completed,
                adjacentAfterId,
                occupiedEnd
        );

        Booking adjacentAfter = bookings.findById(
                completed.tenantId(),
                adjacentAfterId
        ).orElseThrow();

        assertThat(adjacentAfter.occupiedStart())
                .isEqualTo(occupiedEnd);

        assertThat(adjacentBefore.status())
                .isEqualTo(BookingStatus.CONFIRMED);

        assertThat(adjacentAfter.status())
                .isEqualTo(BookingStatus.CONFIRMED);

        assertThat(reload(original))
                .isEqualTo(completed);

        assertFinalizationHistory(
                original,
                BookingStatus.COMPLETED
        );
    }

    @Test
    void shouldAllowDirectInsertOverlappingNoShowOccupiedInterval()
            throws Exception {

        Scenario scenario = prepareScenario(
                30,
                15,
                120
        );

        Booking original = scenario.booking();

        UUID candidateId = UUID.randomUUID();

        Instant target = scenario.referenceTime().plus(
                15,
                ChronoUnit.MINUTES
        );

        Instant candidateEnd = target.plus(
                60,
                ChronoUnit.MINUTES
        );

        assertThat(target)
                .isAfter(scenario.referenceTime());

        assertThat(target)
                .isBefore(original.end());

        assertThat(candidateEnd)
                .isBefore(original.occupiedEnd());

        // Antes do NO_SHOW, o PostgreSQL deve rejeitar.
        Throwable failure = catchThrowable(
                () -> insertConfirmedCandidateDirectly(
                        original,
                        candidateId,
                        target
                )
        );

        assertThat(failure)
                .isInstanceOf(
                        DataIntegrityViolationException.class
                );

        assertSqlState(
                failure,
                "23P01"
        );

        assertThat(
                bookings.findById(
                        original.tenantId(),
                        candidateId
                )
        ).isEmpty();

        // Finalização do agendamento original.
        Booking noShow = markNoShow.execute(
                original.tenantId(),
                original.id(),
                finalizationActorId
        );

        assertOccupancy(
                noShow,
                target,
                candidateEnd,
                false
        );

        // Depois do NO_SHOW, o mesmo INSERT deve funcionar.
        insertConfirmedCandidateDirectly(
                noShow,
                candidateId,
                target
        );

        Booking candidate = bookings.findById(
                original.tenantId(),
                candidateId
        ).orElseThrow();

        assertThat(candidate.status())
                .isEqualTo(BookingStatus.CONFIRMED);

        assertThat(candidate.start())
                .isEqualTo(target);

        assertThat(candidate.end())
                .isEqualTo(candidateEnd);

        OccupiedInterval expected = new OccupiedInterval(
                target,
                candidateEnd
        );

        assertThat(
                occupancy.findOccupiedIntervals(
                        original.tenantId(),
                        original.professionalId(),
                        target,
                        candidateEnd
                )
        ).containsExactly(expected);

        assertThat(
                occupancy.findPhysicalOccupiedIntervals(
                        original.tenantId(),
                        original.professionalId(),
                        target,
                        candidateEnd,
                        null
                )
        ).containsExactly(expected);

        assertThat(
                protectedBookings.findConflictingBookings(
                        original.tenantId(),
                        original.professionalId(),
                        target,
                        candidateEnd,
                        scenario.referenceTime()
                )
        ).extracting(ProtectedBooking::bookingId)
                .containsExactly(candidateId);

        assertThat(reload(original))
                .isEqualTo(noShow);

        assertSchedulePreserved(original, noShow);

        assertFinalizationHistory(
                original,
                BookingStatus.NO_SHOW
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

        Booking persisted = reload(original);

        assertThat(persisted.status())
                .isEqualTo(expectedStatus);

        assertThat(persisted)
                .usingRecursiveComparison()
                .ignoringFields(
                        "status",
                        "updatedAt"
                )
                .isEqualTo(original);

        assertThat(
                history.findByBookingId(
                        original.tenantId(),
                        original.id()
                )
        ).filteredOn(item ->
                item.newStatus() == BookingStatus.COMPLETED
                        || item.newStatus() == BookingStatus.NO_SHOW
        ).singleElement().satisfies(item -> {

            assertThat(item.tenantId())
                    .isEqualTo(original.tenantId());

            assertThat(item.bookingId())
                    .isEqualTo(original.id());

            assertThat(item.previousStatus())
                    .isEqualTo(BookingStatus.CONFIRMED);

            assertThat(item.newStatus())
                    .isEqualTo(expectedStatus);

            assertThat(item.actorType())
                    .isEqualTo(BookingActorType.ADMIN_USER);

            assertThat(item.changedBy())
                    .isEqualTo(finalizationActorId);

            assertThat(item.actorCustomerId())
                    .isNull();

            assertThat(item.reason())
                    .isNull();

            assertThat(item.changedAt())
                    .isEqualTo(persisted.updatedAt());

            assertThat(item.changedAt().getNano() % 1_000)
                    .isZero();

            Instant allowedAt =
                    expectedStatus == BookingStatus.COMPLETED
                            ? original.end()
                            : original.start()
                            .plus(15, ChronoUnit.MINUTES);

            assertThat(item.changedAt())
                    .isAfterOrEqualTo(allowedAt);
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

    private void assertOccupancy(
            Booking booking,
            Instant from,
            Instant to,
            boolean expectedOccupied
    ) {

        assertThat(from)
                .isBefore(to);

        List<OccupiedInterval> logical =
                occupancy.findOccupiedIntervals(
                        booking.tenantId(),
                        booking.professionalId(),
                        from,
                        to
                );

        List<OccupiedInterval> physical =
                occupancy.findPhysicalOccupiedIntervals(
                        booking.tenantId(),
                        booking.professionalId(),
                        from,
                        to,
                        null
                );

        if (expectedOccupied) {

            OccupiedInterval expected = new OccupiedInterval(
                    booking.occupiedStart(),
                    booking.occupiedEnd()
            );

            assertThat(logical)
                    .as(
                            "Ocupação lógica entre %s e %s",
                            from,
                            to
                    )
                    .containsExactly(expected);

            assertThat(physical)
                    .as(
                            "Ocupação física entre %s e %s",
                            from,
                            to
                    )
                    .containsExactly(expected);

        } else {

            assertThat(logical)
                    .as(
                            "Ocupação lógica entre %s e %s",
                            from,
                            to
                    )
                    .isEmpty();

            assertThat(physical)
                    .as(
                            "Ocupação física entre %s e %s",
                            from,
                            to
                    )
                    .isEmpty();
        }
    }

    private void insertConfirmedCandidateDirectly(
            Booking reference,
            UUID candidateId,
            Instant start
    ) {

        int durationMinutes = 60;

        Instant end = start.plus(
                durationMinutes,
                ChronoUnit.MINUTES
        );

        int inserted = jdbc.update("""
                        INSERT INTO appointments (
                            id,
                            tenant_id,
                            customer_id,
                            professional_id,
                            service_id,
                            start_at,
                            end_at,
                            occupied_start_at,
                            occupied_end_at,
                            status,
                            service_name_snapshot,
                            duration_minutes_snapshot,
                            buffer_before_minutes_snapshot,
                            buffer_after_minutes_snapshot,
                            price_snapshot,
                            customer_message,
                            expires_at,
                            created_at,
                            updated_at,
                            schedule_revision
                        )
                        VALUES (
                            ?, ?, ?, ?, ?,
                            ?, ?, ?, ?,
                            'CONFIRMED',
                            ?, ?,
                            0, 0,
                            ?,
                            NULL,
                            NULL,
                            clock_timestamp(),
                            clock_timestamp(),
                            0
                        )
                        """,
                candidateId,
                reference.tenantId(),
                reference.customerId(),
                reference.professionalId(),
                reference.serviceId(),
                Timestamp.from(start),
                Timestamp.from(end),
                Timestamp.from(start),
                Timestamp.from(end),
                reference.serviceNameSnapshot(),
                durationMinutes,
                reference.priceSnapshot()
        );

        assertThat(inserted)
                .isEqualTo(1);
    }
}
