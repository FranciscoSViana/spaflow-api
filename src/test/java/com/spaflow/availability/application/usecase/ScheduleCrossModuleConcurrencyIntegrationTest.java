package com.spaflow.availability.application.usecase;

import com.spaflow.availability.domain.exception.TimeBlockBookingConflictException;
import com.spaflow.availability.domain.exception.WeeklyHoursBookingConflictException;
import com.spaflow.availability.domain.model.TimeBlock;
import com.spaflow.availability.domain.model.WeeklyHours;
import com.spaflow.booking.application.usecase.ConfirmBookingUseCase;
import com.spaflow.booking.application.usecase.CreateBookingUseCase;
import com.spaflow.booking.application.usecase.RescheduleBookingUseCase;
import com.spaflow.booking.domain.exception.BookingConflictException;
import com.spaflow.booking.domain.model.Booking;
import com.spaflow.booking.domain.model.BookingStatus;
import com.spaflow.booking.support.OrderedScheduleConcurrencyTestSupport;
import com.spaflow.booking.support.PostgresConcurrencyTestSupport;
import com.spaflow.booking.support.PublicBookingIntegrationTestSupport;
import com.spaflow.shared.application.port.out.ScheduleLockPort;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.util.UUID;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.*;

class ScheduleCrossModuleConcurrencyIntegrationTest extends PublicBookingIntegrationTestSupport {

    @Autowired
    private AvailabilityApplicationService availability;

    @Autowired
    private CreateBookingUseCase createBooking;

    @Autowired
    private ConfirmBookingUseCase confirmBooking;

    @Autowired
    private ScheduleLockPort scheduleLock;

    @Autowired
    private RescheduleBookingUseCase rescheduleBooking;

    // =====================================================
    // AGENDAMENTO PRIMEIRO
    // =====================================================

    @Test
    void bookingCommittedFirstMustPreventConflictingBlock()
            throws Exception {

        Fixture fixture = createFixture();

        UUID customerId = createCustomer(fixture);

        var result =
                OrderedScheduleConcurrencyTestSupport.execute(
                        fixture.tenantId(),
                        scheduleLock,
                        transactionManager,
                        jdbc,

                        () -> book(fixture, customerId),

                        () -> catchThrowable(
                                () -> addBlock(fixture)
                        )
                );

        assertThat(result.first().id())
                .isNotNull();

        assertThat(result.second())
                .isInstanceOfSatisfying(
                        TimeBlockBookingConflictException.class,
                        exception -> assertThat(
                                exception.getAffectedBookingIds()
                        ).containsExactly(
                                result.first().id()
                        )
                );

        assertThat(countAppointments(fixture.tenantId()))
                .isEqualTo(1L);

        assertThat(countBlocks(fixture.tenantId()))
                .isZero();
    }

    // =====================================================
    // BLOQUEIO PRIMEIRO
    // =====================================================

    @Test
    void blockCommittedFirstMustPreventConflictingBooking()
            throws Exception {

        Fixture fixture = createFixture();

        UUID customerId = createCustomer(fixture);

        var result =
                OrderedScheduleConcurrencyTestSupport.execute(
                        fixture.tenantId(),
                        scheduleLock,
                        transactionManager,
                        jdbc,

                        () -> addBlock(fixture),

                        () -> catchThrowable(
                                () -> book(fixture, customerId)
                        )
                );

        assertThat(result.first().id())
                .isNotNull();

        assertThat(result.second())
                .isInstanceOf(
                        BookingConflictException.class
                );

        assertThat(countAppointments(fixture.tenantId()))
                .isZero();

        assertThat(countBlocks(fixture.tenantId()))
                .isEqualTo(1L);
    }

    // =====================================================
    // RESERVA EXPIRADA
    // =====================================================

    @Test
    void expiredPendingBookingMustNotPreventBlock()
            throws Exception {

        Fixture fixture = createFixture();

        var booking = createPublicBooking(fixture);

        expireDeadline(
                fixture.tenantId(),
                booking.bookingId()
        );

        var block = addBlock(fixture);

        assertThat(block.id())
                .isNotNull();

        assertThat(countBlocks(fixture.tenantId()))
                .isEqualTo(1L);

        assertThatThrownBy(() ->
                confirmBooking.execute(
                        fixture.tenantId(),
                        booking.bookingId(),
                        null
                )
        ).isInstanceOf(
                BookingConflictException.class
        );

        assertThat(
                bookingStatus(
                        fixture.tenantId(),
                        booking.bookingId()
                )
        ).isNotEqualTo("CONFIRMED");
    }

    // =====================================================
    // BLOQUEIO CONCORRENTE COM CONFIRMAÇÃO
    // =====================================================

    @Test
    void blockCommittedFirstMustPreventExpiredConfirmation()
            throws Exception {

        Fixture fixture = createFixture();

        var booking = createPublicBooking(fixture);

        expireDeadline(
                fixture.tenantId(),
                booking.bookingId()
        );

        var result =
                OrderedScheduleConcurrencyTestSupport.execute(
                        fixture.tenantId(),
                        scheduleLock,
                        transactionManager,
                        jdbc,

                        () -> addBlock(fixture),

                        () -> catchThrowable(() ->
                                confirmBooking.execute(
                                        fixture.tenantId(),
                                        booking.bookingId(),
                                        null
                                )
                        )
                );

        assertThat(result.first().id())
                .isNotNull();

        assertThat(result.second())
                .isInstanceOf(
                        BookingConflictException.class
                );

        assertThat(countBlocks(fixture.tenantId()))
                .isEqualTo(1L);

        assertThat(
                bookingStatus(
                        fixture.tenantId(),
                        booking.bookingId()
                )
        ).isNotEqualTo("CONFIRMED");
    }

    @Test
    void bookingCommittedFirstMustPreventWeeklyHoursReduction()
            throws Exception {

        Fixture fixture = createFixture();

        UUID customerId = createCustomer(fixture);

        WeeklyHours original = findWeeklyHours(
                fixture,
                fixture.professionalId()
        );

        var result =
                OrderedScheduleConcurrencyTestSupport.execute(
                        fixture.tenantId(),
                        scheduleLock,
                        transactionManager,
                        jdbc,

                        () -> book(fixture, customerId),

                        () -> catchThrowable(() ->
                                reduceWeeklyHours(fixture, original)
                        )
                );

        assertThat(result.second())
                .isInstanceOfSatisfying(
                        WeeklyHoursBookingConflictException.class,
                        exception -> assertThat(
                                exception.getAffectedBookingIds()
                        ).containsExactly(
                                result.first().id()
                        )
                );

        assertThat(
                availability.findHours(
                        fixture.tenantId(),
                        original.id()
                )
        ).isEqualTo(original);

        assertThat(
                countAppointments(fixture.tenantId())
        ).isEqualTo(1L);
    }

    @Test
    void weeklyHoursReductionCommittedFirstMustPreventBooking()
            throws Exception {

        Fixture fixture = createFixture();

        UUID customerId = createCustomer(fixture);

        WeeklyHours original = findWeeklyHours(
                fixture,
                fixture.professionalId()
        );

        var result =
                OrderedScheduleConcurrencyTestSupport.execute(
                        fixture.tenantId(),
                        scheduleLock,
                        transactionManager,
                        jdbc,

                        () -> reduceWeeklyHours(
                                fixture,
                                original
                        ),

                        () -> catchThrowable(() ->
                                book(fixture, customerId)
                        )
                );

        assertThat(result.first().end())
                .isEqualTo(LocalTime.NOON);

        assertThat(result.second())
                .isInstanceOf(
                        BookingConflictException.class
                );

        assertThat(
                availability.findHours(
                        fixture.tenantId(),
                        original.id()
                ).end()
        ).isEqualTo(LocalTime.NOON);

        assertThat(
                countAppointments(fixture.tenantId())
        ).isZero();
    }

    @Test
    void rescheduleCommittedFirstMustPreventDestinationHoursDeletion()
            throws Exception {

        Fixture fixture = createFixture();

        UUID customerId = createCustomer(fixture);

        // Identificação do administrador responsável.
        UUID changedBy = UUID.randomUUID();

        Booking original = book(
                fixture,
                customerId
        );

        Instant target = fixture.start()
                .plusSeconds(86400);

        WeeklyHours destination = createDestinationHours(
                fixture,
                target
        );

        var result =
                OrderedScheduleConcurrencyTestSupport.execute(
                        fixture.tenantId(),
                        scheduleLock,
                        transactionManager,
                        jdbc,

                        () -> rescheduleBooking.execute(
                                fixture.tenantId(),
                                original.id(),
                                target,
                                changedBy,
                                "Reagendamento concorrente"
                        ),

                        () -> catchThrowable(() ->
                                availability.deleteHours(
                                        fixture.tenantId(),
                                        destination.id()
                                )
                        )
                );

        assertThat(result.first().start())
                .isEqualTo(target);

        assertThat(result.first().scheduleRevision())
                .isEqualTo(
                        original.scheduleRevision() + 1
                );

        assertThat(result.second())
                .isInstanceOfSatisfying(
                        WeeklyHoursBookingConflictException.class,
                        exception -> assertThat(
                                exception.getAffectedBookingIds()
                        ).containsExactly(original.id())
                );

        assertThat(
                availability.findHours(
                        fixture.tenantId(),
                        destination.id()
                )
        ).isEqualTo(destination);

        assertThat(
                persistedBookingStart(
                        fixture.tenantId(),
                        original.id()
                )
        ).isEqualTo(target);

        assertThat(
                countRescheduleHistory(
                        fixture.tenantId(),
                        original.id()
                )
        ).isEqualTo(1L);
    }

    @Test
    void destinationHoursDeletionCommittedFirstMustPreventReschedule()
            throws Exception {

        Fixture fixture = createFixture();

        UUID customerId = createCustomer(fixture);

        // Identificação do administrador responsável.
        UUID changedBy = UUID.randomUUID();

        Booking original = book(
                fixture,
                customerId
        );

        Instant target = fixture.start()
                .plusSeconds(86400);

        WeeklyHours destination = createDestinationHours(
                fixture,
                target
        );

        var result =
                OrderedScheduleConcurrencyTestSupport.execute(
                        fixture.tenantId(),
                        scheduleLock,
                        transactionManager,
                        jdbc,

                        () -> {

                            availability.deleteHours(
                                    fixture.tenantId(),
                                    destination.id()
                            );

                            return destination.id();
                        },

                        () -> catchThrowable(() ->
                                rescheduleBooking.execute(
                                        fixture.tenantId(),
                                        original.id(),
                                        target,
                                        changedBy,
                                        "Reagendamento concorrente"
                                )
                        )
                );

        assertThat(result.second())
                .isInstanceOf(
                        BookingConflictException.class
                );

        assertThat(
                availability.hours(
                        fixture.tenantId(),
                        fixture.professionalId(),
                        destination.dayOfWeek()
                )
        ).isEmpty();

        assertThat(
                persistedBookingStart(
                        fixture.tenantId(),
                        original.id()
                )
        ).isEqualTo(original.start());

        assertThat(
                countRescheduleHistory(
                        fixture.tenantId(),
                        original.id()
                )
        ).isZero();
    }

    @Test
    void tenantScheduleLockMustNotBlockAnotherTenant()
            throws Exception {

        Fixture tenantA = createFixture();

        Fixture tenantB = createFixture();

        UUID customerId = createCustomer(tenantB);

        CountDownLatch firstOperationReady =
                new CountDownLatch(1);

        CountDownLatch releaseFirstOperation =
                new CountDownLatch(1);

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

        try {

            Future<?> first = executor.submit(() ->

                    transactions.executeWithoutResult(status -> {

                        scheduleLock.acquire(
                                tenantA.tenantId()
                        );

                        addBlock(tenantA);

                        firstOperationReady.countDown();

                        awaitSignal(releaseFirstOperation);
                    })
            );

            assertThat(
                    firstOperationReady.await(
                            15,
                            TimeUnit.SECONDS
                    )
            ).isTrue();

            Future<Booking> second = executor.submit(() ->
                    book(tenantB, customerId)
            );

            // Tenant B precisa concluir enquanto A
            // ainda mantém sua transação aberta.
            Booking booking = second.get(
                    15,
                    TimeUnit.SECONDS
            );

            assertThat(first.isDone())
                    .isFalse();

            assertThat(booking.tenantId())
                    .isEqualTo(tenantB.tenantId());

            assertThat(
                    countAppointments(tenantB.tenantId())
            ).isEqualTo(1L);

            releaseFirstOperation.countDown();

            first.get(
                    15,
                    TimeUnit.SECONDS
            );

            assertThat(
                    countBlocks(tenantA.tenantId())
            ).isEqualTo(1L);

            assertThat(
                    countBlocks(tenantB.tenantId())
            ).isZero();

            assertThat(
                    countAppointments(tenantA.tenantId())
            ).isZero();

        } finally {

            releaseFirstOperation.countDown();

            executor.shutdownNow();

            assertThat(
                    executor.awaitTermination(
                            30,
                            TimeUnit.SECONDS
                    )
            ).isTrue();
        }
    }

    @Test
    void confirmationCommittedFirstMustPreventConflictingBlock()
            throws Exception {

        Fixture fixture = createFixture();

        var pending = createPublicBooking(fixture);

        var result =
                OrderedScheduleConcurrencyTestSupport.execute(
                        fixture.tenantId(),
                        scheduleLock,
                        transactionManager,
                        jdbc,

                        () -> confirmBooking.execute(
                                fixture.tenantId(),
                                pending.bookingId(),
                                null
                        ),

                        () -> catchThrowable(() ->
                                addBlock(fixture)
                        )
                );

        assertThat(result.first().status())
                .isEqualTo(BookingStatus.CONFIRMED);

        assertThat(result.second())
                .isInstanceOfSatisfying(
                        TimeBlockBookingConflictException.class,
                        exception -> assertThat(
                                exception.getAffectedBookingIds()
                        ).containsExactly(
                                pending.bookingId()
                        )
                );

        assertThat(
                bookingStatus(
                        fixture.tenantId(),
                        pending.bookingId()
                )
        ).isEqualTo("CONFIRMED");

        assertThat(
                countBlocks(fixture.tenantId())
        ).isZero();
    }

    @Test
    void confirmationBeforeExpirationMustPreventBlockEvenAfterDeadline()
            throws Exception {

        Fixture fixture = createFixture();

        var pending = createPublicBooking(fixture);

        UUID tenantId = fixture.tenantId();
        UUID bookingId = pending.bookingId();

        CountDownLatch releaseConfirmation =
                new CountDownLatch(1);

        CompletableFuture<Integer> confirmationPid =
                new CompletableFuture<>();

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

        try {

            // Define um prazo curto e conhecido para o teste.
            Instant deadline = configureConfirmationDeadline(
                    tenantId,
                    bookingId
            );

            Future<Booking> confirmationFuture =
                    executor.submit(() -> {

                        try {

                            return transactions.execute(status -> {

                                // IMPORTANTE:
                                // Não adquirir o lock manualmente.
                                // O próprio ConfirmBookingUseCase
                                // deve adquirir o lock.

                                Booking confirmed =
                                        confirmBooking.execute(
                                                tenantId,
                                                bookingId,
                                                null
                                        );

                                assertThat(confirmed.status())
                                        .isEqualTo(
                                                BookingStatus.CONFIRMED
                                        );

                                confirmationPid.complete(
                                        PostgresConcurrencyTestSupport
                                                .currentBackendPid(jdbc)
                                );

                                // Mantém a confirmação sem commit.
                                awaitSignal(releaseConfirmation);

                                return confirmed;
                            });

                        } catch (RuntimeException | Error exception) {

                            confirmationPid.completeExceptionally(
                                    exception
                            );

                            throw exception;
                        }
                    });

            int blockerPid = confirmationPid.get(
                    15,
                    TimeUnit.SECONDS
            );

            // Aguarda o vencimento real do prazo no PostgreSQL.
            awaitDatabaseDeadline(deadline);

            // Outra conexão ainda enxerga a versão anterior
            // da reserva, pois a confirmação não realizou commit.
            assertThat(
                    bookingStatus(
                            tenantId,
                            bookingId
                    )
            ).isEqualTo("PENDING_CONFIRMATION");

            assertThat(confirmationFuture.isDone())
                    .isFalse();

            Future<Throwable> blockFuture =
                    executor.submit(() ->
                            catchThrowable(() ->
                                    addBlock(fixture)
                            )
                    );

            // Comprova que a tentativa de bloqueio está
            // aguardando a transação de confirmação.
            PostgresConcurrencyTestSupport.awaitBlockedSessions(
                    jdbc,
                    blockerPid,
                    1,
                    Duration.ofSeconds(10)
            );

            assertThat(blockFuture.isDone())
                    .isFalse();

            // Permite o commit da confirmação.
            releaseConfirmation.countDown();

            Booking confirmed = confirmationFuture.get(
                    15,
                    TimeUnit.SECONDS
            );

            Throwable blockFailure = blockFuture.get(
                    15,
                    TimeUnit.SECONDS
            );

            assertThat(confirmed.status())
                    .isEqualTo(BookingStatus.CONFIRMED);

            assertThat(blockFailure)
                    .isInstanceOfSatisfying(
                            TimeBlockBookingConflictException.class,
                            exception -> assertThat(
                                    exception.getAffectedBookingIds()
                            ).containsExactly(bookingId)
                    );

            assertThat(
                    bookingStatus(
                            tenantId,
                            bookingId
                    )
            ).isEqualTo("CONFIRMED");

            assertThat(
                    countAppointments(tenantId)
            ).isEqualTo(1L);

            assertThat(
                    countBlocks(tenantId)
            ).isZero();

        } finally {

            releaseConfirmation.countDown();

            executor.shutdownNow();

            assertThat(
                    executor.awaitTermination(
                            30,
                            TimeUnit.SECONDS
                    )
            ).isTrue();
        }
    }

    @Test
    void expiredPendingBookingMustNotPreventWeeklyHoursReduction()
            throws Exception {

        Fixture fixture = createFixture();

        var pending = createPublicBooking(fixture);

        expireDeadline(
                fixture.tenantId(),
                pending.bookingId()
        );

        WeeklyHours original = findWeeklyHours(
                fixture,
                fixture.professionalId()
        );

        WeeklyHours updated = reduceWeeklyHours(
                fixture,
                original
        );

        assertThat(updated.end())
                .isEqualTo(LocalTime.NOON);

        assertThat(
                availability.findHours(
                        fixture.tenantId(),
                        original.id()
                ).end()
        ).isEqualTo(LocalTime.NOON);

        assertThatThrownBy(() ->
                confirmBooking.execute(
                        fixture.tenantId(),
                        pending.bookingId(),
                        null
                )
        ).isInstanceOf(
                BookingConflictException.class
        );

        assertThat(
                bookingStatus(
                        fixture.tenantId(),
                        pending.bookingId()
                )
        ).isNotEqualTo("CONFIRMED");
    }

    @Test
    void expiredPendingBookingMustNotPreventWeeklyHoursDeletion()
            throws Exception {

        Fixture fixture = createFixture();

        var pending = createPublicBooking(fixture);

        expireDeadline(
                fixture.tenantId(),
                pending.bookingId()
        );

        WeeklyHours original = findWeeklyHours(
                fixture,
                fixture.professionalId()
        );

        availability.deleteHours(
                fixture.tenantId(),
                original.id()
        );

        assertThat(
                availability.hours(
                        fixture.tenantId(),
                        fixture.professionalId(),
                        original.dayOfWeek()
                )
        ).isEmpty();

        assertThatThrownBy(() ->
                confirmBooking.execute(
                        fixture.tenantId(),
                        pending.bookingId(),
                        null
                )
        ).isInstanceOf(
                BookingConflictException.class
        );

        assertThat(
                bookingStatus(
                        fixture.tenantId(),
                        pending.bookingId()
                )
        ).isNotEqualTo("CONFIRMED");
    }

    @Test
    void validPendingBookingMustPreventWeeklyHoursDeletion()
            throws Exception {

        Fixture fixture = createFixture();

        var pending = createPublicBooking(fixture);

        WeeklyHours original = findWeeklyHours(
                fixture,
                fixture.professionalId()
        );

        assertThatThrownBy(() ->
                availability.deleteHours(
                        fixture.tenantId(),
                        original.id()
                )
        ).isInstanceOfSatisfying(
                WeeklyHoursBookingConflictException.class,
                exception -> assertThat(
                        exception.getAffectedBookingIds()
                ).containsExactly(
                        pending.bookingId()
                )
        );

        assertThat(
                availability.findHours(
                        fixture.tenantId(),
                        original.id()
                )
        ).isEqualTo(original);

        assertThat(
                bookingStatus(
                        fixture.tenantId(),
                        pending.bookingId()
                )
        ).isEqualTo("PENDING_CONFIRMATION");
    }

    // =====================================================
    // HELPERS
    // =====================================================

    private Booking book(
            Fixture fixture,
            UUID customerId
    ) {

        return createBooking.execute(
                fixture.tenantId(),
                customerId,
                fixture.professionalId(),
                fixture.serviceId(),
                fixture.start(),
                "Agendamento concorrente",
                null
        );
    }

    private TimeBlock addBlock(Fixture fixture) {

        return availability.addBlock(
                fixture.tenantId(),
                fixture.professionalId(),
                fixture.start(),
                fixture.start().plusSeconds(3600),
                "Bloqueio concorrente"
        );
    }

    private UUID createCustomer(Fixture fixture) {

        UUID customerId = UUID.randomUUID();

        jdbc.update("""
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
                "Cliente Teste",
                "11999999999"
        );

        return customerId;
    }

    private void expireDeadline(
            UUID tenantId,
            UUID bookingId
    ) {

        int updated = jdbc.update("""
                        UPDATE appointments
                        SET expires_at =
                            clock_timestamp() - INTERVAL '2 minutes'
                        WHERE tenant_id = ?
                          AND id = ?
                          AND status = 'PENDING_CONFIRMATION'
                        """,
                tenantId,
                bookingId
        );

        assertThat(updated)
                .isEqualTo(1);
    }

    private String bookingStatus(
            UUID tenantId,
            UUID bookingId
    ) {

        return jdbc.queryForObject("""
                        SELECT status
                        FROM appointments
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                String.class,
                tenantId,
                bookingId
        );
    }

    private long countAppointments(UUID tenantId) {

        return jdbc.queryForObject("""
                        SELECT COUNT(*)
                        FROM appointments
                        WHERE tenant_id = ?
                        """,
                Long.class,
                tenantId
        );
    }

    private long countBlocks(UUID tenantId) {

        return jdbc.queryForObject("""
                        SELECT COUNT(*)
                        FROM availability_blocks
                        WHERE tenant_id = ?
                        """,
                Long.class,
                tenantId
        );
    }

    private WeeklyHours findWeeklyHours(
            Fixture fixture,
            UUID professionalId
    ) {

        var dayOfWeek = fixture.start()
                .atZone(ZONE)
                .getDayOfWeek();

        var hours = availability.hours(
                fixture.tenantId(),
                professionalId,
                dayOfWeek
        );

        assertThat(hours)
                .hasSize(1);

        return hours.getFirst();
    }

    private WeeklyHours reduceWeeklyHours(
            Fixture fixture,
            WeeklyHours original
    ) {

        return availability.updateHours(
                fixture.tenantId(),
                original.id(),
                original.dayOfWeek(),
                original.start(),
                LocalTime.NOON
        );
    }

    private WeeklyHours createDestinationHours(
            Fixture fixture,
            Instant target
    ) {

        var dayOfWeek = target
                .atZone(ZONE)
                .getDayOfWeek();

        // Expediente geral do estabelecimento.
        availability.addHours(
                fixture.tenantId(),
                null,
                dayOfWeek,
                LocalTime.of(8, 0),
                LocalTime.of(20, 0)
        );

        // Expediente específico do profissional.
        return availability.addHours(
                fixture.tenantId(),
                fixture.professionalId(),
                dayOfWeek,
                LocalTime.of(8, 0),
                LocalTime.of(20, 0)
        );
    }

    private Instant persistedBookingStart(
            UUID tenantId,
            UUID bookingId
    ) {

        return jdbc.queryForObject(
                """
                        SELECT start_at
                        FROM appointments
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                (rs, rowNum) ->
                        rs.getTimestamp("start_at")
                                .toInstant(),
                tenantId,
                bookingId
        );
    }

    private long countRescheduleHistory(
            UUID tenantId,
            UUID bookingId
    ) {

        return jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                        FROM appointment_reschedule_history
                        WHERE tenant_id = ?
                          AND appointment_id = ?
                        """,
                Long.class,
                tenantId,
                bookingId
        );
    }

    private static void awaitSignal(
            CountDownLatch latch
    ) {

        try {

            if (!latch.await(
                    30,
                    TimeUnit.SECONDS
            )) {

                throw new IllegalStateException(
                        "Timeout aguardando sinal de sincronização."
                );
            }

        } catch (InterruptedException exception) {

            Thread.currentThread().interrupt();

            throw new IllegalStateException(
                    "Thread interrompida.",
                    exception
            );
        }
    }

    private Instant configureConfirmationDeadline(
            UUID tenantId,
            UUID bookingId
    ) {

        Instant deadline = jdbc.queryForObject(
                """
                        UPDATE appointments
                        SET expires_at =
                            clock_timestamp() + INTERVAL '10 seconds'
                        WHERE tenant_id = ?
                          AND id = ?
                          AND status = 'PENDING_CONFIRMATION'
                        RETURNING expires_at
                        """,
                (rs, rowNum) ->
                        rs.getTimestamp("expires_at")
                                .toInstant(),
                tenantId,
                bookingId
        );

        assertThat(deadline)
                .isNotNull();

        return deadline;
    }

    private void awaitDatabaseDeadline(
            Instant deadline
    ) throws InterruptedException {

        long startedAt = System.nanoTime();

        long timeout = Duration.ofSeconds(15)
                .toNanos();

        while (System.nanoTime() - startedAt < timeout) {

            Boolean expired = jdbc.queryForObject(
                    """
                            SELECT clock_timestamp() >= ?
                            """,
                    Boolean.class,
                    java.sql.Timestamp.from(deadline)
            );

            if (Boolean.TRUE.equals(expired)) {

                return;
            }

            TimeUnit.MILLISECONDS.sleep(50);
        }

        throw new AssertionError(
                "O prazo da reserva não expirou "
                        + "dentro do tempo esperado."
        );
    }
}
