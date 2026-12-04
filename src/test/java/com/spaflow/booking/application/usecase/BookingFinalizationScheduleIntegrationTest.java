package com.spaflow.booking.application.usecase;

import com.spaflow.availability.application.port.out.TenantTimezonePort;
import com.spaflow.availability.application.usecase.AvailabilityApplicationService;
import com.spaflow.availability.domain.exception.TimeBlockBookingConflictException;
import com.spaflow.availability.domain.exception.WeeklyHoursBookingConflictException;
import com.spaflow.availability.domain.model.TimeBlock;
import com.spaflow.availability.domain.model.WeeklyHours;
import com.spaflow.booking.application.port.out.BookingPolicyRepositoryPort;
import com.spaflow.booking.application.port.out.BookingRepositoryPort;
import com.spaflow.booking.domain.exception.BookingConflictException;
import com.spaflow.booking.domain.model.Booking;
import com.spaflow.booking.domain.model.BookingPolicy;
import com.spaflow.booking.domain.model.BookingStatus;
import com.spaflow.booking.support.PublicBookingIntegrationTestSupport;
import com.spaflow.booking.support.ScheduleTestTimezoneSupport;
import com.spaflow.shared.domain.policy.ScheduleTimePolicy;
import com.spaflow.shared.domain.policy.ServiceDurationPolicy;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BookingFinalizationScheduleIntegrationTest extends PublicBookingIntegrationTestSupport {

    @Autowired
    private CompleteBookingUseCase completeBooking;

    @Autowired
    private MarkBookingNoShowUseCase markNoShow;

    @Autowired
    private BookingRepositoryPort bookings;

    @Autowired
    private AvailabilityApplicationService availability;

    @Autowired
    private CreateBookingUseCase createBooking;

    @Autowired
    private RescheduleBookingUseCase rescheduleBooking;

    @Autowired
    private BookingPolicyRepositoryPort bookingPolicies;

    @Autowired
    private TenantTimezonePort tenantTimezone;

    private final UUID finalizationActorId = UUID.randomUUID();

    // =====================================================
    // COMPLETED X BLOQUEIOS
    // =====================================================

    @Test
    void shouldRejectBlockInsideCompletedBuffer()
            throws Exception {

        Scenario scenario = prepareScenario(65);

        Booking completed = complete(scenario);

        Instant start = scenario.referenceTime()
                .plus(15, ChronoUnit.MINUTES);

        Instant end = start.plus(30, ChronoUnit.MINUTES);

        assertThat(start).isAfter(completed.end());

        assertThat(end).isBefore(completed.occupiedEnd());

        assertThatThrownBy(() ->
                addBlock(scenario, start, end)
        ).isInstanceOfSatisfying(
                TimeBlockBookingConflictException.class,
                exception -> assertThat(
                        exception.getAffectedBookingIds()
                ).containsExactly(completed.id())
        );

        assertThat(countBlocks(scenario)).isZero();

        assertThat(reload(scenario))
                .isEqualTo(completed);
    }

    @Test
    void shouldAllowBlockAtExactCompletedOccupiedEnd()
            throws Exception {

        Scenario scenario = prepareScenario(65);

        Booking completed = complete(scenario);

        Instant start = completed.occupiedEnd();

        Instant end = start.plus(30, ChronoUnit.MINUTES);

        TimeBlock block = addBlock(
                scenario,
                start,
                end
        );

        assertThat(block.id()).isNotNull();

        assertThat(countBlocks(scenario)).isEqualTo(1);

        assertThat(reload(scenario))
                .isEqualTo(completed);
    }

    @Test
    void shouldRejectBlockPartiallyOverlappingCompletedBuffer()
            throws Exception {

        Scenario scenario = prepareScenario(65);

        Booking completed = complete(scenario);

        Instant start = completed.occupiedEnd()
                .minus(15, ChronoUnit.MINUTES);

        Instant end = completed.occupiedEnd()
                .plus(30, ChronoUnit.MINUTES);

        assertThatThrownBy(() ->
                addBlock(scenario, start, end)
        ).isInstanceOfSatisfying(
                TimeBlockBookingConflictException.class,
                exception -> assertThat(
                        exception.getAffectedBookingIds()
                ).containsExactly(completed.id())
        );

        assertThat(countBlocks(scenario)).isZero();

        assertThat(reload(scenario))
                .isEqualTo(completed);
    }

    // =====================================================
    // NO_SHOW X BLOQUEIOS
    // =====================================================

    @Test
    void shouldAllowBlockAfterNoShow()
            throws Exception {

        Scenario scenario = prepareScenario(30);

        Booking noShow = markNoShow.execute(
                scenario.booking().tenantId(),
                scenario.booking().id(),
                finalizationActorId
        );

        assertThat(noShow.status())
                .isEqualTo(BookingStatus.NO_SHOW);

        Instant start = scenario.referenceTime()
                .plus(15, ChronoUnit.MINUTES);

        Instant end = start.plus(30, ChronoUnit.MINUTES);

        assertThat(end)
                .isBefore(noShow.occupiedEnd());

        TimeBlock block = addBlock(
                scenario,
                start,
                end
        );

        assertThat(block.id()).isNotNull();

        assertThat(countBlocks(scenario)).isEqualTo(1);

        assertThat(reload(scenario))
                .isEqualTo(noShow);
    }

    @Test
    void shouldRejectBlockBeforeNoShowAndAllowAfter()
            throws Exception {

        Scenario scenario = prepareScenario(30);

        Instant start = scenario.referenceTime()
                .plus(15, ChronoUnit.MINUTES);

        Instant end = start.plus(30, ChronoUnit.MINUTES);

        assertThatThrownBy(() ->
                addBlock(scenario, start, end)
        ).isInstanceOfSatisfying(
                TimeBlockBookingConflictException.class,
                exception -> assertThat(
                        exception.getAffectedBookingIds()
                ).containsExactly(scenario.booking().id())
        );

        assertThat(countBlocks(scenario)).isZero();

        Booking noShow = markNoShow.execute(
                scenario.booking().tenantId(),
                scenario.booking().id(),
                finalizationActorId
        );

        assertThat(noShow.status())
                .isEqualTo(BookingStatus.NO_SHOW);

        TimeBlock block = addBlock(
                scenario,
                start,
                end
        );

        assertThat(block.id()).isNotNull();

        assertThat(countBlocks(scenario)).isEqualTo(1);

        assertThat(reload(scenario))
                .isEqualTo(noShow);
    }

    // =====================================================
    // ISOLAMENTO MULTI-TENANT
    // =====================================================

    @Test
    void shouldNotProtectCompletedBookingAcrossTenants()
            throws Exception {

        Scenario first = prepareScenario(65);

        Booking completed = complete(first);

        Fixture second = createFixture();

        Instant start = first.referenceTime()
                .plus(15, ChronoUnit.MINUTES);

        Instant end = start.plus(30, ChronoUnit.MINUTES);

        assertThat(second.tenantId())
                .isNotEqualTo(completed.tenantId());

        TimeBlock block = availability.addBlock(
                second.tenantId(),
                second.professionalId(),
                start,
                end,
                "Bloqueio de outro estabelecimento"
        );

        assertThat(block.id()).isNotNull();

        assertThat(countBlocks(first)).isZero();

        assertThat(reload(first))
                .isEqualTo(completed);
    }

    @Test
    void shouldRejectBookingCreationInsideCompletedBuffer()
            throws Exception {

        ScheduleScenario scenario =
                prepareScheduleScenario(65);

        Booking completed = complete(scenario.base());

        UUID customerId = createCustomer(
                scenario.base().fixture()
        );

        assertThat(scenario.conflictingStart())
                .isAfter(completed.end())
                .isBefore(completed.occupiedEnd());

        assertThatThrownBy(() ->
                bookAt(
                        scenario,
                        customerId,
                        scenario.conflictingStart()
                )
        )
                .isInstanceOf(BookingConflictException.class)
                .hasMessage(
                        "O horário solicitado não está disponível."
                );

        assertThat(countBookings(scenario))
                .isEqualTo(1);

        assertThat(reload(scenario.base()))
                .isEqualTo(completed);

        // Controle positivo: o mesmo cliente pode agendar
        // depois do intervalo operacional protegido.

        Booking allowed = bookAt(
                scenario,
                customerId,
                scenario.freeStart()
        );

        assertThat(allowed.start())
                .isEqualTo(scenario.freeStart());

        assertThat(countBookings(scenario))
                .isEqualTo(2);
    }

    @Test
    void shouldAllowBookingCreationAfterCompletedBuffer()
            throws Exception {

        ScheduleScenario scenario =
                prepareScheduleScenario(65);

        Booking completed = complete(scenario.base());

        UUID customerId = createCustomer(
                scenario.base().fixture()
        );

        Booking created = bookAt(
                scenario,
                customerId,
                scenario.freeStart()
        );

        assertThat(created.status())
                .isEqualTo(
                        BookingStatus.PENDING_CONFIRMATION
                );

        assertThat(created.occupiedStart())
                .isAfterOrEqualTo(
                        completed.occupiedEnd()
                );

        Booking persisted = bookings.findById(
                created.tenantId(),
                created.id()
        ).orElseThrow();

        assertThat(persisted.start())
                .isEqualTo(scenario.freeStart());

        assertThat(persisted.bufferBeforeMinutesSnapshot())
                .isZero();

        assertThat(persisted.bufferAfterMinutesSnapshot())
                .isZero();

        assertThat(countBookings(scenario))
                .isEqualTo(2);

        assertThat(reload(scenario.base()))
                .isEqualTo(completed);
    }

    @Test
    void shouldAllowBookingCreationAfterNoShow()
            throws Exception {

        ScheduleScenario scenario =
                prepareScheduleScenario(30);

        UUID customerId = createCustomer(
                scenario.base().fixture()
        );

        assertThatThrownBy(() ->
                bookAt(
                        scenario,
                        customerId,
                        scenario.conflictingStart()
                )
        )
                .isInstanceOf(BookingConflictException.class)
                .hasMessage(
                        "O horário solicitado não está disponível."
                );

        assertThat(countBookings(scenario))
                .isEqualTo(1);

        Booking original = scenario.base().booking();

        Booking noShow = markNoShow.execute(
                original.tenantId(),
                original.id(),
                finalizationActorId
        );

        assertThat(noShow.status())
                .isEqualTo(BookingStatus.NO_SHOW);

        Booking created = bookAt(
                scenario,
                customerId,
                scenario.conflictingStart()
        );

        assertThat(created.start())
                .isEqualTo(
                        scenario.conflictingStart()
                );

        assertThat(created.occupiedStart())
                .isBefore(noShow.occupiedEnd());

        assertThat(created.occupiedEnd())
                .isAfter(noShow.occupiedStart());

        assertThat(countBookings(scenario))
                .isEqualTo(2);

        assertThat(reload(scenario.base()))
                .isEqualTo(noShow);
    }

    @Test
    void shouldRejectWeeklyHoursReductionInsideCompletedBuffer()
            throws Exception {

        ScheduleScenario scenario =
                prepareScheduleScenario(65);

        Booking completed = complete(scenario.base());

        WeeklyHours original =
                scenario.professionalHours();

        LocalTime proposedEnd =
                scenario.conflictingStart()
                        .atZone(scenario.offset())
                        .toLocalTime();

        assertThat(proposedEnd)
                .isAfter(
                        completed.end()
                                .atZone(scenario.offset())
                                .toLocalTime()
                );

        assertThat(proposedEnd)
                .isBefore(
                        completed.occupiedEnd()
                                .atZone(scenario.offset())
                                .toLocalTime()
                );

        assertThatThrownBy(() ->
                availability.updateHours(
                        original.tenantId(),
                        original.id(),
                        original.dayOfWeek(),
                        original.start(),
                        proposedEnd
                )
        ).isInstanceOf(
                WeeklyHoursBookingConflictException.class
        );

        assertThat(
                availability.findHours(
                        original.tenantId(),
                        original.id()
                )
        ).isEqualTo(original);

        assertThat(reload(scenario.base()))
                .isEqualTo(completed);
    }

    @Test
    void shouldRejectWeeklyHoursDeletionDuringCompletedBuffer()
            throws Exception {

        ScheduleScenario scenario =
                prepareScheduleScenario(65);

        Booking completed = complete(scenario.base());

        WeeklyHours original =
                scenario.professionalHours();

        assertThatThrownBy(() ->
                availability.deleteHours(
                        original.tenantId(),
                        original.id()
                )
        ).isInstanceOf(
                WeeklyHoursBookingConflictException.class
        );

        assertThat(
                availability.findHours(
                        original.tenantId(),
                        original.id()
                )
        ).isEqualTo(original);

        assertThat(reload(scenario.base()))
                .isEqualTo(completed);
    }

    @Test
    void shouldAllowWeeklyHoursReductionAfterNoShow()
            throws Exception {

        ScheduleScenario scenario =
                prepareScheduleScenario(30);

        WeeklyHours original =
                scenario.professionalHours();

        LocalTime proposedEnd =
                scenario.conflictingStart()
                        .atZone(scenario.offset())
                        .toLocalTime();

        assertThatThrownBy(() ->
                availability.updateHours(
                        original.tenantId(),
                        original.id(),
                        original.dayOfWeek(),
                        original.start(),
                        proposedEnd
                )
        ).isInstanceOf(
                WeeklyHoursBookingConflictException.class
        );

        Booking booking = scenario.base().booking();

        Booking noShow = markNoShow.execute(
                booking.tenantId(),
                booking.id(),
                finalizationActorId
        );

        assertThat(noShow.status())
                .isEqualTo(BookingStatus.NO_SHOW);

        WeeklyHours updated = availability.updateHours(
                original.tenantId(),
                original.id(),
                original.dayOfWeek(),
                original.start(),
                proposedEnd
        );

        assertThat(updated.end())
                .isEqualTo(proposedEnd);

        assertThat(
                availability.findHours(
                        original.tenantId(),
                        original.id()
                )
        ).isEqualTo(updated);

        assertThat(reload(scenario.base()))
                .isEqualTo(noShow);
    }

    @Test
    void shouldRejectRescheduleInsideCompletedBuffer()
            throws Exception {

        ScheduleScenario scenario =
                prepareScheduleScenario(65);

        Booking completed = complete(scenario.base());

        Booking candidate =
                createRescheduleCandidate(scenario);

        UUID changedBy = UUID.randomUUID();

        Instant target = scenario.conflictingStart();

        assertThat(target)
                .isAfter(completed.end())
                .isBefore(completed.occupiedEnd());

        assertThat(candidate.start())
                .isNotEqualTo(target);

        assertThat(countRescheduleHistory(candidate))
                .isZero();

        assertThatThrownBy(() ->
                rescheduleAt(
                        candidate,
                        target,
                        changedBy
                )
        )
                .isInstanceOf(BookingConflictException.class)
                .hasMessage(
                        "O novo horário não está disponível."
                );

        Booking persisted = reloadBooking(candidate);

        assertThat(persisted)
                .isEqualTo(candidate);

        assertThat(persisted.scheduleRevision())
                .isEqualTo(candidate.scheduleRevision());

        assertThat(countRescheduleHistory(candidate))
                .isZero();

        assertThat(countBookings(scenario))
                .isEqualTo(2);

        assertThat(reload(scenario.base()))
                .isEqualTo(completed);
    }

    @Test
    void shouldAllowRescheduleAfterCompletedBuffer()
            throws Exception {

        ScheduleScenario scenario =
                prepareScheduleScenario(65);

        Booking completed = complete(scenario.base());

        Booking candidate =
                createCandidateForNextDay(scenario);

        UUID changedBy = UUID.randomUUID();

        Instant target = scenario.freeStart();

        assertThat(target)
                .isAfterOrEqualTo(completed.occupiedEnd());

        assertThat(candidate.start())
                .isNotEqualTo(target);

        Booking rescheduled = rescheduleAt(
                candidate,
                target,
                changedBy
        );

        assertRescheduledCandidate(
                candidate,
                rescheduled,
                target
        );

        assertThat(rescheduled.occupiedStart())
                .isAfterOrEqualTo(completed.occupiedEnd());

        assertThat(countBookings(scenario))
                .isEqualTo(2);

        assertThat(reload(scenario.base()))
                .isEqualTo(completed);
    }

    @Test
    void shouldAllowRescheduleAfterNoShow()
            throws Exception {

        ScheduleScenario scenario =
                prepareScheduleScenario(30);

        Booking candidate =
                createCandidateForNextDay(scenario);

        UUID changedBy = UUID.randomUUID();

        Instant target = scenario.conflictingStart();

        Booking original = scenario.base().booking();

        assertThat(original.status())
                .isEqualTo(BookingStatus.CONFIRMED);

        assertThat(target)
                .isBefore(original.occupiedEnd());

        // Antes de registrar NO_SHOW, o horário
        // permanece protegido.

        assertThatThrownBy(() ->
                rescheduleAt(
                        candidate,
                        target,
                        changedBy
                )
        )
                .isInstanceOf(BookingConflictException.class)
                .hasMessage(
                        "O novo horário não está disponível."
                );

        assertThat(reloadBooking(candidate))
                .isEqualTo(candidate);

        assertThat(countRescheduleHistory(candidate))
                .isZero();

        // Registrar a ausência pelo caso de uso real.

        Booking noShow = markNoShow.execute(
                original.tenantId(),
                original.id(),
                finalizationActorId
        );

        assertThat(noShow.status())
                .isEqualTo(BookingStatus.NO_SHOW);

        // Repetir exatamente a mesma operação.

        Booking rescheduled = rescheduleAt(
                candidate,
                target,
                changedBy
        );

        assertRescheduledCandidate(
                candidate,
                rescheduled,
                target
        );

        assertThat(rescheduled.occupiedStart())
                .isBefore(noShow.occupiedEnd());

        assertThat(rescheduled.occupiedEnd())
                .isAfter(noShow.occupiedStart());

        assertThat(countBookings(scenario))
                .isEqualTo(2);

        assertThat(reload(scenario.base()))
                .isEqualTo(noShow);
    }

    // =====================================================
    // HELPERS
    // =====================================================

    private Scenario prepareScenario(
            int minutesSinceStart
    ) throws Exception {

        Fixture fixture = createFixture();

        PublicBookingFixture created =
                createPublicBooking(fixture);

        Instant referenceTime = jdbc.queryForObject(
                "SELECT clock_timestamp()",
                Timestamp.class
        ).toInstant().truncatedTo(ChronoUnit.MICROS);

        Instant start = referenceTime.minus(
                minutesSinceStart,
                ChronoUnit.MINUTES
        );

        Instant end = start.plus(
                60,
                ChronoUnit.MINUTES
        );

        Instant occupiedEnd = end.plus(
                240,
                ChronoUnit.MINUTES
        );

        int updated = jdbc.update(
                """
                        UPDATE appointments
                           SET status = 'CONFIRMED',
                               start_at = ?,
                               end_at = ?,
                               occupied_start_at = ?,
                               occupied_end_at = ?,
                               buffer_before_minutes_snapshot = 0,
                               buffer_after_minutes_snapshot = 240,
                               updated_at = clock_timestamp()
                         WHERE tenant_id = ?
                           AND id = ?
                        """,
                Timestamp.from(start),
                Timestamp.from(end),
                Timestamp.from(start),
                Timestamp.from(occupiedEnd),
                fixture.tenantId(),
                created.bookingId()
        );

        assertThat(updated).isEqualTo(1);

        Booking original = bookings.findById(
                fixture.tenantId(),
                created.bookingId()
        ).orElseThrow();

        return new Scenario(
                fixture,
                original,
                referenceTime
        );
    }

    private Booking complete(Scenario scenario) {

        Booking completed = completeBooking.execute(
                scenario.booking().tenantId(),
                scenario.booking().id(),
                finalizationActorId
        );

        assertThat(completed.status())
                .isEqualTo(BookingStatus.COMPLETED);

        assertThat(completed.occupiedEnd())
                .isEqualTo(
                        scenario.booking().occupiedEnd()
                );

        return completed;
    }

    private TimeBlock addBlock(
            Scenario scenario,
            Instant start,
            Instant end
    ) {

        return availability.addBlock(
                scenario.fixture().tenantId(),
                scenario.fixture().professionalId(),
                start,
                end,
                "Teste de integração da finalização"
        );
    }

    private Booking reload(Scenario scenario) {

        return bookings.findById(
                scenario.booking().tenantId(),
                scenario.booking().id()
        ).orElseThrow();
    }

    private long countBlocks(Scenario scenario) {

        return jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                          FROM availability_blocks
                         WHERE tenant_id = ?
                        """,
                Long.class,
                scenario.fixture().tenantId()
        );
    }

    private record Scenario(
            Fixture fixture,
            Booking booking,
            Instant referenceTime
    ) {
    }

    private ScheduleScenario prepareScheduleScenario(int minutesSinceStart) throws Exception {

        Scenario scenario = prepareScenario(minutesSinceStart);

        Fixture fixture = scenario.fixture();

        Instant referenceTime = scenario.referenceTime();

        ZoneId offset =
                ScheduleTestTimezoneSupport
                        .resolveNoonTimezone(referenceTime);

        int updated = jdbc.update(
                """
                        UPDATE tenants
                           SET timezone = ?
                         WHERE id = ?
                        """,
                offset.getId(),
                fixture.tenantId()
        );

        assertThat(updated).isEqualTo(1);

        assertThat(tenantTimezone.timezone(fixture.tenantId())).isEqualTo(offset);

        configureBookingPolicy(fixture);

        ZonedDateTime localReference = referenceTime.atZone(offset);

        assertThat(localReference.getHour()).isEqualTo(12);

        var day = localReference.getDayOfWeek();

        ensureWorkingHours(
                fixture,
                null,
                day
        );

        WeeklyHours professionalHours =
                ensureWorkingHours(
                        fixture,
                        fixture.professionalId(),
                        day
                );

        Instant conflictingStart = alignToNextSlot(
                referenceTime.plus(
                        60,
                        ChronoUnit.MINUTES
                ),
                offset
        );

        Instant freeStart = alignToNextSlot(scenario.booking().occupiedEnd(), offset);

        assertThat(conflictingStart).isAfter(referenceTime);

        assertThat(conflictingStart).isBefore(scenario.booking().occupiedEnd());

        assertThat(freeStart).isAfterOrEqualTo(scenario.booking().occupiedEnd());

        return new ScheduleScenario(
                scenario,
                offset,
                professionalHours,
                conflictingStart,
                freeStart
        );
    }

    private void configureBookingPolicy(Fixture fixture) {

        BookingPolicy policy = new BookingPolicy(
                0,
                60,
                12,
                0,
                3,
                2
        );

        assertThat(
                bookingPolicies.update(
                        fixture.tenantId(),
                        policy
                )
        ).isTrue();

        assertThat(
                bookingPolicies.findByTenantId(
                        fixture.tenantId()
                )
        ).contains(policy);
    }

    private Instant alignToNextSlot(
            Instant instant,
            ZoneId offset
    ) {

        var localDateTime = instant
                .atZone(offset)
                .toLocalDateTime();

        var aligned =
                ScheduleTimePolicy.alignToSlotGrid(
                        localDateTime,
                        ServiceDurationPolicy
                                .DEFAULT_SLOT_STEP_MINUTES
                );

        return ScheduleTimePolicy.resolveUniqueInstant(
                aligned,
                offset
        ).orElseThrow(() ->
                new IllegalStateException(
                        "Não foi possível alinhar "
                                + "o horário do cenário de teste."
                )
        );
    }

    private UUID createCustomer(Fixture fixture) {

        UUID customerId = UUID.randomUUID();

        String phone = "119" + String.format(
                "%08d",
                Math.floorMod(
                        customerId.hashCode(),
                        100_000_000
                )
        );

        int inserted = jdbc.update(
                """
                        INSERT INTO customers (
                            id,
                            tenant_id,
                            full_name,
                            phone
                        )
                        VALUES (?, ?, ?, ?)
                        """,
                customerId,
                fixture.tenantId(),
                "Cliente Finalização Teste",
                phone
        );

        assertThat(inserted).isEqualTo(1);

        return customerId;
    }

    private Booking bookAt(
            ScheduleScenario scenario,
            UUID customerId,
            Instant start
    ) {

        Fixture fixture = scenario.base().fixture();

        return createBooking.execute(
                fixture.tenantId(),
                customerId,
                fixture.professionalId(),
                fixture.serviceId(),
                start,
                "Agendamento após finalização",
                null
        );
    }

    private long countBookings(ScheduleScenario scenario) {

        return jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                          FROM appointments
                         WHERE tenant_id = ?
                        """,
                Long.class,
                scenario.base().fixture().tenantId()
        );
    }

    private record ScheduleScenario(
            Scenario base,
            ZoneId offset,
            WeeklyHours professionalHours,
            Instant conflictingStart,
            Instant freeStart
    ) {
    }

    private WeeklyHours ensureWorkingHours(
            Fixture fixture,
            UUID professionalId,
            java.time.DayOfWeek day
    ) {

        var existing = availability.hours(
                fixture.tenantId(),
                professionalId,
                day
        );

        if (existing.isEmpty()) {

            return availability.addHours(
                    fixture.tenantId(),
                    professionalId,
                    day,
                    LocalTime.of(8, 0),
                    LocalTime.of(20, 0)
            );
        }

        assertThat(existing).hasSize(1);

        WeeklyHours hours = existing.getFirst();

        assertThat(hours.start())
                .isEqualTo(LocalTime.of(8, 0));

        assertThat(hours.end())
                .isEqualTo(LocalTime.of(20, 0));

        return hours;
    }

    private Booking createRescheduleCandidate(
            ScheduleScenario scenario
    ) {

        UUID customerId = createCustomer(
                scenario.base().fixture()
        );

        Booking candidate = bookAt(
                scenario,
                customerId,
                scenario.freeStart()
        );

        assertThat(candidate.status())
                .isEqualTo(BookingStatus.PENDING_CONFIRMATION);

        assertThat(candidate.bufferBeforeMinutesSnapshot())
                .isZero();

        assertThat(candidate.bufferAfterMinutesSnapshot())
                .isZero();

        assertThat(candidate.occupiedStart())
                .isAfterOrEqualTo(
                        scenario.base().booking().occupiedEnd()
                );

        return reloadBooking(candidate);
    }

    private Booking reloadBooking(Booking booking) {

        return bookings.findById(
                booking.tenantId(),
                booking.id()
        ).orElseThrow();
    }

    private long countRescheduleHistory(Booking booking) {

        return jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                          FROM appointment_reschedule_history
                         WHERE tenant_id = ?
                           AND appointment_id = ?
                        """,
                Long.class,
                booking.tenantId(),
                booking.id()
        );
    }

    private Booking rescheduleAt(
            Booking candidate,
            Instant target,
            UUID changedBy
    ) {

        return rescheduleBooking.execute(
                candidate.tenantId(),
                candidate.id(),
                target,
                changedBy,
                "Teste de reagendamento após finalização"
        );
    }

    private Booking createCandidateForNextDay(
            ScheduleScenario scenario
    ) {

        Fixture fixture = scenario.base().fixture();

        ZonedDateTime nextDay =
                scenario.base().referenceTime()
                        .atZone(scenario.offset())
                        .plusDays(1)
                        .withHour(14)
                        .withMinute(0)
                        .withSecond(0)
                        .withNano(0);

        ensureWorkingHours(
                fixture,
                null,
                nextDay.getDayOfWeek()
        );

        ensureWorkingHours(
                fixture,
                fixture.professionalId(),
                nextDay.getDayOfWeek()
        );

        UUID customerId = createCustomer(fixture);

        Booking candidate = bookAt(
                scenario,
                customerId,
                nextDay.toInstant()
        );

        assertThat(candidate.status())
                .isEqualTo(BookingStatus.PENDING_CONFIRMATION);

        return reloadBooking(candidate);
    }

    private void assertRescheduledCandidate(
            Booking original,
            Booking rescheduled,
            Instant expectedStart
    ) {

        Instant expectedEnd = expectedStart.plusSeconds(
                original.durationMinutesSnapshot() * 60L
        );

        Instant expectedOccupiedStart =
                expectedStart.minusSeconds(
                        original.bufferBeforeMinutesSnapshot() * 60L
                );

        Instant expectedOccupiedEnd =
                expectedEnd.plusSeconds(
                        original.bufferAfterMinutesSnapshot() * 60L
                );

        Booking persisted = reloadBooking(rescheduled);

        // Identidade e relacionamentos.

        assertThat(persisted.id())
                .isEqualTo(original.id());

        assertThat(persisted.tenantId())
                .isEqualTo(original.tenantId());

        assertThat(persisted.customerId())
                .isEqualTo(original.customerId());

        assertThat(persisted.professionalId())
                .isEqualTo(original.professionalId());

        assertThat(persisted.serviceId())
                .isEqualTo(original.serviceId());

        // Intervalo do atendimento.

        assertThat(persisted.start())
                .isEqualTo(expectedStart);

        assertThat(persisted.end())
                .isEqualTo(expectedEnd);

        // Intervalo operacional.

        assertThat(persisted.occupiedStart())
                .isEqualTo(expectedOccupiedStart);

        assertThat(persisted.occupiedEnd())
                .isEqualTo(expectedOccupiedEnd);

        // Snapshots contratuais.

        assertThat(persisted.serviceNameSnapshot())
                .isEqualTo(original.serviceNameSnapshot());

        assertThat(persisted.durationMinutesSnapshot())
                .isEqualTo(original.durationMinutesSnapshot());

        assertThat(persisted.bufferBeforeMinutesSnapshot())
                .isEqualTo(original.bufferBeforeMinutesSnapshot());

        assertThat(persisted.bufferAfterMinutesSnapshot())
                .isEqualTo(original.bufferAfterMinutesSnapshot());

        assertThat(persisted.priceSnapshot())
                .isEqualByComparingTo(original.priceSnapshot());

        // Estado e prazo de confirmação.

        assertThat(persisted.status())
                .isEqualTo(original.status());

        assertThat(persisted.expiresAt())
                .isEqualTo(original.expiresAt());

        assertThat(persisted.customerMessage())
                .isEqualTo(original.customerMessage());

        // Controle de concorrência e auditoria.

        assertThat(persisted.scheduleRevision())
                .isEqualTo(original.scheduleRevision() + 1);

        assertThat(persisted.createdAt())
                .isEqualTo(original.createdAt());

        assertThat(persisted.updatedAt())
                .isAfterOrEqualTo(original.updatedAt());

        assertThat(countRescheduleHistory(persisted))
                .isEqualTo(1);
    }
}
