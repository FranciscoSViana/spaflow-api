package com.spaflow.booking.support;

import com.spaflow.availability.application.port.out.TenantTimezonePort;
import com.spaflow.availability.application.usecase.AvailabilityApplicationService;
import com.spaflow.availability.domain.model.TimeBlock;
import com.spaflow.availability.domain.model.WeeklyHours;
import com.spaflow.booking.application.port.out.BookingHistoryRepositoryPort;
import com.spaflow.booking.application.port.out.BookingPolicyRepositoryPort;
import com.spaflow.booking.application.port.out.BookingRepositoryPort;
import com.spaflow.booking.application.usecase.CompleteBookingUseCase;
import com.spaflow.booking.application.usecase.CreateBookingUseCase;
import com.spaflow.booking.application.usecase.MarkBookingNoShowUseCase;
import com.spaflow.booking.application.usecase.RescheduleBookingUseCase;
import com.spaflow.booking.domain.model.Booking;
import com.spaflow.booking.domain.model.BookingActorType;
import com.spaflow.booking.domain.model.BookingPolicy;
import com.spaflow.booking.domain.model.BookingStatus;
import com.spaflow.shared.domain.policy.ScheduleTimePolicy;
import com.spaflow.shared.domain.policy.ServiceDurationPolicy;
import org.springframework.beans.factory.annotation.Autowired;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

public abstract class BookingFinalizationTestSupport extends PublicBookingIntegrationTestSupport {


    @Autowired
    protected CompleteBookingUseCase completeBooking;

    @Autowired
    protected MarkBookingNoShowUseCase markNoShow;

    @Autowired
    protected BookingRepositoryPort bookings;

    @Autowired
    protected AvailabilityApplicationService availability;

    @Autowired
    protected CreateBookingUseCase createBooking;

    @Autowired
    protected RescheduleBookingUseCase rescheduleBooking;

    @Autowired
    protected BookingPolicyRepositoryPort bookingPolicies;

    @Autowired
    protected TenantTimezonePort tenantTimezone;

    @Autowired
    protected BookingHistoryRepositoryPort history;

    protected final UUID finalizationActorId = UUID.randomUUID();


    protected Scenario prepareScenario(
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

    protected Booking complete(Scenario scenario) {

        Booking completed = completeBooking.execute(
                scenario.booking().tenantId(),
                scenario.booking().id(),
                finalizationActorId
        );

        assertThat(completed.status())
                .isEqualTo(BookingStatus.COMPLETED);

        assertThat(completed.occupiedStart())
                .isEqualTo(
                        scenario.booking().occupiedStart()
                );

        assertThat(completed.occupiedEnd())
                .isEqualTo(
                        scenario.booking().occupiedEnd()
                );

        return completed;
    }

    protected Booking markNoShow(Scenario scenario) {

        Booking marked = markNoShow.execute(
                scenario.booking().tenantId(),
                scenario.booking().id(),
                finalizationActorId
        );

        assertThat(marked.status())
                .isEqualTo(BookingStatus.NO_SHOW);

        assertThat(marked.occupiedStart())
                .isEqualTo(
                        scenario.booking().occupiedStart()
                );

        assertThat(marked.occupiedEnd())
                .isEqualTo(
                        scenario.booking().occupiedEnd()
                );

        return marked;
    }

    protected TimeBlock addBlock(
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

    protected Booking reload(Scenario scenario) {

        return bookings.findById(
                scenario.booking().tenantId(),
                scenario.booking().id()
        ).orElseThrow();
    }

    protected long countBlocks(Scenario scenario) {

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

    protected record Scenario(
            Fixture fixture,
            Booking booking,
            Instant referenceTime
    ) {
    }

    protected ScheduleScenario prepareScheduleScenario(int minutesSinceStart) throws Exception {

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

        assertThat(
                tenantTimezone.timezone(fixture.tenantId())
        ).isEqualTo(offset);

        configureBookingPolicy(fixture);

        ZonedDateTime localReference =
                referenceTime.atZone(offset);

        assertThat(localReference.getHour())
                .isEqualTo(12);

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

        Instant freeStart = alignToNextSlot(
                scenario.booking().occupiedEnd(),
                offset
        );

        assertThat(conflictingStart)
                .isAfter(referenceTime);

        assertThat(conflictingStart)
                .isBefore(
                        scenario.booking().occupiedEnd()
                );

        assertThat(freeStart)
                .isAfterOrEqualTo(
                        scenario.booking().occupiedEnd()
                );

        return new ScheduleScenario(
                scenario,
                offset,
                professionalHours,
                conflictingStart,
                freeStart
        );
    }

    protected void configureBookingPolicy(Fixture fixture) {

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

    protected Instant alignToNextSlot(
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

    protected UUID createCustomer(Fixture fixture) {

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

    protected Booking bookAt(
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

    protected long countBookings(ScheduleScenario scenario) {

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

    protected record ScheduleScenario(
            Scenario base,
            ZoneId offset,
            WeeklyHours professionalHours,
            Instant conflictingStart,
            Instant freeStart
    ) {
    }

    protected WeeklyHours ensureWorkingHours(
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

    protected Booking createRescheduleCandidate(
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

    protected Booking reloadBooking(Booking booking) {

        return bookings.findById(
                booking.tenantId(),
                booking.id()
        ).orElseThrow();
    }

    protected long countRescheduleHistory(Booking booking) {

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

    protected Booking rescheduleAt(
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

    protected Booking createCandidateForNextDay(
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

    protected void assertRescheduledCandidate(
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

    protected void assertFinalizationHistory(
            Booking original,
            BookingStatus expectedStatus
    ) {

        Booking persisted = reloadBooking(original);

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

    protected void assertNoFinalizationHistory(Booking original) {
        assertThat(history.findByBookingId(original.tenantId(), original.id()))
                .noneMatch(item -> item.newStatus() == BookingStatus.COMPLETED
                        || item.newStatus() == BookingStatus.NO_SHOW);
    }
}
