package com.spaflow.booking.application.usecase;

import com.spaflow.availability.application.usecase.AvailabilityApplicationService;
import com.spaflow.availability.domain.exception.TimeBlockBookingConflictException;
import com.spaflow.availability.domain.model.TimeBlock;
import com.spaflow.booking.application.port.out.BookingRepositoryPort;
import com.spaflow.booking.domain.exception.BookingConflictException;
import com.spaflow.booking.domain.model.Booking;
import com.spaflow.booking.support.OrderedScheduleConcurrencyTestSupport;
import com.spaflow.booking.support.PublicBookingIntegrationTestSupport;
import com.spaflow.booking.support.ScheduleConcurrencyTestSupport;
import com.spaflow.service.application.port.in.ManageServiceCatalogUseCase;
import com.spaflow.service.domain.model.SpaService;
import com.spaflow.shared.application.port.out.ScheduleLockPort;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Instant;
import java.time.LocalTime;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

class BookingBufferConcurrencyIntegrationTest extends PublicBookingIntegrationTestSupport {

    @Autowired
    private CreateBookingUseCase createBooking;

    @Autowired
    private RescheduleBookingUseCase rescheduleBooking;

    @Autowired
    private BookingRepositoryPort bookings;

    @Autowired
    private AvailabilityApplicationService availability;

    @Autowired
    private ManageServiceCatalogUseCase catalog;

    @Autowired
    private ScheduleLockPort scheduleLock;

    // =========================================================
    // CRIAÇÃO X CRIAÇÃO
    // =========================================================

    @Test
    void concurrentBookingsConflictingOnlyInBuffersMustAllowOne()
            throws Exception {

        Fixture fixture = createFixture();

        configureBuffers(fixture, 10, 15);

        UUID customerA = createCustomer(fixture);
        UUID customerB = createCustomer(fixture);

        Instant startA = fixture.start();

        Instant startB = startA.plusSeconds(75 * 60L);

        var result =
                ScheduleConcurrencyTestSupport.executeCompetingOperations(
                        fixture.tenantId(),
                        scheduleLock,
                        transactionManager,
                        jdbc,

                        () -> attemptBooking(() ->
                                book(fixture, customerA, startA)
                        ),

                        () -> attemptBooking(() ->
                                book(fixture, customerB, startB)
                        )
                );

        assertExactlyOneSuccessfulBooking(
                result.first(),
                result.second()
        );

        assertThat(countAppointments(fixture))
                .isEqualTo(1L);

        assertNoActiveOverlaps(fixture);
    }

    @Test
    void firstBookingCommittedMustPreventSecondBufferConflict()
            throws Exception {

        Fixture fixture = createFixture();

        configureBuffers(fixture, 10, 15);

        UUID customerA = createCustomer(fixture);
        UUID customerB = createCustomer(fixture);

        Instant startA = fixture.start();

        Instant startB = startA.plusSeconds(75 * 60L);

        var result =
                OrderedScheduleConcurrencyTestSupport.execute(
                        fixture.tenantId(),
                        scheduleLock,
                        transactionManager,
                        jdbc,

                        () -> book(fixture, customerA, startA),

                        () -> catchThrowable(() ->
                                book(fixture, customerB, startB)
                        )
                );

        assertThat(result.second())
                .isInstanceOf(BookingConflictException.class);

        assertThat(reload(fixture, result.first().id()).start())
                .isEqualTo(startA);

        assertThat(countAppointments(fixture))
                .isEqualTo(1L);

        assertNoActiveOverlaps(fixture);
    }

    @Test
    void concurrentAdjacentOccupiedIntervalsMustAllowBoth()
            throws Exception {

        Fixture fixture = createFixture();

        configureBuffers(fixture, 15, 15);

        UUID customerA = createCustomer(fixture);
        UUID customerB = createCustomer(fixture);

        Instant startA = fixture.start();

        // Atendimento A: 14:00 - 15:00
        // Ocupação A:    13:45 - 15:15
        //
        // Atendimento B: 15:30 - 16:30
        // Ocupação B:    15:15 - 16:45

        Instant startB = startA.plusSeconds(90 * 60L);

        var result =
                ScheduleConcurrencyTestSupport.executeCompetingOperations(
                        fixture.tenantId(),
                        scheduleLock,
                        transactionManager,
                        jdbc,

                        () -> book(fixture, customerA, startA),

                        () -> book(fixture, customerB, startB)
                );

        Booking first = reload(
                fixture,
                result.first().id()
        );

        Booking second = reload(
                fixture,
                result.second().id()
        );

        assertThat(first.occupiedEnd())
                .isEqualTo(second.occupiedStart());

        assertThat(countAppointments(fixture))
                .isEqualTo(2L);

        assertNoActiveOverlaps(fixture);
    }

    // =========================================================
    // CRIAÇÃO X REAGENDAMENTO
    // =========================================================

    @Test
    void bookingCommittedFirstMustPreventRescheduleBufferConflict()
            throws Exception {

        Fixture fixture = createFixture();

        configureBuffers(fixture, 10, 15);

        UUID originalCustomer = createCustomer(fixture);
        UUID newCustomer = createCustomer(fixture);

        Booking original = book(
                fixture,
                originalCustomer,
                atTime(fixture, LocalTime.of(10, 0))
        );

        Booking before = reload(fixture, original.id());

        Instant newBookingStart = fixture.start();

        Instant rescheduleTarget =
                newBookingStart.plusSeconds(75 * 60L);

        var result =
                OrderedScheduleConcurrencyTestSupport.execute(
                        fixture.tenantId(),
                        scheduleLock,
                        transactionManager,
                        jdbc,

                        () -> book(
                                fixture,
                                newCustomer,
                                newBookingStart
                        ),

                        () -> catchThrowable(() ->
                                reschedule(
                                        fixture,
                                        original.id(),
                                        rescheduleTarget
                                )
                        )
                );

        assertThat(result.second())
                .isInstanceOf(BookingConflictException.class);

        assertThat(reload(fixture, original.id()))
                .isEqualTo(before);

        assertThat(countAppointments(fixture))
                .isEqualTo(2L);

        assertThat(countRescheduleHistory(fixture, original.id()))
                .isZero();

        assertNoActiveOverlaps(fixture);
    }

    @Test
    void rescheduleCommittedFirstMustPreventBookingBufferConflict()
            throws Exception {

        Fixture fixture = createFixture();

        configureBuffers(fixture, 10, 15);

        UUID originalCustomer = createCustomer(fixture);
        UUID newCustomer = createCustomer(fixture);

        Booking original = book(
                fixture,
                originalCustomer,
                atTime(fixture, LocalTime.of(10, 0))
        );

        Instant target = fixture.start();

        Instant competingStart =
                target.plusSeconds(75 * 60L);

        var result =
                OrderedScheduleConcurrencyTestSupport.execute(
                        fixture.tenantId(),
                        scheduleLock,
                        transactionManager,
                        jdbc,

                        () -> reschedule(
                                fixture,
                                original.id(),
                                target
                        ),

                        () -> catchThrowable(() ->
                                book(
                                        fixture,
                                        newCustomer,
                                        competingStart
                                )
                        )
                );

        assertThat(result.second())
                .isInstanceOf(BookingConflictException.class);

        assertRescheduled(
                fixture,
                original,
                target
        );

        assertThat(countAppointments(fixture))
                .isEqualTo(1L);

        assertNoActiveOverlaps(fixture);
    }

    // =========================================================
    // REAGENDAMENTO X REAGENDAMENTO
    // =========================================================

    @Test
    void concurrentReschedulesConflictingOnlyInBuffersMustAllowOne()
            throws Exception {

        Fixture fixture = createFixture();

        configureBuffers(fixture, 10, 15);

        Booking originalA = book(
                fixture,
                createCustomer(fixture),
                atTime(fixture, LocalTime.of(9, 0))
        );

        Booking originalB = book(
                fixture,
                createCustomer(fixture),
                atTime(fixture, LocalTime.of(11, 0))
        );

        Booking beforeA = reload(fixture, originalA.id());
        Booking beforeB = reload(fixture, originalB.id());

        Instant targetA = fixture.start();

        Instant targetB = targetA.plusSeconds(75 * 60L);

        var result =
                ScheduleConcurrencyTestSupport.executeCompetingOperations(
                        fixture.tenantId(),
                        scheduleLock,
                        transactionManager,
                        jdbc,

                        () -> attemptBooking(() ->
                                reschedule(
                                        fixture,
                                        originalA.id(),
                                        targetA
                                )
                        ),

                        () -> attemptBooking(() ->
                                reschedule(
                                        fixture,
                                        originalB.id(),
                                        targetB
                                )
                        )
                );

        assertExactlyOneSuccessfulBooking(
                result.first(),
                result.second()
        );

        if (result.first().succeeded()) {

            assertRescheduled(
                    fixture,
                    originalA,
                    targetA
            );

            assertThat(reload(fixture, originalB.id()))
                    .isEqualTo(beforeB);

            assertThat(countRescheduleHistory(
                    fixture,
                    originalB.id()
            )).isZero();

        } else {

            assertRescheduled(
                    fixture,
                    originalB,
                    targetB
            );

            assertThat(reload(fixture, originalA.id()))
                    .isEqualTo(beforeA);

            assertThat(countRescheduleHistory(
                    fixture,
                    originalA.id()
            )).isZero();
        }

        assertThat(countAppointments(fixture))
                .isEqualTo(2L);

        assertNoActiveOverlaps(fixture);
    }

    // =========================================================
    // CRIAÇÃO X BLOQUEIO NO BUFFER ANTERIOR
    // =========================================================

    @Test
    void bookingCommittedFirstMustPreventBlockInBufferBefore()
            throws Exception {

        Fixture fixture = createFixture();

        configureBuffers(fixture, 10, 15);

        UUID customer = createCustomer(fixture);

        Instant start = fixture.start();

        var result =
                OrderedScheduleConcurrencyTestSupport.execute(
                        fixture.tenantId(),
                        scheduleLock,
                        transactionManager,
                        jdbc,

                        () -> book(fixture, customer, start),

                        () -> catchThrowable(() ->
                                addBlock(
                                        fixture,
                                        start.minusSeconds(600),
                                        start
                                )
                        )
                );

        assertThat(result.second())
                .isInstanceOfSatisfying(
                        TimeBlockBookingConflictException.class,
                        exception -> assertThat(
                                exception.getAffectedBookingIds()
                        ).containsExactly(result.first().id())
                );

        assertThat(countAppointments(fixture))
                .isEqualTo(1L);

        assertThat(countBlocks(fixture))
                .isZero();
    }

    @Test
    void blockCommittedFirstMustPreventBookingInBufferBefore()
            throws Exception {

        Fixture fixture = createFixture();

        configureBuffers(fixture, 10, 15);

        UUID customer = createCustomer(fixture);

        Instant start = fixture.start();

        var result =
                OrderedScheduleConcurrencyTestSupport.execute(
                        fixture.tenantId(),
                        scheduleLock,
                        transactionManager,
                        jdbc,

                        () -> addBlock(
                                fixture,
                                start.minusSeconds(600),
                                start
                        ),

                        () -> catchThrowable(() ->
                                book(fixture, customer, start)
                        )
                );

        assertThat(result.first().id())
                .isNotNull();

        assertThat(result.second())
                .isInstanceOf(BookingConflictException.class);

        assertThat(countAppointments(fixture))
                .isZero();

        assertThat(countBlocks(fixture))
                .isEqualTo(1L);
    }

    // =========================================================
    // CRIAÇÃO X BLOQUEIO NO BUFFER POSTERIOR
    // =========================================================

    @Test
    void bookingCommittedFirstMustPreventBlockInBufferAfter()
            throws Exception {

        Fixture fixture = createFixture();

        configureBuffers(fixture, 10, 15);

        UUID customer = createCustomer(fixture);

        Instant start = fixture.start();

        Instant serviceEnd = start.plusSeconds(3600);

        var result =
                OrderedScheduleConcurrencyTestSupport.execute(
                        fixture.tenantId(),
                        scheduleLock,
                        transactionManager,
                        jdbc,

                        () -> book(fixture, customer, start),

                        () -> catchThrowable(() ->
                                addBlock(
                                        fixture,
                                        serviceEnd,
                                        serviceEnd.plusSeconds(900)
                                )
                        )
                );

        assertThat(result.second())
                .isInstanceOfSatisfying(
                        TimeBlockBookingConflictException.class,
                        exception -> assertThat(
                                exception.getAffectedBookingIds()
                        ).containsExactly(result.first().id())
                );

        assertThat(countAppointments(fixture))
                .isEqualTo(1L);

        assertThat(countBlocks(fixture))
                .isZero();
    }

    @Test
    void blockCommittedFirstMustPreventBookingInBufferAfter()
            throws Exception {

        Fixture fixture = createFixture();

        configureBuffers(fixture, 10, 15);

        UUID customer = createCustomer(fixture);

        Instant start = fixture.start();

        Instant serviceEnd = start.plusSeconds(3600);

        var result =
                OrderedScheduleConcurrencyTestSupport.execute(
                        fixture.tenantId(),
                        scheduleLock,
                        transactionManager,
                        jdbc,

                        () -> addBlock(
                                fixture,
                                serviceEnd,
                                serviceEnd.plusSeconds(900)
                        ),

                        () -> catchThrowable(() ->
                                book(fixture, customer, start)
                        )
                );

        assertThat(result.first().id())
                .isNotNull();

        assertThat(result.second())
                .isInstanceOf(BookingConflictException.class);

        assertThat(countAppointments(fixture))
                .isZero();

        assertThat(countBlocks(fixture))
                .isEqualTo(1L);
    }

    // =========================================================
    // REAGENDAMENTO X BLOQUEIO
    // =========================================================

    @Test
    void rescheduleCommittedFirstMustPreventBlockInDestinationBuffer()
            throws Exception {

        Fixture fixture = createFixture();

        configureBuffers(fixture, 10, 15);

        Booking original = book(
                fixture,
                createCustomer(fixture),
                atTime(fixture, LocalTime.of(10, 0))
        );

        Instant target = fixture.start();

        var result =
                OrderedScheduleConcurrencyTestSupport.execute(
                        fixture.tenantId(),
                        scheduleLock,
                        transactionManager,
                        jdbc,

                        () -> reschedule(
                                fixture,
                                original.id(),
                                target
                        ),

                        () -> catchThrowable(() ->
                                addBlock(
                                        fixture,
                                        target.minusSeconds(600),
                                        target
                                )
                        )
                );

        assertThat(result.second())
                .isInstanceOfSatisfying(
                        TimeBlockBookingConflictException.class,
                        exception -> assertThat(
                                exception.getAffectedBookingIds()
                        ).containsExactly(original.id())
                );

        assertRescheduled(
                fixture,
                original,
                target
        );

        assertThat(countBlocks(fixture))
                .isZero();

        assertThat(countAppointments(fixture))
                .isEqualTo(1L);
    }

    @Test
    void blockCommittedFirstMustPreventRescheduleInDestinationBuffer()
            throws Exception {

        Fixture fixture = createFixture();

        configureBuffers(fixture, 10, 15);

        Booking original = book(
                fixture,
                createCustomer(fixture),
                atTime(fixture, LocalTime.of(10, 0))
        );

        Booking before = reload(fixture, original.id());

        Instant target = fixture.start();

        Instant targetEnd = target.plusSeconds(3600);

        var result =
                OrderedScheduleConcurrencyTestSupport.execute(
                        fixture.tenantId(),
                        scheduleLock,
                        transactionManager,
                        jdbc,

                        () -> addBlock(
                                fixture,
                                targetEnd,
                                targetEnd.plusSeconds(900)
                        ),

                        () -> catchThrowable(() ->
                                reschedule(
                                        fixture,
                                        original.id(),
                                        target
                                )
                        )
                );

        assertThat(result.first().id())
                .isNotNull();

        assertThat(result.second())
                .isInstanceOf(BookingConflictException.class);

        assertThat(reload(fixture, original.id()))
                .isEqualTo(before);

        assertThat(countRescheduleHistory(
                fixture,
                original.id()
        )).isZero();

        assertThat(countBlocks(fixture))
                .isEqualTo(1L);

        assertThat(countAppointments(fixture))
                .isEqualTo(1L);
    }

    // =========================================================
    // HELPERS — OPERAÇÕES
    // =========================================================

    private Booking book(
            Fixture fixture,
            UUID customerId,
            Instant start
    ) {

        return createBooking.execute(
                fixture.tenantId(),
                customerId,
                fixture.professionalId(),
                fixture.serviceId(),
                start,
                "Teste concorrente dos buffers",
                null
        );
    }

    private Booking reschedule(
            Fixture fixture,
            UUID bookingId,
            Instant target
    ) {

        return rescheduleBooking.execute(
                fixture.tenantId(),
                bookingId,
                target,
                UUID.randomUUID(),
                "Reagendamento concorrente dos buffers"
        );
    }

    private TimeBlock addBlock(
            Fixture fixture,
            Instant start,
            Instant end
    ) {

        return availability.addBlock(
                fixture.tenantId(),
                fixture.professionalId(),
                start,
                end,
                "Bloqueio concorrente dos buffers"
        );
    }

    private Booking reload(
            Fixture fixture,
            UUID bookingId
    ) {

        return bookings.findById(
                fixture.tenantId(),
                bookingId
        ).orElseThrow();
    }

    // =========================================================
    // HELPERS — RESULTADOS CONCORRENTES
    // =========================================================

    private BookingAttempt attemptBooking(
            Supplier<Booking> operation
    ) {

        try {

            return new BookingAttempt(
                    operation.get(),
                    null
            );

        } catch (BookingConflictException exception) {

            return new BookingAttempt(
                    null,
                    exception
            );
        }
    }

    private void assertExactlyOneSuccessfulBooking(
            BookingAttempt first,
            BookingAttempt second
    ) {

        long successes = Stream.of(first, second)
                .filter(BookingAttempt::succeeded)
                .count();

        long conflicts = Stream.of(first, second)
                .filter(attempt ->
                        attempt.failure()
                                instanceof BookingConflictException
                )
                .count();

        assertThat(successes)
                .isEqualTo(1L);

        assertThat(conflicts)
                .isEqualTo(1L);
    }

    private record BookingAttempt(
            Booking booking,
            BookingConflictException failure
    ) {

        boolean succeeded() {

            return booking != null && failure == null;
        }
    }

    // =========================================================
    // HELPERS — FIXTURES
    // =========================================================

    private UUID createCustomer(Fixture fixture) {

        UUID customerId = UUID.randomUUID();

        String phone = "119" +
                String.format(
                        "%08d",
                        Math.floorMod(
                                customerId.hashCode(),
                                100_000_000
                        )
                );

        jdbc.update(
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
                "Cliente teste de concorrência",
                phone
        );

        return customerId;
    }

    private void configureBuffers(
            Fixture fixture,
            int before,
            int after
    ) {

        SpaService current = catalog.getService(
                fixture.tenantId(),
                fixture.serviceId()
        );

        catalog.updateService(
                current.tenantId(),
                current.id(),
                current.categoryId(),
                current.name(),
                current.description(),
                current.durationMinutes(),
                before,
                after,
                current.price()
        );
    }

    private Instant atTime(
            Fixture fixture,
            LocalTime time
    ) {

        return fixture.start()
                .atZone(ZONE)
                .toLocalDate()
                .atTime(time)
                .atZone(ZONE)
                .toInstant();
    }

    // =========================================================
    // HELPERS — VALIDAÇÕES
    // =========================================================

    private void assertRescheduled(
            Fixture fixture,
            Booking original,
            Instant expectedStart
    ) {

        Booking persisted = reload(
                fixture,
                original.id()
        );

        Instant expectedEnd =
                expectedStart.plusSeconds(
                        original.durationMinutesSnapshot() * 60L
                );

        assertThat(persisted.start())
                .isEqualTo(expectedStart);

        assertThat(persisted.end())
                .isEqualTo(expectedEnd);

        assertThat(persisted.occupiedStart())
                .isEqualTo(
                        expectedStart.minusSeconds(
                                original.bufferBeforeMinutesSnapshot() * 60L
                        )
                );

        assertThat(persisted.occupiedEnd())
                .isEqualTo(
                        expectedEnd.plusSeconds(
                                original.bufferAfterMinutesSnapshot() * 60L
                        )
                );

        assertThat(persisted.scheduleRevision())
                .isEqualTo(original.scheduleRevision() + 1);

        assertThat(persisted.durationMinutesSnapshot())
                .isEqualTo(original.durationMinutesSnapshot());

        assertThat(persisted.bufferBeforeMinutesSnapshot())
                .isEqualTo(original.bufferBeforeMinutesSnapshot());

        assertThat(persisted.bufferAfterMinutesSnapshot())
                .isEqualTo(original.bufferAfterMinutesSnapshot());

        assertThat(persisted.priceSnapshot())
                .isEqualByComparingTo(original.priceSnapshot());

        assertThat(persisted.status())
                .isEqualTo(original.status());

        assertThat(countRescheduleHistory(
                fixture,
                original.id()
        )).isEqualTo(1L);
    }

    private long countAppointments(Fixture fixture) {

        Long count = jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                          FROM appointments
                         WHERE tenant_id = ?
                        """,
                Long.class,
                fixture.tenantId()
        );

        assertThat(count).isNotNull();

        return count;
    }

    private long countBlocks(Fixture fixture) {

        Long count = jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                          FROM availability_blocks
                         WHERE tenant_id = ?
                        """,
                Long.class,
                fixture.tenantId()
        );

        assertThat(count).isNotNull();

        return count;
    }

    private long countRescheduleHistory(
            Fixture fixture,
            UUID bookingId
    ) {

        Long count = jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                          FROM appointment_reschedule_history
                         WHERE tenant_id = ?
                           AND appointment_id = ?
                        """,
                Long.class,
                fixture.tenantId(),
                bookingId
        );

        assertThat(count).isNotNull();

        return count;
    }

    private void assertNoActiveOverlaps(Fixture fixture) {

        Long overlaps = jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                          FROM appointments a
                          JOIN appointments b
                            ON a.tenant_id = b.tenant_id
                           AND a.professional_id = b.professional_id
                           AND a.id < b.id
                         WHERE a.tenant_id = ?
                           AND a.status IN (
                               'PENDING_CONFIRMATION',
                               'CONFIRMED'
                           )
                           AND b.status IN (
                               'PENDING_CONFIRMATION',
                               'CONFIRMED'
                           )
                           AND a.occupied_start_at < b.occupied_end_at
                           AND b.occupied_start_at < a.occupied_end_at
                        """,
                Long.class,
                fixture.tenantId()
        );

        assertThat(overlaps)
                .isNotNull()
                .isZero();
    }
}
