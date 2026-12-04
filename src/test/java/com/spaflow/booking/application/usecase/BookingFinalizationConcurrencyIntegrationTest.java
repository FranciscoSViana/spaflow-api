package com.spaflow.booking.application.usecase;

import com.spaflow.availability.domain.exception.TimeBlockBookingConflictException;
import com.spaflow.availability.domain.exception.WeeklyHoursBookingConflictException;
import com.spaflow.booking.application.port.out.BookingHistoryRepositoryPort;
import com.spaflow.booking.domain.exception.BookingConflictException;
import com.spaflow.booking.domain.model.Booking;
import com.spaflow.booking.domain.model.BookingActorType;
import com.spaflow.booking.domain.model.BookingStatus;
import com.spaflow.booking.support.BookingFinalizationTestSupport;
import com.spaflow.booking.support.PostgresConcurrencyTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;

class BookingFinalizationConcurrencyIntegrationTest extends BookingFinalizationTestSupport {

    private static final Duration WAIT_TIMEOUT = Duration.ofSeconds(15);

    @Autowired
    private BookingHistoryRepositoryPort finalizationHistoryRepository;

    @Test
    void shouldRejectCreationAfterConcurrentCompletion() throws Exception {

        ScheduleScenario scenario = prepareScheduleScenario(65);

        UUID customerId = createCustomer(scenario.base().fixture());

        var result = executeWithBlockedOperation(

                () -> complete(scenario.base()),

                () -> attempt(() ->
                        bookAt(
                                scenario,
                                customerId,
                                scenario.conflictingStart()
                        )
                ),

                false
        );

        assertThat(result.first().status())
                .isEqualTo(BookingStatus.COMPLETED);

        assertThat(result.second().success())
                .isFalse();

        assertThat(result.second().error())
                .isInstanceOf(BookingConflictException.class)
                .hasMessage(
                        "O horário solicitado não está disponível."
                );

        assertThat(reload(scenario.base()))
                .isEqualTo(result.first());

        assertThat(countBookings(scenario))
                .isEqualTo(1);

        // Controle positivo após o buffer.

        Booking allowed = bookAt(
                scenario,
                customerId,
                scenario.freeStart()
        );

        assertThat(allowed.start())
                .isEqualTo(scenario.freeStart());

        assertThat(countBookings(scenario))
                .isEqualTo(2);

        assertFinalizationHistory(scenario.base().booking(), BookingStatus.COMPLETED);
    }

    @Test
    void shouldRejectBlockAfterConcurrentCompletion()
            throws Exception {

        Scenario scenario = prepareScenario(65);

        Instant start = scenario.referenceTime()
                .plus(15, ChronoUnit.MINUTES);

        Instant end = start.plus(
                30,
                ChronoUnit.MINUTES
        );

        assertThat(start)
                .isAfter(scenario.booking().end());

        assertThat(end)
                .isBefore(scenario.booking().occupiedEnd());

        var result = executeWithBlockedOperation(

                () -> complete(scenario),

                () -> attempt(() ->
                        addBlock(
                                scenario,
                                start,
                                end
                        )
                ),

                false
        );

        assertThat(result.first().status())
                .isEqualTo(BookingStatus.COMPLETED);

        assertThat(result.second().success())
                .isFalse();

        assertThat(result.second().error())
                .isInstanceOfSatisfying(
                        TimeBlockBookingConflictException.class,
                        exception -> assertThat(
                                exception.getAffectedBookingIds()
                        ).containsExactly(
                                scenario.booking().id()
                        )
                );

        assertThat(countBlocks(scenario))
                .isZero();

        assertThat(reload(scenario))
                .isEqualTo(result.first());

        assertFinalizationHistory(scenario.booking(), BookingStatus.COMPLETED);
    }

    @Test
    void shouldAllowCreationAfterConcurrentNoShow()
            throws Exception {

        ScheduleScenario scenario =
                prepareScheduleScenario(30);

        Booking original = scenario.base().booking();

        UUID customerId = createCustomer(
                scenario.base().fixture()
        );

        var result = executeWithBlockedOperation(

                () -> markNoShow.execute(
                        original.tenantId(),
                        original.id(),
                        finalizationActorId
                ),

                () -> attempt(() ->
                        bookAt(
                                scenario,
                                customerId,
                                scenario.conflictingStart()
                        )
                ),

                false
        );

        assertThat(result.first().status())
                .isEqualTo(BookingStatus.NO_SHOW);

        assertThat(result.second().error())
                .isNull();

        Booking created = result.second().value();

        assertThat(created).isNotNull();

        assertThat(created.status())
                .isEqualTo(
                        BookingStatus.PENDING_CONFIRMATION
                );

        assertThat(created.start())
                .isEqualTo(scenario.conflictingStart());

        assertThat(created.occupiedStart())
                .isBefore(original.occupiedEnd());

        assertThat(created.occupiedEnd())
                .isAfter(original.occupiedStart());

        assertThat(reload(scenario.base()))
                .isEqualTo(result.first());

        assertThat(reloadBooking(created).start())
                .isEqualTo(scenario.conflictingStart());

        assertThat(countBookings(scenario))
                .isEqualTo(2);

        assertFinalizationHistory(scenario.base().booking(), BookingStatus.NO_SHOW);
    }

    @Test
    void shouldAllowRescheduleAfterConcurrentNoShow()
            throws Exception {

        ScheduleScenario scenario =
                prepareScheduleScenario(30);

        Booking original = scenario.base().booking();

        Booking candidate =
                createCandidateForNextDay(scenario);

        UUID changedBy = UUID.randomUUID();

        var result = executeWithBlockedOperation(

                () -> markNoShow.execute(
                        original.tenantId(),
                        original.id(),
                        finalizationActorId
                ),

                () -> attempt(() ->
                        rescheduleAt(
                                candidate,
                                scenario.conflictingStart(),
                                changedBy
                        )
                ),

                false
        );

        assertThat(result.first().status())
                .isEqualTo(BookingStatus.NO_SHOW);

        assertThat(result.second().error())
                .isNull();

        Booking rescheduled =
                result.second().value();

        assertThat(rescheduled).isNotNull();

        assertRescheduledCandidate(
                candidate,
                rescheduled,
                scenario.conflictingStart()
        );

        assertThat(rescheduled.occupiedStart())
                .isBefore(original.occupiedEnd());

        assertThat(rescheduled.occupiedEnd())
                .isAfter(original.occupiedStart());

        assertThat(reload(scenario.base()))
                .isEqualTo(result.first());

        assertThat(countBookings(scenario))
                .isEqualTo(2);

        assertFinalizationHistory(scenario.base().booking(), BookingStatus.NO_SHOW);
    }

    @Test
    void shouldPreserveOccupancyWhenConcurrentNoShowRollsBack()
            throws Exception {

        ScheduleScenario scenario =
                prepareScheduleScenario(30);

        Booking original = scenario.base().booking();

        UUID customerId = createCustomer(
                scenario.base().fixture()
        );

        var result = executeWithBlockedOperation(

                () -> markNoShow.execute(
                        original.tenantId(),
                        original.id(),
                        finalizationActorId
                ),

                () -> attempt(() ->
                        bookAt(
                                scenario,
                                customerId,
                                scenario.conflictingStart()
                        )
                ),

                true
        );

        // Estado retornado dentro da transação
        // que posteriormente sofreu rollback.

        assertThat(result.first().status())
                .isEqualTo(BookingStatus.NO_SHOW);

        assertThat(result.second().success())
                .isFalse();

        assertThat(result.second().error())
                .isInstanceOf(BookingConflictException.class)
                .hasMessage(
                        "O horário solicitado não está disponível."
                );

        Booking persisted = reload(scenario.base());

        assertThat(persisted)
                .isEqualTo(original);

        assertThat(persisted.status())
                .isEqualTo(BookingStatus.CONFIRMED);

        assertThat(countBookings(scenario))
                .isEqualTo(1);

        assertNoFinalizationHistory(scenario.base().booking());
    }

    @Test
    void shouldPreserveOccupancyWhenConcurrentCompletionRollsBack()
            throws Exception {

        Scenario scenario = prepareScenario(65);

        Booking original = scenario.booking();

        Instant start = scenario.referenceTime()
                .plus(15, ChronoUnit.MINUTES);

        Instant end = start.plus(
                30,
                ChronoUnit.MINUTES
        );

        var result = executeWithBlockedOperation(

                () -> complete(scenario),

                () -> attempt(() ->
                        addBlock(
                                scenario,
                                start,
                                end
                        )
                ),

                true
        );

        assertThat(result.first().status())
                .isEqualTo(BookingStatus.COMPLETED);

        assertThat(result.second().success())
                .isFalse();

        assertThat(result.second().error())
                .isInstanceOfSatisfying(
                        TimeBlockBookingConflictException.class,
                        exception -> assertThat(
                                exception.getAffectedBookingIds()
                        ).containsExactly(original.id())
                );

        Booking persisted = reload(scenario);

        assertThat(persisted)
                .isEqualTo(original);

        assertThat(persisted.status())
                .isEqualTo(BookingStatus.CONFIRMED);

        assertThat(countBlocks(scenario))
                .isZero();

        assertNoFinalizationHistory(scenario.booking());
    }

    @Test
    void shouldAllowOnlyOneConcurrentNoShow() throws Exception {
        Scenario scenario = prepareScenario(30);
        assertCompetingFinalizations(scenario, BookingStatus.NO_SHOW, false);
    }

    @Test
    void shouldRejectNoShowAfterConcurrentCompletion() throws Exception {
        assertCompetingFinalizations(prepareScenario(65), BookingStatus.COMPLETED, false);
    }

    @Test
    void shouldRejectCompletionAfterConcurrentNoShow() throws Exception {
        assertCompetingFinalizations(prepareScenario(65), BookingStatus.NO_SHOW, true);
    }

    private void assertCompetingFinalizations(
            Scenario scenario,
            BookingStatus winner,
            boolean secondCompletes
    ) throws Exception {

        Booking original = scenario.booking();

        var result = executeWithBlockedOperation(

                () -> winner == BookingStatus.COMPLETED
                        ? complete(scenario)
                        : markNoShow(scenario),

                () -> attempt(() -> secondCompletes
                        ? completeBooking.execute(
                        original.tenantId(),
                        original.id(),
                        finalizationActorId
                )
                        : markNoShow.execute(
                        original.tenantId(),
                        original.id(),
                        finalizationActorId
                )),

                false
        );

        assertThat(result.first().status())
                .isEqualTo(winner);

        assertThat(result.second().error())
                .isInstanceOf(BookingConflictException.class)
                .hasMessage(
                        secondCompletes
                                ? "Somente agendamentos confirmados podem ser concluídos."
                                : "Somente agendamentos confirmados podem ser marcados como ausência."
                );

        assertThat(reload(scenario))
                .isEqualTo(result.first());

        assertFinalizationHistory(
                original,
                winner
        );
    }

    @Test
    void shouldRejectRescheduleAfterConcurrentCompletion() throws Exception {
        ScheduleScenario scenario = prepareScheduleScenario(65);
        Booking candidate = createCandidateForNextDay(scenario);
        UUID actor = UUID.randomUUID();
        var result = executeWithBlockedOperation(
                () -> complete(scenario.base()),
                () -> attempt(() -> rescheduleAt(candidate, scenario.conflictingStart(), actor)),
                false);
        assertThat(result.first().status()).isEqualTo(BookingStatus.COMPLETED);
        assertThat(result.second().error()).isInstanceOf(BookingConflictException.class)
                .hasMessage("O novo horário não está disponível.");
        assertThat(reloadBooking(candidate)).isEqualTo(candidate);
        assertThat(countRescheduleHistory(candidate)).isZero();
        assertThat(reload(scenario.base())).isEqualTo(result.first());
        assertFinalizationHistory(scenario.base().booking(), BookingStatus.COMPLETED);
    }

    @Test
    void shouldRejectWeeklyReductionAfterConcurrentCompletion() throws Exception {
        assertConcurrentWeeklyReduction(65, true);
    }

    @Test
    void shouldAllowWeeklyReductionAfterConcurrentNoShow() throws Exception {
        assertConcurrentWeeklyReduction(30, false);
    }

    private void assertConcurrentWeeklyReduction(int minutesSinceStart, boolean completion)
            throws Exception {
        ScheduleScenario scenario = prepareScheduleScenario(minutesSinceStart);
        Booking original = scenario.base().booking();
        var hours = scenario.professionalHours();
        LocalTime proposedEnd = scenario.conflictingStart().atZone(scenario.offset()).toLocalTime();
        var result = executeWithBlockedOperation(
                () -> completion ? complete(scenario.base())
                        : markNoShow.execute(original.tenantId(), original.id(), finalizationActorId),
                () -> attempt(() -> availability.updateHours(hours.tenantId(), hours.id(),
                        hours.dayOfWeek(), hours.start(), proposedEnd)), false);
        BookingStatus expected = completion ? BookingStatus.COMPLETED : BookingStatus.NO_SHOW;
        assertThat(result.first().status()).isEqualTo(expected);
        if (completion) {
            assertThat(result.second().error()).isInstanceOf(WeeklyHoursBookingConflictException.class);
            assertThat(availability.findHours(hours.tenantId(), hours.id())).isEqualTo(hours);
        } else {
            assertThat(result.second().error()).isNull();
            assertThat(result.second().value().end()).isEqualTo(proposedEnd);
            assertThat(availability.findHours(hours.tenantId(), hours.id())).isEqualTo(result.second().value());
        }
        assertThat(reload(scenario.base())).isEqualTo(result.first());
        assertFinalizationHistory(original, expected);
    }

    @Test
    void shouldFinalizeDifferentTenantsWithoutWaitingForFirstCommit() throws Exception {
        Scenario first = prepareScenario(65);
        Scenario second = prepareScenario(65);
        assertThat(first.booking().tenantId()).isNotEqualTo(second.booking().tenantId());
        CountDownLatch release = new CountDownLatch(1);
        CompletableFuture<Booking> uncommitted = new CompletableFuture<>();
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<Booking> firstFuture = executor.submit(() -> {
                try {
                    TransactionTemplate tx = new TransactionTemplate(transactionManager);
                    tx.setTimeout(60);
                    return tx.execute(status -> {
                        Booking completed = complete(first);
                        uncommitted.complete(completed);
                        PostgresConcurrencyTestSupport.awaitLatch(release, Duration.ofSeconds(30));
                        return completed;
                    });
                } catch (RuntimeException | Error error) {
                    uncommitted.completeExceptionally(error);
                    throw error;
                }
            });
            Booking firstResult = uncommitted.get(15, TimeUnit.SECONDS);
            Future<Booking> secondFuture = executor.submit(() -> complete(second));
            Booking secondResult = secondFuture.get(15, TimeUnit.SECONDS);
            assertThat(firstFuture.isDone()).isFalse();
            assertThat(reload(first)).isEqualTo(first.booking());
            assertThat(reload(second)).isEqualTo(secondResult);
            assertFinalizationHistory(second.booking(), BookingStatus.COMPLETED);
            release.countDown();
            assertThat(firstFuture.get(30, TimeUnit.SECONDS)).isEqualTo(firstResult);
            assertThat(reload(first)).isEqualTo(firstResult);
            assertFinalizationHistory(first.booking(), BookingStatus.COMPLETED);
        } finally {
            release.countDown();
            executor.shutdownNow();
            if (!executor.awaitTermination(30, TimeUnit.SECONDS)) {
                throw new IllegalStateException("As tarefas concorrentes não terminaram.");
            }
        }
    }

    @Test
    void shouldPersistOnlyWinningAdministratorWhenBothComplete()
            throws Exception {

        assertFinalizationCompetition(
                BookingStatus.COMPLETED,
                BookingStatus.COMPLETED,
                false
        );
    }

    @Test
    void shouldPersistOnlyWinningAdministratorWhenBothMarkNoShow()
            throws Exception {

        assertFinalizationCompetition(
                BookingStatus.NO_SHOW,
                BookingStatus.NO_SHOW,
                false
        );
    }

    @Test
    void shouldPersistCompletionActorWhenCompletionWinsAgainstNoShow()
            throws Exception {

        assertFinalizationCompetition(
                BookingStatus.COMPLETED,
                BookingStatus.NO_SHOW,
                false
        );
    }

    @Test
    void shouldPersistNoShowActorWhenNoShowWinsAgainstCompletion()
            throws Exception {

        assertFinalizationCompetition(
                BookingStatus.NO_SHOW,
                BookingStatus.COMPLETED,
                false
        );
    }

    @Test
    void shouldAllowSecondAdministratorToCompleteAfterFirstCompletionRollback()
            throws Exception {

        assertFinalizationCompetition(
                BookingStatus.COMPLETED,
                BookingStatus.COMPLETED,
                true
        );
    }

    @Test
    void shouldAllowSecondAdministratorToMarkNoShowAfterFirstNoShowRollback()
            throws Exception {

        assertFinalizationCompetition(
                BookingStatus.NO_SHOW,
                BookingStatus.NO_SHOW,
                true
        );
    }

    @Test
    void shouldAllowNoShowAfterConcurrentCompletionRollback()
            throws Exception {

        assertFinalizationCompetition(
                BookingStatus.COMPLETED,
                BookingStatus.NO_SHOW,
                true
        );
    }

    @Test
    void shouldAllowCompletionAfterConcurrentNoShowRollback()
            throws Exception {

        assertFinalizationCompetition(
                BookingStatus.NO_SHOW,
                BookingStatus.COMPLETED,
                true
        );
    }

    private <A, B> ConcurrentResult<A, B> executeWithBlockedOperation(
            Supplier<A> firstOperation,
            Callable<B> secondOperation,
            boolean rollbackFirst
    ) throws Exception {

        return executeWithBlockedOperation(
                firstOperation,
                secondOperation,
                rollbackFirst,
                () -> {
                }
        );
    }

    private <A, B> ConcurrentResult<A, B> executeWithBlockedOperation(
            Supplier<A> firstOperation,
            Callable<B> secondOperation,
            boolean rollbackFirst,
            Runnable whileBlocked
    ) throws Exception {

        CountDownLatch releaseFirst =
                new CountDownLatch(1);

        CompletableFuture<Integer> blockerPid =
                new CompletableFuture<>();

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

        try {

            Future<A> first = executor.submit(() -> {

                try {

                    TransactionTemplate transaction =
                            new TransactionTemplate(
                                    transactionManager
                            );

                    transaction.setTimeout(60);

                    return transaction.execute(status -> {

                        jdbc.execute(
                                "SET LOCAL lock_timeout = '20s'"
                        );

                        jdbc.execute(
                                "SET LOCAL statement_timeout = '30s'"
                        );

                        // Não adquirir manualmente o lock.
                        // O caso de uso deve adquirir seu próprio lock.

                        A result = firstOperation.get();

                        int pid =
                                PostgresConcurrencyTestSupport
                                        .currentBackendPid(jdbc);

                        blockerPid.complete(pid);

                        PostgresConcurrencyTestSupport.awaitLatch(
                                releaseFirst,
                                Duration.ofSeconds(30)
                        );

                        if (rollbackFirst) {
                            status.setRollbackOnly();
                        }

                        return result;
                    });

                } catch (RuntimeException | Error exception) {

                    blockerPid.completeExceptionally(exception);

                    throw exception;
                }
            });

            int pid = blockerPid.get(
                    15,
                    TimeUnit.SECONDS
            );

            Future<B> second =
                    executor.submit(secondOperation);

            // Confirmar que a segunda sessão está
            // realmente bloqueada no PostgreSQL.

            PostgresConcurrencyTestSupport.awaitBlockedSessions(
                    jdbc,
                    pid,
                    1,
                    WAIT_TIMEOUT
            );

            assertThat(first.isDone()).isFalse();

            assertThat(second.isDone()).isFalse();

            // Executa as verificações enquanto a primeira
            // transação permanece aberta e a segunda bloqueada.

            whileBlocked.run();

            assertThat(first.isDone()).isFalse();

            assertThat(second.isDone()).isFalse();

            releaseFirst.countDown();

            A firstResult = first.get(
                    30,
                    TimeUnit.SECONDS
            );

            B secondResult = second.get(
                    30,
                    TimeUnit.SECONDS
            );

            return new ConcurrentResult<>(
                    firstResult,
                    secondResult
            );

        } finally {

            releaseFirst.countDown();

            executor.shutdownNow();

            if (!executor.awaitTermination(
                    30,
                    TimeUnit.SECONDS
            )) {

                throw new IllegalStateException(
                        "As tarefas concorrentes não terminaram."
                );
            }
        }
    }

    private record ConcurrentResult<A, B>(
            A first,
            B second
    ) {
    }

    private <T> Attempt<T> attempt(
            Supplier<T> operation
    ) {

        try {

            return new Attempt<>(
                    operation.get(),
                    null
            );

        } catch (RuntimeException exception) {

            return new Attempt<>(
                    null,
                    exception
            );
        }
    }

    private record Attempt<T>(T value, RuntimeException error) {

        boolean success() {
            return error == null;
        }
    }

    private Booking executeFinalizationAs(
            Booking booking,
            BookingStatus targetStatus,
            UUID actorId
    ) {

        return switch (targetStatus) {

            case COMPLETED -> completeBooking.execute(
                    booking.tenantId(),
                    booking.id(),
                    actorId
            );

            case NO_SHOW -> markNoShow.execute(
                    booking.tenantId(),
                    booking.id(),
                    actorId
            );

            default -> throw new IllegalArgumentException(
                    "Status de finalização inválido: "
                            + targetStatus
            );
        };
    }

    private Instant competitionFinalizationBoundary(
            Booking booking,
            BookingStatus targetStatus
    ) {

        return switch (targetStatus) {

            case COMPLETED -> booking.end();

            case NO_SHOW -> booking.start().plus(
                    15,
                    ChronoUnit.MINUTES
            );

            default -> throw new IllegalArgumentException(
                    "Status de finalização inválido: "
                            + targetStatus
            );
        };
    }

    private Instant competitionDatabaseNow() {

        return jdbc.queryForObject(
                "SELECT clock_timestamp()",
                (rs, rowNum) -> rs.getTimestamp(1)
                        .toInstant()
        );
    }

    private String expectedFinalizationConflictMessage(
            BookingStatus targetStatus
    ) {

        return switch (targetStatus) {

            case COMPLETED -> "Somente agendamentos confirmados podem ser concluídos.";

            case NO_SHOW -> "Somente agendamentos confirmados podem ser marcados como ausência.";

            default -> throw new IllegalArgumentException(
                    "Status de finalização inválido: "
                            + targetStatus
            );
        };
    }

    private void assertFinalizationCompetition(
            BookingStatus firstTarget,
            BookingStatus secondTarget,
            boolean rollbackFirst
    ) throws Exception {

        // =====================================================
        // 1. PREPARAÇÃO DO CENÁRIO
        // =====================================================

        Scenario scenario = prepareScenario(65);

        Booking original = scenario.booking();

        UUID firstActor = UUID.randomUUID();

        UUID secondActor = UUID.randomUUID();

        assertThat(firstActor)
                .isNotEqualTo(secondActor);

        assertThat(original.status())
                .isEqualTo(BookingStatus.CONFIRMED);

        Instant lowerBound = competitionDatabaseNow();

        // As duas operações precisam de estar temporalmente
        // elegíveis antes da disputa.

        assertThat(lowerBound)
                .isAfterOrEqualTo(
                        competitionFinalizationBoundary(
                                original,
                                firstTarget
                        )
                );

        assertThat(lowerBound)
                .isAfterOrEqualTo(
                        competitionFinalizationBoundary(
                                original,
                                secondTarget
                        )
                );

        var historyBefore = List.copyOf(
                finalizationHistoryRepository.findByBookingId(
                        original.tenantId(),
                        original.id()
                )
        );

        assertNoFinalizationHistory(original);

        // =====================================================
        // 2. EXECUÇÃO CONCORRENTE
        // =====================================================

        var result = executeWithBlockedOperation(

                () -> executeFinalizationAs(
                        original,
                        firstTarget,
                        firstActor
                ),

                () -> attempt(() ->
                        executeFinalizationAs(
                                original,
                                secondTarget,
                                secondActor
                        )
                ),

                rollbackFirst,

                () -> {

                    // Outra sessão não pode visualizar
                    // alterações ainda não confirmadas.

                    Booking externallyVisible =
                            reload(scenario);

                    assertThat(externallyVisible)
                            .isEqualTo(original);

                    assertThat(externallyVisible.status())
                            .isEqualTo(
                                    BookingStatus.CONFIRMED
                            );

                    var externallyVisibleHistory =
                            finalizationHistoryRepository
                                    .findByBookingId(
                                            original.tenantId(),
                                            original.id()
                                    );

                    assertThat(externallyVisibleHistory)
                            .containsExactlyElementsOf(
                                    historyBefore
                            );
                }
        );

        Instant upperBound = competitionDatabaseNow();

        // =====================================================
        // 3. VALIDAÇÃO DA PRIMEIRA OPERAÇÃO
        // =====================================================

        Booking firstResult = result.first();

        assertThat(firstResult)
                .isNotNull();

        assertThat(firstResult.status())
                .isEqualTo(firstTarget);

        assertThat(firstResult)
                .usingRecursiveComparison()
                .ignoringFields(
                        "status",
                        "updatedAt"
                )
                .isEqualTo(original);

        assertThat(firstResult.updatedAt())
                .isBetween(
                        lowerBound,
                        upperBound
                );

        // =====================================================
        // 4. IDENTIFICAÇÃO DO RESULTADO VENCEDOR
        // =====================================================

        Booking expectedPersisted;

        BookingStatus expectedStatus;

        UUID winningActor;

        UUID losingActor;

        if (rollbackFirst) {

            // A primeira operação foi revertida.
            // A segunda precisa de conseguir finalizar.

            assertThat(result.second().success())
                    .isTrue();

            assertThat(result.second().error())
                    .isNull();

            assertThat(result.second().value())
                    .isNotNull();

            expectedPersisted =
                    result.second().value();

            expectedStatus = secondTarget;

            winningActor = secondActor;

            losingActor = firstActor;

            assertThat(expectedPersisted.status())
                    .isEqualTo(secondTarget);

            assertThat(expectedPersisted.updatedAt())
                    .isAfterOrEqualTo(
                            firstResult.updatedAt()
                    );

        } else {

            // A primeira operação realizou commit.
            // A segunda deve encontrar um estado terminal.

            assertThat(result.second().success())
                    .isFalse();

            assertThat(result.second().value())
                    .isNull();

            assertThat(result.second().error())
                    .isInstanceOf(
                            BookingConflictException.class
                    )
                    .hasMessage(
                            expectedFinalizationConflictMessage(
                                    secondTarget
                            )
                    );

            expectedPersisted = firstResult;

            expectedStatus = firstTarget;

            winningActor = firstActor;

            losingActor = secondActor;
        }

        // =====================================================
        // 5. VALIDAÇÃO DO ESTADO PERSISTIDO
        // =====================================================

        Booking persisted = reload(scenario);

        assertThat(persisted)
                .isEqualTo(expectedPersisted);

        assertThat(persisted.status())
                .isEqualTo(expectedStatus);

        assertThat(persisted)
                .usingRecursiveComparison()
                .ignoringFields(
                        "status",
                        "updatedAt"
                )
                .isEqualTo(original);

        assertThat(persisted.scheduleRevision())
                .isEqualTo(
                        original.scheduleRevision()
                );

        assertThat(persisted.updatedAt())
                .isBetween(
                        lowerBound,
                        upperBound
                );

        assertThat(persisted.updatedAt())
                .isAfterOrEqualTo(
                        competitionFinalizationBoundary(
                                original,
                                expectedStatus
                        )
                );

        // =====================================================
        // 6. VALIDAÇÃO DO HISTÓRICO
        // =====================================================

        var historyAfter =
                finalizationHistoryRepository.findByBookingId(
                        original.tenantId(),
                        original.id()
                );

        assertThat(historyAfter)
                .hasSize(
                        historyBefore.size() + 1
                );

        // Todos os registros anteriores devem permanecer.

        assertThat(historyAfter)
                .containsAll(historyBefore);

        var finalizations = historyAfter.stream()
                .filter(history ->
                        history.newStatus()
                                == BookingStatus.COMPLETED
                                || history.newStatus()
                                == BookingStatus.NO_SHOW
                )
                .toList();

        assertThat(finalizations)
                .hasSize(1);

        var transition = finalizations.getFirst();

        assertThat(transition.tenantId())
                .isEqualTo(
                        original.tenantId()
                );

        assertThat(transition.bookingId())
                .isEqualTo(
                        original.id()
                );

        assertThat(transition.previousStatus())
                .isEqualTo(
                        BookingStatus.CONFIRMED
                );

        assertThat(transition.newStatus())
                .isEqualTo(expectedStatus);

        assertThat(transition.actorType())
                .isEqualTo(
                        BookingActorType.ADMIN_USER
                );

        assertThat(transition.changedBy())
                .isEqualTo(winningActor)
                .isNotEqualTo(losingActor);

        assertThat(transition.actorCustomerId())
                .isNull();

        assertThat(transition.reason())
                .isNull();

        assertThat(transition.changedAt())
                .isEqualTo(
                        persisted.updatedAt()
                );

        assertThat(
                transition.changedAt().getNano() % 1_000
        ).isZero();

        // Nenhum registro adicional do administrador
        // perdedor pode permanecer após a disputa.

        assertThat(finalizations)
                .noneMatch(history ->
                        losingActor.equals(
                                history.changedBy()
                        )
                );

        // =====================================================
        // 7. PROTEÇÃO CONTRA NOVAS FINALIZAÇÕES
        // =====================================================

        UUID thirdActor = UUID.randomUUID();

        var repeatedCompletion = attempt(() ->
                executeFinalizationAs(
                        persisted,
                        BookingStatus.COMPLETED,
                        thirdActor
                )
        );

        assertThat(repeatedCompletion.error())
                .isInstanceOf(
                        BookingConflictException.class
                )
                .hasMessage(
                        expectedFinalizationConflictMessage(
                                BookingStatus.COMPLETED
                        )
                );

        var repeatedNoShow = attempt(() ->
                executeFinalizationAs(
                        persisted,
                        BookingStatus.NO_SHOW,
                        thirdActor
                )
        );

        assertThat(repeatedNoShow.error())
                .isInstanceOf(
                        BookingConflictException.class
                )
                .hasMessage(
                        expectedFinalizationConflictMessage(
                                BookingStatus.NO_SHOW
                        )
                );

        // =====================================================
        // 8. VALIDAÇÃO FINAL
        // =====================================================

        assertThat(reload(scenario))
                .isEqualTo(persisted);

        assertThat(
                finalizationHistoryRepository.findByBookingId(
                        original.tenantId(),
                        original.id()
                )
        ).containsExactlyElementsOf(historyAfter);
    }
}
