package com.spaflow.booking.application.usecase;

import com.spaflow.booking.domain.model.Booking;
import com.spaflow.booking.support.PostgresConcurrencyTestSupport;
import com.spaflow.booking.support.PublicBookingIntegrationTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;

class BookingExpirationScheduleConcurrencyIntegrationTest extends PublicBookingIntegrationTestSupport {

    private static final Duration WAIT_TIMEOUT = Duration.ofSeconds(15);

    @Autowired
    private ExpirePendingBookingsUseCase expirePendingBookings;

    @Autowired
    private CreateBookingUseCase createBooking;

    @Autowired
    private RescheduleBookingUseCase rescheduleBooking;

    // =====================================================
    // CT01 - SCHEDULER ANTES DA CRIAÇÃO
    // =====================================================

    @Test
    void schedulerMustReleaseExpiredBookingBeforeCreation()
            throws Exception {

        Fixture fixture = createFixture();

        var original = createPublicBooking(fixture);

        expireDeadline(
                fixture.tenantId(),
                original.bookingId()
        );

        UUID customerId = createCustomer(fixture);

        var result = executeWithBlockedOperation(
                () -> expirePendingBookings.execute(100),
                () -> book(
                        fixture,
                        customerId,
                        fixture.start()
                ),
                false
        );

        assertThat(result.first()).isGreaterThanOrEqualTo(1);

        Booking replacement = result.second();

        assertThat(replacement.id())
                .isNotEqualTo(original.bookingId());

        assertThat(replacement.start())
                .isEqualTo(fixture.start());

        assertExpiredExactlyOnce(
                fixture.tenantId(),
                original.bookingId()
        );

        assertThat(countActiveBookings(fixture))
                .isEqualTo(1L);
    }

    // =====================================================
    // CT02 - CRIAÇÃO ANTES DO SCHEDULER
    // =====================================================

    @Test
    void creationMustExpireBookingWithoutDuplicatingHistory()
            throws Exception {

        Fixture fixture = createFixture();

        var original = createPublicBooking(fixture);

        expireDeadline(
                fixture.tenantId(),
                original.bookingId()
        );

        UUID customerId = createCustomer(fixture);

        var result = executeWithIndependentOperation(
                () -> book(
                        fixture,
                        customerId,
                        fixture.start()
                ),
                () -> expirePendingBookings.execute(100)
        );

        assertThat(result.first().id())
                .isNotEqualTo(original.bookingId());

        assertExpiredExactlyOnce(
                fixture.tenantId(),
                original.bookingId()
        );

        assertThat(countActiveBookings(fixture))
                .isEqualTo(1L);
    }

    // =====================================================
    // CT03 - SCHEDULER ANTES DO REAGENDAMENTO
    // =====================================================

    @Test
    void schedulerMustReleaseDestinationBeforeReschedule()
            throws Exception {

        Fixture fixture = createFixture();

        var destination = createPublicBooking(fixture);

        expireDeadline(
                fixture.tenantId(),
                destination.bookingId()
        );

        UUID customerId = createCustomer(fixture);

        Instant sourceStart = fixture.start()
                .minusSeconds(7200);

        Booking source = book(
                fixture,
                customerId,
                sourceStart
        );

        UUID changedBy = UUID.randomUUID();

        var result = executeWithBlockedOperation(
                () -> expirePendingBookings.execute(100),
                () -> rescheduleBooking.execute(
                        fixture.tenantId(),
                        source.id(),
                        fixture.start(),
                        changedBy,
                        "Reagendamento concorrente"
                ),
                false
        );

        assertThat(result.first())
                .isGreaterThanOrEqualTo(1);

        assertThat(result.second().id())
                .isEqualTo(source.id());

        assertThat(result.second().start())
                .isEqualTo(fixture.start());

        assertThat(result.second().scheduleRevision())
                .isEqualTo(source.scheduleRevision() + 1);

        assertExpiredExactlyOnce(
                fixture.tenantId(),
                destination.bookingId()
        );

        assertThat(countRescheduleHistory(
                fixture.tenantId(),
                source.id()
        )).isEqualTo(1L);

        assertThat(countActiveBookings(fixture))
                .isEqualTo(1L);
    }

    // =====================================================
    // CT04 - REAGENDAMENTO ANTES DO SCHEDULER
    // =====================================================

    @Test
    void rescheduleMustExpireDestinationWithoutDuplicateHistory()
            throws Exception {

        Fixture fixture = createFixture();

        var destination = createPublicBooking(fixture);

        expireDeadline(
                fixture.tenantId(),
                destination.bookingId()
        );

        UUID customerId = createCustomer(fixture);

        Booking source = book(
                fixture,
                customerId,
                fixture.start().minusSeconds(7200)
        );

        UUID changedBy = UUID.randomUUID();

        var result = executeWithIndependentOperation(
                () -> rescheduleBooking.execute(
                        fixture.tenantId(),
                        source.id(),
                        fixture.start(),
                        changedBy,
                        "Reagendamento antes do scheduler"
                ),
                () -> expirePendingBookings.execute(100)
        );

        assertThat(result.first().start())
                .isEqualTo(fixture.start());

        assertThat(result.first().scheduleRevision())
                .isEqualTo(source.scheduleRevision() + 1);

        assertExpiredExactlyOnce(
                fixture.tenantId(),
                destination.bookingId()
        );

        assertThat(countRescheduleHistory(
                fixture.tenantId(),
                source.id()
        )).isEqualTo(1L);

        assertThat(countActiveBookings(fixture))
                .isEqualTo(1L);
    }

    // =====================================================
    // CT05 - ROLLBACK DO SCHEDULER
    // =====================================================

    @Test
    void creationMustRecoverExpiredBookingAfterSchedulerRollback()
            throws Exception {

        Fixture fixture = createFixture();

        var original = createPublicBooking(fixture);

        expireDeadline(
                fixture.tenantId(),
                original.bookingId()
        );

        UUID customerId = createCustomer(fixture);

        var result = executeWithBlockedOperation(
                () -> expirePendingBookings.execute(100),
                () -> book(
                        fixture,
                        customerId,
                        fixture.start()
                ),
                true
        );

        assertThat(result.first())
                .isGreaterThanOrEqualTo(1);

        assertThat(result.second().id())
                .isNotEqualTo(original.bookingId());

        assertExpiredExactlyOnce(
                fixture.tenantId(),
                original.bookingId()
        );

        assertThat(countActiveBookings(fixture))
                .isEqualTo(1L);
    }

    @Test
    void expirationInOneTenantMustNotBlockBookingInAnotherTenant()
            throws Exception {

        Fixture tenantA = createFixture();
        Fixture tenantB = createFixture();

        var expiredBooking = createPublicBooking(tenantA);

        expireDeadline(
                tenantA.tenantId(),
                expiredBooking.bookingId()
        );

        UUID customerB = createCustomer(tenantB);

        var result = executeWithIndependentOperation(
                () -> expirePendingBookings.execute(100),
                () -> book(
                        tenantB,
                        customerB,
                        tenantB.start()
                )
        );

        assertThat(result.first())
                .isGreaterThanOrEqualTo(1);

        Booking bookingB = result.second();

        assertThat(bookingB.tenantId())
                .isEqualTo(tenantB.tenantId());

        assertThat(bookingB.professionalId())
                .isEqualTo(tenantB.professionalId());

        assertThat(bookingB.start())
                .isEqualTo(tenantB.start());

        assertExpiredExactlyOnce(
                tenantA.tenantId(),
                expiredBooking.bookingId()
        );

        assertThat(countActiveBookings(tenantA))
                .isZero();

        assertThat(countActiveBookings(tenantB))
                .isEqualTo(1L);
    }

    @Test
    void rescheduleMustRecoverDestinationAfterSchedulerRollback()
            throws Exception {

        Fixture fixture = createFixture();

        var destination = createPublicBooking(fixture);

        expireDeadline(
                fixture.tenantId(),
                destination.bookingId()
        );

        UUID customerId = createCustomer(fixture);

        Booking source = book(
                fixture,
                customerId,
                fixture.start().minusSeconds(7200)
        );

        UUID changedBy = UUID.randomUUID();

        var result = executeWithBlockedOperation(
                () -> expirePendingBookings.execute(100),
                () -> rescheduleBooking.execute(
                        fixture.tenantId(),
                        source.id(),
                        fixture.start(),
                        changedBy,
                        "Reagendamento após rollback do scheduler"
                ),
                true
        );

        assertThat(result.first())
                .isGreaterThanOrEqualTo(1);

        Booking rescheduled = result.second();

        assertThat(rescheduled.id())
                .isEqualTo(source.id());

        assertThat(rescheduled.start())
                .isEqualTo(fixture.start());

        assertThat(rescheduled.scheduleRevision())
                .isEqualTo(source.scheduleRevision() + 1);

        assertExpiredExactlyOnce(
                fixture.tenantId(),
                destination.bookingId()
        );

        assertThat(countRescheduleHistory(
                fixture.tenantId(),
                source.id()
        )).isEqualTo(1L);

        assertThat(countActiveBookings(fixture))
                .isEqualTo(1L);

        Instant persistedStart = jdbc.queryForObject(
                """
                        SELECT start_at
                          FROM appointments
                         WHERE tenant_id = ?
                           AND id = ?
                        """,
                (rs, rowNum) ->
                        rs.getTimestamp("start_at").toInstant(),
                fixture.tenantId(),
                source.id()
        );

        assertThat(persistedStart)
                .isEqualTo(fixture.start());
    }

    // =====================================================
    // CONCORRÊNCIA COM BLOQUEIO REAL
    // =====================================================

    private <A, B> ConcurrentResult<A, B>
    executeWithBlockedOperation(
            Callable<A> firstOperation,
            Callable<B> secondOperation,
            boolean rollbackFirst
    ) throws Exception {

        CountDownLatch releaseFirst =
                new CountDownLatch(1);

        CompletableFuture<Integer> blockerPid =
                new CompletableFuture<>();

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

        try {

            Future<A> first = executor.submit(
                    () -> executeHoldingTransaction(
                            firstOperation,
                            blockerPid,
                            releaseFirst,
                            rollbackFirst
                    )
            );

            int pid = blockerPid.get(
                    15,
                    TimeUnit.SECONDS
            );

            Future<B> second =
                    executor.submit(secondOperation);

            PostgresConcurrencyTestSupport
                    .awaitBlockedSessions(
                            jdbc,
                            pid,
                            1,
                            WAIT_TIMEOUT
                    );

            assertThat(first.isDone()).isFalse();

            assertThat(second.isDone()).isFalse();

            releaseFirst.countDown();

            return new ConcurrentResult<>(
                    first.get(30, TimeUnit.SECONDS),
                    second.get(30, TimeUnit.SECONDS)
            );

        } finally {

            releaseFirst.countDown();

            shutdown(executor);
        }
    }

    // =====================================================
    // CONCORRÊNCIA SEM BLOQUEIO DO SCHEDULER
    // =====================================================

    private <A, B> ConcurrentResult<A, B>
    executeWithIndependentOperation(
            Callable<A> firstOperation,
            Callable<B> secondOperation
    ) throws Exception {

        CountDownLatch releaseFirst =
                new CountDownLatch(1);

        CompletableFuture<Integer> blockerPid =
                new CompletableFuture<>();

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

        try {

            Future<A> first = executor.submit(
                    () -> executeHoldingTransaction(
                            firstOperation,
                            blockerPid,
                            releaseFirst,
                            false
                    )
            );

            blockerPid.get(
                    15,
                    TimeUnit.SECONDS
            );

            Future<B> second =
                    executor.submit(secondOperation);

            // O scheduler deve concluir enquanto a
            // primeira transação continua aberta.
            B secondResult = second.get(
                    15,
                    TimeUnit.SECONDS
            );

            assertThat(first.isDone()).isFalse();

            releaseFirst.countDown();

            A firstResult = first.get(
                    30,
                    TimeUnit.SECONDS
            );

            return new ConcurrentResult<>(
                    firstResult,
                    secondResult
            );

        } finally {

            releaseFirst.countDown();

            shutdown(executor);
        }
    }

    // =====================================================
    // CONTROLE TRANSACIONAL
    // =====================================================

    private <T> T executeHoldingTransaction(
            Callable<T> operation,
            CompletableFuture<Integer> blockerPid,
            CountDownLatch release,
            boolean rollback
    ) {

        try {

            return transactions.execute(status -> {

                jdbc.execute(
                        "SET LOCAL lock_timeout = '30s'"
                );

                jdbc.execute(
                        "SET LOCAL statement_timeout = '45s'"
                );

                T result = invoke(operation);

                blockerPid.complete(
                        PostgresConcurrencyTestSupport
                                .currentBackendPid(jdbc)
                );

                PostgresConcurrencyTestSupport.awaitLatch(
                        release,
                        Duration.ofSeconds(30)
                );

                if (rollback) {

                    status.setRollbackOnly();
                }

                return result;
            });

        } catch (RuntimeException | Error exception) {

            blockerPid.completeExceptionally(exception);

            throw exception;
        }
    }

    private static <T> T invoke(
            Callable<T> operation
    ) {

        try {

            return operation.call();

        } catch (RuntimeException exception) {

            throw exception;

        } catch (Exception exception) {

            throw new IllegalStateException(
                    "Falha na operação concorrente.",
                    exception
            );
        }
    }

    private static void shutdown(
            ExecutorService executor
    ) throws InterruptedException {

        executor.shutdownNow();

        assertThat(
                executor.awaitTermination(
                        30,
                        TimeUnit.SECONDS
                )
        ).isTrue();
    }

    private record ConcurrentResult<A, B>(
            A first,
            B second
    ) {
    }

    // =====================================================
    // HELPERS DE AGENDAMENTO
    // =====================================================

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
                "Teste de concorrência com scheduler",
                null
        );
    }

    private UUID createCustomer(
            Fixture fixture
    ) {

        UUID customerId = UUID.randomUUID();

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
                "Cliente Concorrência",
                "11999999999"
        );

        return customerId;
    }

    private void expireDeadline(
            UUID tenantId,
            UUID bookingId
    ) {

        int updated = jdbc.update(
                """
                        UPDATE appointments
                           SET expires_at =
                               clock_timestamp()
                               - INTERVAL '2 minutes'
                         WHERE tenant_id = ?
                           AND id = ?
                           AND status = 'PENDING_CONFIRMATION'
                        """,
                tenantId,
                bookingId
        );

        assertThat(updated).isEqualTo(1);
    }

    // =====================================================
    // VALIDAÇÃO DO ESTADO PERSISTIDO
    // =====================================================

    private void assertExpiredExactlyOnce(
            UUID tenantId,
            UUID bookingId
    ) {

        String status = jdbc.queryForObject(
                """
                        SELECT status
                          FROM appointments
                         WHERE tenant_id = ?
                           AND id = ?
                        """,
                String.class,
                tenantId,
                bookingId
        );

        assertThat(status).isEqualTo("EXPIRED");

        Long historyCount = jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                          FROM appointment_status_history
                         WHERE tenant_id = ?
                           AND appointment_id = ?
                           AND previous_status =
                               'PENDING_CONFIRMATION'
                           AND new_status = 'EXPIRED'
                        """,
                Long.class,
                tenantId,
                bookingId
        );

        assertThat(historyCount).isEqualTo(1L);
    }

    private long countActiveBookings(
            Fixture fixture
    ) {

        return jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                          FROM appointments
                         WHERE tenant_id = ?
                           AND professional_id = ?
                           AND status IN (
                               'PENDING_CONFIRMATION',
                               'CONFIRMED'
                           )
                        """,
                Long.class,
                fixture.tenantId(),
                fixture.professionalId()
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
}
