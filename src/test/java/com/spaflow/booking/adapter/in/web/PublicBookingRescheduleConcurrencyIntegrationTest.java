package com.spaflow.booking.adapter.in.web;

import com.spaflow.booking.application.port.out.*;
import com.spaflow.booking.application.usecase.*;
import com.spaflow.booking.domain.exception.BookingConflictException;
import com.spaflow.booking.domain.model.*;
import com.spaflow.booking.support.PostgresConcurrencyTestSupport;
import com.spaflow.booking.support.PublicBookingIntegrationTestSupport;
import com.spaflow.shared.support.MutableClock;
import com.spaflow.shared.support.MutableClockTestConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MvcResult;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

@Import(MutableClockTestConfiguration.class)
@TestPropertySource(properties = {
        "spaflow.security.rate-limit.policies[BOOKING_ACCESS_RESCHEDULE_IP].limit=30",
        "spaflow.security.rate-limit.policies[BOOKING_ACCESS_RESCHEDULE_IP].window=PT1H",
        "spaflow.security.rate-limit.policies[BOOKING_ACCESS_RESCHEDULE_BOOKING].limit=20",
        "spaflow.security.rate-limit.policies[BOOKING_ACCESS_RESCHEDULE_BOOKING].window=PT1H"
})
class PublicBookingRescheduleConcurrencyIntegrationTest extends PublicBookingIntegrationTestSupport {

    private static final Duration TIMEOUT = Duration.ofSeconds(15);

    private static final String CROSS_CANCEL_POLICY = "BOOKING_ACCESS_CANCEL_BOOKING";

    private static final String CROSS_RESCHEDULE_POLICY = "BOOKING_ACCESS_RESCHEDULE_BOOKING";

    @Autowired
    private PublicBookingAccessTokenRepositoryPort tokens;

    @Autowired
    private PublicBookingAccessTokenCryptoService crypto;

    @Autowired
    private RescheduleBookingUseCase adminReschedule;

    @Autowired
    private BookingRepositoryPort bookingRepository;

    @Autowired
    private BookingPolicyRepositoryPort bookingPolicies;

    @Autowired
    private MutableClock mutableClock;

    @Autowired
    private ExpireProfessionalPendingBookingsUseCase expirationUseCase;

    @Autowired
    private CancelPublicBookingUseCase publicCancellation;

    @Autowired
    private ReschedulePublicBookingUseCase publicReschedule;

    @Autowired
    private BookingRescheduleHistoryRepositoryPort rescheduleHistoryRepository;

    @Autowired
    private CancelBookingUseCase adminCancellation;

    @Autowired
    private BookingHistoryRepositoryPort statusHistoryRepository;

    @Autowired
    private PublicBookingRescheduleIdempotencyRepositoryPort rescheduleIdempotencyRepository;

    private Fixture fixture;

    private PublicBookingFixture booking;

    private Instant originalStart;

    private Instant targetA;

    private Instant targetB;

    private String tokenA;

    private String tokenB;

    @BeforeEach
    void prepareBooking() throws Exception {

        mutableClock.reset();

        fixture = createFixture();

        booking = createPublicBooking(fixture);

        originalStart = fixture.start();

        targetA = originalStart.plus(
                1,
                ChronoUnit.HOURS
        );

        targetB = originalStart.plus(
                2,
                ChronoUnit.HOURS
        );

        int updated = jdbc.update(
                """
                        UPDATE appointments
                           SET status = 'CONFIRMED',
                               updated_at = clock_timestamp()
                         WHERE tenant_id = ?
                           AND id = ?
                        """,
                booking.tenantId(),
                booking.bookingId()
        );

        assertThat(updated).isEqualTo(1);

        tokenA = issueToken();
        tokenB = issueToken();

        assertThat(tokenA).isNotEqualTo(tokenB);

        assertThat(currentRevision()).isZero();
    }

    @AfterEach
    void resetMutableClock() {

        mutableClock.reset();
    }

    // =====================================================
    // MESMA CHAVE E MESMO CONTEÚDO
    // =====================================================

    @Test
    void concurrentIdenticalRequestsMustExecuteOnlyOnce()
            throws Exception {

        UUID key = UUID.randomUUID();

        List<MvcResult> results = executeConcurrently(
                () -> reschedule(tokenA, key, targetA),
                () -> reschedule(tokenB, key, targetA)
        );

        assertThat(results)
                .extracting(
                        result -> result.getResponse()
                                .getStatus()
                )
                .containsExactly(200, 200);

        boolean replayA = isReplayed(results.get(0));

        boolean replayB = isReplayed(results.get(1));

        assertThat(List.of(replayA, replayB))
                .containsExactlyInAnyOrder(false, true);

        for (MvcResult result : results) {

            var response = mapper.readTree(
                    result.getResponse()
                            .getContentAsString()
            );

            assertThat(
                    response.get("scheduleRevision").asLong()
            ).isEqualTo(1L);

            assertThat(
                    response.get("start").stringValue()
            ).isEqualTo(targetA.toString());
        }

        assertSingleMutation();

        assertThat(currentStart())
                .isEqualTo(targetA);
    }

    // =====================================================
    // CHAVES DIFERENTES E MESMA REVISÃO
    // =====================================================

    @Test
    void concurrentDifferentKeysMustHaveOnlyOneWinner()
            throws Exception {

        UUID keyA = UUID.randomUUID();

        UUID keyB = UUID.randomUUID();

        List<MvcResult> results = executeConcurrently(
                () -> reschedule(tokenA, keyA, targetA),
                () -> reschedule(tokenB, keyB, targetB)
        );

        assertSingleWinner(results);

        assertSingleMutation();
    }

    // =====================================================
    // MESMA CHAVE E CONTEÚDOS DIFERENTES
    // =====================================================

    @Test
    void concurrentSameKeyWithDifferentPayloadMustConflict()
            throws Exception {

        UUID key = UUID.randomUUID();

        List<MvcResult> results = executeConcurrently(
                () -> reschedule(tokenA, key, targetA),
                () -> reschedule(tokenB, key, targetB)
        );

        assertSingleWinner(results);

        assertSingleMutation();
    }

    @Test
    void administrativeRescheduleMustInvalidateWaitingPublicRequest()
            throws Exception {

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

        CompletableFuture<Integer> blockingPid =
                new CompletableFuture<>();

        CountDownLatch releaseAdmin =
                new CountDownLatch(1);

        UUID actorId = UUID.randomUUID();

        Future<?> administrator = executor.submit(() -> {

            try {

                transactions.executeWithoutResult(transaction -> {

                    Booking updated = adminReschedule.execute(
                            booking.tenantId(),
                            booking.bookingId(),
                            targetA,
                            actorId,
                            "Reagendamento administrativo"
                    );

                    assertThat(updated.scheduleRevision())
                            .isEqualTo(1L);

                    blockingPid.complete(
                            PostgresConcurrencyTestSupport
                                    .currentBackendPid(jdbc)
                    );

                    PostgresConcurrencyTestSupport.awaitLatch(
                            releaseAdmin,
                            Duration.ofSeconds(60)
                    );
                });

            } catch (RuntimeException | Error exception) {

                blockingPid.completeExceptionally(exception);

                throw exception;
            }
        });

        try {

            int pid = blockingPid.get(
                    TIMEOUT.toSeconds(),
                    TimeUnit.SECONDS
            );

            Future<MvcResult> customer = executor.submit(
                    () -> reschedule(
                            tokenA,
                            UUID.randomUUID(),
                            targetB
                    )
            );

            PostgresConcurrencyTestSupport.awaitBlockedSessions(
                    jdbc,
                    pid,
                    1,
                    TIMEOUT
            );

            releaseAdmin.countDown();

            administrator.get(
                    TIMEOUT.toSeconds(),
                    TimeUnit.SECONDS
            );

            MvcResult result = customer.get(
                    TIMEOUT.toSeconds(),
                    TimeUnit.SECONDS
            );

            assertThat(result.getResponse().getStatus())
                    .isEqualTo(409);

            assertThat(currentStart()).isEqualTo(targetA);

            assertThat(currentRevision()).isEqualTo(1L);

            assertThat(currentStatus()).isEqualTo("CONFIRMED");

            assertThat(historyCount()).isEqualTo(1L);

            assertThat(idempotencyCount()).isZero();

            assertThat(rescheduleActorType())
                    .isEqualTo("ADMIN_USER");

        } finally {

            releaseAdmin.countDown();

            executor.shutdown();

            if (!executor.awaitTermination(
                    30,
                    TimeUnit.SECONDS
            )) {
                executor.shutdownNow();

                throw new AssertionError(
                        "As threads concorrentes não finalizaram."
                );
            }
        }
    }

    @Test
    void publicRescheduleMustInvalidateStaleAdministrativeSnapshot()
            throws Exception {

        Booking staleSnapshot = bookingRepository.findById(
                booking.tenantId(),
                booking.bookingId()
        ).orElseThrow();

        assertThat(staleSnapshot.scheduleRevision())
                .isZero();

        MvcResult result = reschedule(
                tokenA,
                UUID.randomUUID(),
                targetA
        );

        assertThat(result.getResponse().getStatus())
                .isEqualTo(200);

        Instant now = Instant.now();

        Booking staleUpdate = staleSnapshot.reschedule(
                targetB,
                now
        );

        boolean changed = Boolean.TRUE.equals(
                transactions.execute(transaction ->
                        bookingRepository.updateScheduleIfCurrent(
                                booking.tenantId(),
                                booking.bookingId(),
                                staleSnapshot.status(),
                                staleSnapshot.start(),
                                staleSnapshot.updatedAt(),
                                staleSnapshot.scheduleRevision(),
                                staleUpdate.start(),
                                staleUpdate.end(),
                                staleUpdate.occupiedStart(),
                                staleUpdate.occupiedEnd(),
                                now
                        )
                )
        );

        assertThat(changed).isFalse();

        assertSingleMutation();

        assertThat(currentStart()).isEqualTo(targetA);

        assertThat(rescheduleActorType())
                .isEqualTo("PUBLIC_CUSTOMER");
    }

    @Test
    void concurrentCancellationAndRescheduleMustRemainConsistent()
            throws Exception {

        UUID key = UUID.randomUUID();

        List<MvcResult> results = executeConcurrently(
                () -> cancel(tokenA),
                () -> reschedule(tokenB, key, targetA)
        );

        int cancellationStatus = results.get(0)
                .getResponse()
                .getStatus();

        int rescheduleStatus = results.get(1)
                .getResponse()
                .getStatus();

        assertThat(cancellationStatus)
                .isEqualTo(200);

        assertThat(rescheduleStatus)
                .isIn(200, 409);

        assertThat(currentStatus())
                .isEqualTo("CANCELLED");

        assertThat(cancellationHistoryCount())
                .isEqualTo(1L);

        if (rescheduleStatus == 200) {

            assertThat(currentStart())
                    .isEqualTo(targetA);

            assertThat(currentRevision())
                    .isEqualTo(1L);

            assertThat(historyCount())
                    .isEqualTo(1L);

            assertThat(idempotencyCount())
                    .isEqualTo(1L);

            assertThat(resultRevision())
                    .isEqualTo(1L);

        } else {

            assertThat(currentStart())
                    .isEqualTo(originalStart);

            assertThat(currentRevision())
                    .isZero();

            assertThat(historyCount())
                    .isZero();

            assertThat(idempotencyCount())
                    .isZero();
        }
    }

    @Test
    void cancellationMustRemainPossibleAfterSuccessfulReschedule()
            throws Exception {

        MvcResult rescheduled = reschedule(
                tokenA,
                UUID.randomUUID(),
                targetA
        );

        assertThat(rescheduled.getResponse().getStatus())
                .isEqualTo(200);

        MvcResult cancelled = cancel(tokenB);

        assertThat(cancelled.getResponse().getStatus())
                .isEqualTo(200);

        assertThat(currentStatus())
                .isEqualTo("CANCELLED");

        assertThat(currentStart())
                .isEqualTo(targetA);

        assertThat(currentRevision())
                .isEqualTo(1L);

        assertThat(historyCount())
                .isEqualTo(1L);

        assertThat(idempotencyCount())
                .isEqualTo(1L);

        assertThat(cancellationHistoryCount())
                .isEqualTo(1L);
    }

    @Test
    void cancelledBookingMustRejectNewReschedule()
            throws Exception {

        MvcResult cancelled = cancel(tokenA);

        assertThat(cancelled.getResponse().getStatus())
                .isEqualTo(200);

        MvcResult rescheduled = reschedule(
                tokenB,
                UUID.randomUUID(),
                targetA
        );

        assertThat(rescheduled.getResponse().getStatus())
                .isEqualTo(409);

        assertThat(currentStatus())
                .isEqualTo("CANCELLED");

        assertThat(currentStart())
                .isEqualTo(originalStart);

        assertThat(currentRevision())
                .isZero();

        assertThat(historyCount())
                .isZero();

        assertThat(idempotencyCount())
                .isZero();

        assertThat(cancellationHistoryCount())
                .isEqualTo(1L);
    }

    @Test
    void staleRevisionMustBeRejectedAfterReturningToOriginalStart()
            throws Exception {

        BookingPolicy policy = new BookingPolicy(
                120,
                60,
                12,
                24,
                3,
                4
        );

        transactions.executeWithoutResult(transaction -> {

            boolean updated = bookingPolicies.update(
                    booking.tenantId(),
                    policy
            );

            assertThat(updated).isTrue();
        });

        BookingPolicy persisted = bookingPolicies
                .findByTenantId(booking.tenantId())
                .orElseThrow();

        assertThat(persisted.maximumReschedulesPerBooking())
                .isEqualTo(4);

        assertAbaProtection();
    }

    private void assertAbaProtection() throws Exception {

        MvcResult first = reschedule(
                tokenA,
                UUID.randomUUID(),
                originalStart,
                0L,
                targetA
        );

        assertThat(first.getResponse().getStatus())
                .isEqualTo(200);

        assertThat(currentRevision())
                .isEqualTo(1L);

        MvcResult second = reschedule(
                tokenA,
                UUID.randomUUID(),
                targetA,
                1L,
                originalStart
        );

        assertThat(second.getResponse().getStatus())
                .isEqualTo(200);

        assertThat(currentStart())
                .isEqualTo(originalStart);

        assertThat(currentRevision())
                .isEqualTo(2L);

        MvcResult stale = reschedule(
                tokenB,
                UUID.randomUUID(),
                originalStart,
                0L,
                targetB
        );

        assertThat(stale.getResponse().getStatus())
                .isEqualTo(409);

        assertThat(currentStart())
                .isEqualTo(originalStart);

        assertThat(currentRevision())
                .isEqualTo(2L);

        assertThat(historyCount())
                .isEqualTo(2L);

        assertThat(idempotencyCount())
                .isEqualTo(2L);

        // Controle positivo: a revisão atual deve funcionar.

        MvcResult fresh = reschedule(
                tokenB,
                UUID.randomUUID(),
                originalStart,
                2L,
                targetB
        );

        assertThat(fresh.getResponse().getStatus())
                .isEqualTo(200);

        assertThat(currentStart())
                .isEqualTo(targetB);

        assertThat(currentRevision())
                .isEqualTo(3L);

        assertThat(historyCount())
                .isEqualTo(3L);

        assertThat(idempotencyCount())
                .isEqualTo(3L);
    }

    @Test
    void concurrentRevocationMustInvalidateWaitingReschedule()
            throws Exception {

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

        CompletableFuture<Integer> blockingPid =
                new CompletableFuture<>();

        CountDownLatch releaseRevocation =
                new CountDownLatch(1);

        Future<?> revocation = executor.submit(() -> {

            try {

                transactions.executeWithoutResult(transaction -> {

                    revokeToken(tokenA);

                    blockingPid.complete(
                            PostgresConcurrencyTestSupport
                                    .currentBackendPid(jdbc)
                    );

                    PostgresConcurrencyTestSupport.awaitLatch(
                            releaseRevocation,
                            Duration.ofSeconds(60)
                    );
                });

            } catch (RuntimeException | Error exception) {

                blockingPid.completeExceptionally(exception);

                throw exception;
            }
        });

        try {

            int pid = blockingPid.get(
                    TIMEOUT.toSeconds(),
                    TimeUnit.SECONDS
            );

            Future<MvcResult> request = executor.submit(
                    () -> reschedule(
                            tokenA,
                            UUID.randomUUID(),
                            targetA
                    )
            );

            PostgresConcurrencyTestSupport.awaitBlockedSessions(
                    jdbc,
                    pid,
                    1,
                    TIMEOUT
            );

            releaseRevocation.countDown();

            revocation.get(
                    TIMEOUT.toSeconds(),
                    TimeUnit.SECONDS
            );

            MvcResult result = request.get(
                    TIMEOUT.toSeconds(),
                    TimeUnit.SECONDS
            );

            assertThat(result.getResponse().getStatus())
                    .isEqualTo(401);

            assertNoRescheduleMutation();

            assertThat(currentStatus())
                    .isEqualTo("CONFIRMED");

            // Controle positivo: outra credencial válida
            // ainda deve conseguir reagendar.

            MvcResult validRequest = reschedule(
                    tokenB,
                    UUID.randomUUID(),
                    targetA
            );

            assertThat(validRequest.getResponse().getStatus())
                    .isEqualTo(200);

            assertSingleMutation();

        } finally {

            releaseRevocation.countDown();

            executor.shutdown();

            if (!executor.awaitTermination(
                    30,
                    TimeUnit.SECONDS
            )) {

                executor.shutdownNow();

                throw new AssertionError(
                        "As threads concorrentes não finalizaram."
                );
            }
        }
    }

    @Test
    void successfulRescheduleMustSurviveSubsequentRevocation()
            throws Exception {

        UUID key = UUID.randomUUID();

        MvcResult first = reschedule(
                tokenA,
                key,
                targetA
        );

        assertThat(first.getResponse().getStatus())
                .isEqualTo(200);

        assertSingleMutation();

        transactions.executeWithoutResult(
                transaction -> revokeToken(tokenA)
        );

        // Mesmo uma tentativa de replay exige
        // uma credencial válida.

        MvcResult revokedReplay = reschedule(
                tokenA,
                key,
                targetA
        );

        assertThat(revokedReplay.getResponse().getStatus())
                .isEqualTo(401);

        assertSingleMutation();

        // Outra credencial válida pode recuperar
        // o resultado idempotente original.

        MvcResult authorizedReplay = reschedule(
                tokenB,
                key,
                targetA
        );

        assertThat(authorizedReplay.getResponse().getStatus())
                .isEqualTo(200);

        assertThat(isReplayed(authorizedReplay))
                .isTrue();

        assertSingleMutation();

        assertThat(currentStart())
                .isEqualTo(targetA);
    }

    @Test
    void pendingBookingMustNotBeRescheduledAfterExpiringWhileWaitingForLock() throws Exception {

        Instant initialTime = mutableClock.instant()
                .truncatedTo(
                        java.time.temporal.ChronoUnit.MICROS
                );

        Instant expiresAt = initialTime.plusSeconds(60);

        int updated = jdbc.update(
                """
                        UPDATE appointments
                        SET status = 'PENDING_CONFIRMATION',
                            expires_at = ?,
                            updated_at = clock_timestamp()
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                Timestamp.from(expiresAt),
                booking.tenantId(),
                booking.bookingId()
        );

        assertThat(updated).isEqualTo(1);

        assertThat(currentStatus())
                .isEqualTo("PENDING_CONFIRMATION");

        assertThat(mutableClock.instant())
                .isBefore(expiresAt);

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

        CompletableFuture<Integer> blockingPid =
                new CompletableFuture<>();

        CountDownLatch releaseLock =
                new CountDownLatch(1);

        Future<?> blocker = executor.submit(() -> {

            try {

                transactions.executeWithoutResult(transaction -> {

                    jdbc.queryForObject(
                            """
                                    SELECT id
                                    FROM appointments
                                    WHERE tenant_id = ?
                                      AND id = ?
                                    FOR UPDATE
                                    """,
                            UUID.class,
                            booking.tenantId(),
                            booking.bookingId()
                    );

                    blockingPid.complete(
                            PostgresConcurrencyTestSupport
                                    .currentBackendPid(jdbc)
                    );

                    PostgresConcurrencyTestSupport.awaitLatch(
                            releaseLock,
                            Duration.ofSeconds(60)
                    );
                });

            } catch (RuntimeException | Error exception) {

                blockingPid.completeExceptionally(exception);

                throw exception;
            }
        });

        try {

            int pid = blockingPid.get(
                    TIMEOUT.toSeconds(),
                    TimeUnit.SECONDS
            );

            Future<MvcResult> request = executor.submit(
                    () -> reschedule(
                            tokenA,
                            UUID.randomUUID(),
                            targetA
                    )
            );

            PostgresConcurrencyTestSupport.awaitBlockedSessions(
                    jdbc,
                    pid,
                    1,
                    TIMEOUT
            );

            // A requisição já está aguardando o lock.
            assertThat(request.isDone()).isFalse();

            // Expira a reserva sem expirar o token de acesso.
            mutableClock.advance(
                    Duration.ofSeconds(61)
            );

            assertThat(mutableClock.instant())
                    .isAfter(expiresAt);

            releaseLock.countDown();

            blocker.get(
                    TIMEOUT.toSeconds(),
                    TimeUnit.SECONDS
            );

            MvcResult result = request.get(
                    TIMEOUT.toSeconds(),
                    TimeUnit.SECONDS
            );

            assertThat(result.getResponse().getStatus())
                    .isEqualTo(409);

            assertNoRescheduleMutation();

            assertThat(currentStatus())
                    .isEqualTo("PENDING_CONFIRMATION");

            Instant persistedExpiration = jdbc.queryForObject(
                    """
                            SELECT expires_at
                            FROM appointments
                            WHERE tenant_id = ?
                              AND id = ?
                            """,
                    Timestamp.class,
                    booking.tenantId(),
                    booking.bookingId()
            ).toInstant();

            assertThat(persistedExpiration)
                    .isEqualTo(
                            expiresAt.truncatedTo(
                                    java.time.temporal.ChronoUnit.MICROS
                            )
                    );

        } finally {

            releaseLock.countDown();

            executor.shutdown();

            if (!executor.awaitTermination(
                    30,
                    TimeUnit.SECONDS
            )) {

                executor.shutdownNow();

                throw new AssertionError(
                        "As threads concorrentes não finalizaram."
                );
            }
        }
    }

    @Test
    void accessTokenMustNotAuthorizeRescheduleAfterExpiringWhileWaitingForLock()
            throws Exception {

        String shortLivedToken = issueToken(
                Duration.ofSeconds(60)
        );

        UUID key = UUID.randomUUID();

        Instant expiresAt = mutableClock.instant()
                .plusSeconds(60);

        assertThat(mutableClock.instant())
                .isBefore(expiresAt);

        MvcResult result = executeWhileBookingIsLocked(

                () -> reschedule(
                        shortLivedToken,
                        key,
                        targetA
                ),

                () -> {

                    mutableClock.advance(
                            Duration.ofSeconds(61)
                    );

                    assertThat(mutableClock.instant())
                            .isAfter(expiresAt);
                }
        );

        assertThat(result.getResponse().getStatus())
                .isEqualTo(401);

        assertNoRescheduleMutation();

        assertThat(currentStatus())
                .isEqualTo("CONFIRMED");

        // Controle positivo: outra credencial continua válida.
        MvcResult authorized = reschedule(
                tokenB,
                key,
                targetA
        );

        assertThat(authorized.getResponse().getStatus())
                .isEqualTo(200);

        assertThat(isReplayed(authorized))
                .isFalse();

        assertSingleMutation();

        assertThat(currentStart())
                .isEqualTo(targetA);
    }

    @Test
    void concurrentRevocationMustWaitForAuthorizedReschedule()
            throws Exception {

        UUID key = UUID.randomUUID();

        ExecutorService executor =
                Executors.newFixedThreadPool(3);

        CompletableFuture<Integer> blockingPid =
                new CompletableFuture<>();

        CountDownLatch releaseLock =
                new CountDownLatch(1);

        Future<?> blocker = executor.submit(() -> {

            try {

                transactions.executeWithoutResult(transaction -> {

                    jdbc.queryForObject(
                            """
                                    SELECT id
                                    FROM appointments
                                    WHERE tenant_id = ?
                                      AND id = ?
                                    FOR UPDATE
                                    """,
                            UUID.class,
                            booking.tenantId(),
                            booking.bookingId()
                    );

                    blockingPid.complete(
                            PostgresConcurrencyTestSupport
                                    .currentBackendPid(jdbc)
                    );

                    PostgresConcurrencyTestSupport.awaitLatch(
                            releaseLock,
                            Duration.ofSeconds(60)
                    );
                });

            } catch (RuntimeException | Error exception) {

                blockingPid.completeExceptionally(exception);

                throw exception;
            }
        });

        try {

            int pid = blockingPid.get(
                    TIMEOUT.toSeconds(),
                    TimeUnit.SECONDS
            );

            // O reagendamento bloqueia a credencial
            // e aguarda o bloqueio da reserva.
            Future<MvcResult> request = executor.submit(
                    () -> reschedule(
                            tokenA,
                            key,
                            targetA
                    )
            );

            PostgresConcurrencyTestSupport.awaitBlockedSessions(
                    jdbc,
                    pid,
                    1,
                    TIMEOUT
            );

            // A revogação deve aguardar a credencial.
            Future<?> revocation = executor.submit(() -> {

                transactions.executeWithoutResult(
                        transaction -> revokeToken(tokenA)
                );
            });

            PostgresConcurrencyTestSupport.awaitBlockedSessions(
                    jdbc,
                    pid,
                    2,
                    TIMEOUT
            );

            assertThat(request.isDone()).isFalse();

            assertThat(revocation.isDone()).isFalse();

            releaseLock.countDown();

            blocker.get(
                    TIMEOUT.toSeconds(),
                    TimeUnit.SECONDS
            );

            MvcResult result = request.get(
                    TIMEOUT.toSeconds(),
                    TimeUnit.SECONDS
            );

            revocation.get(
                    TIMEOUT.toSeconds(),
                    TimeUnit.SECONDS
            );

            assertThat(result.getResponse().getStatus())
                    .isEqualTo(200);

            assertThat(isReplayed(result)).isFalse();

            assertSingleMutation();

            assertThat(currentStart())
                    .isEqualTo(targetA);

            // A credencial revogada não pode recuperar o replay.
            MvcResult revokedReplay = reschedule(
                    tokenA,
                    key,
                    targetA
            );

            assertThat(revokedReplay.getResponse().getStatus())
                    .isEqualTo(401);

            assertSingleMutation();

            // Outra credencial válida recupera o resultado original.
            MvcResult authorizedReplay = reschedule(
                    tokenB,
                    key,
                    targetA
            );

            assertThat(authorizedReplay.getResponse().getStatus())
                    .isEqualTo(200);

            assertThat(isReplayed(authorizedReplay))
                    .isTrue();

            assertSingleMutation();

        } finally {

            releaseLock.countDown();

            executor.shutdown();

            if (!executor.awaitTermination(
                    30,
                    TimeUnit.SECONDS
            )) {

                executor.shutdownNow();

                throw new AssertionError(
                        "As threads concorrentes não finalizaram."
                );
            }
        }
    }

    @Test
    void targetedExpirationMustWaitForLockedBookingAndExpireAfterRelease()
            throws Exception {

        // =====================================================
        // 1. PREPARAR RESERVA PENDENTE EXPIRADA
        // =====================================================

        int updated = jdbc.update(
                """
                        UPDATE appointments
                           SET status = 'PENDING_CONFIRMATION',
                               expires_at = clock_timestamp()
                                   - INTERVAL '120 seconds',
                               updated_at = clock_timestamp()
                         WHERE tenant_id = ?
                           AND id = ?
                        """,
                booking.tenantId(),
                booking.bookingId()
        );

        assertThat(updated).isEqualTo(1);

        assertThat(currentStatus())
                .isEqualTo("PENDING_CONFIRMATION");

        assertThat(expirationHistoryCount())
                .isZero();

        // =====================================================
        // 2. PREPARAR EXECUÇÃO CONCORRENTE
        // =====================================================

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

        CompletableFuture<Integer> blockingPid =
                new CompletableFuture<>();

        CountDownLatch releaseLock =
                new CountDownLatch(1);

        // =====================================================
        // 3. PRIMEIRA TRANSAÇÃO: BLOQUEAR A RESERVA
        // =====================================================

        Future<?> blocker = executor.submit(() -> {

            try {

                transactions.executeWithoutResult(transaction -> {

                    jdbc.queryForObject(
                            """
                                    SELECT id
                                      FROM appointments
                                     WHERE tenant_id = ?
                                       AND id = ?
                                     FOR UPDATE
                                    """,
                            UUID.class,
                            booking.tenantId(),
                            booking.bookingId()
                    );

                    blockingPid.complete(
                            PostgresConcurrencyTestSupport
                                    .currentBackendPid(jdbc)
                    );

                    PostgresConcurrencyTestSupport.awaitLatch(
                            releaseLock,
                            Duration.ofSeconds(60)
                    );
                });

            } catch (RuntimeException | Error exception) {

                blockingPid.completeExceptionally(exception);

                throw exception;
            }
        });

        try {

            // =================================================
            // 4. CONFIRMAR QUE A PRIMEIRA TRANSAÇÃO POSSUI O LOCK
            // =================================================

            int pid = blockingPid.get(
                    TIMEOUT.toSeconds(),
                    TimeUnit.SECONDS
            );

            // =================================================
            // 5. SEGUNDA TRANSAÇÃO: TENTAR EXPIRAR A RESERVA
            // =================================================

            Future<Integer> expiration = executor.submit(
                    this::expireOverlappingBooking
            );

            // =================================================
            // 6. CONFIRMAR CONTENÇÃO REAL NO POSTGRESQL
            // =================================================

            PostgresConcurrencyTestSupport.awaitBlockedSessions(
                    jdbc,
                    pid,
                    1,
                    TIMEOUT
            );

            // A expiração deve aguardar o row lock.
            assertThat(expiration.isDone())
                    .as("A expiração deve aguardar o lock da reserva")
                    .isFalse();

            assertThat(blocker.isDone())
                    .as("A transação bloqueadora deve permanecer ativa")
                    .isFalse();

            // Nenhuma alteração deve ter sido persistida.
            assertThat(currentStatus())
                    .isEqualTo("PENDING_CONFIRMATION");

            assertThat(expirationHistoryCount())
                    .isZero();

            assertNoRescheduleMutation();

            // =================================================
            // 7. LIBERAR A PRIMEIRA TRANSAÇÃO
            // =================================================

            releaseLock.countDown();

            blocker.get(
                    TIMEOUT.toSeconds(),
                    TimeUnit.SECONDS
            );

            // =================================================
            // 8. AGUARDAR A EXPIRAÇÃO ORIGINAL
            // =================================================

            int expired = expiration.get(
                    TIMEOUT.toSeconds(),
                    TimeUnit.SECONDS
            );

            assertThat(expired)
                    .as("A reserva deve ser expirada após liberar o lock")
                    .isEqualTo(1);

            // =================================================
            // 9. VALIDAR ESTADO PERSISTIDO E HISTÓRICO
            // =================================================

            assertThat(currentStatus())
                    .isEqualTo("EXPIRED");

            assertThat(expirationHistoryCount())
                    .isEqualTo(1L);

            assertNoRescheduleMutation();

            // =================================================
            // 10. VALIDAR IDEMPOTÊNCIA DA EXPIRAÇÃO
            // =================================================

            assertThat(expireOverlappingBooking())
                    .isZero();

            assertThat(expirationHistoryCount())
                    .isEqualTo(1L);

            assertThat(currentStatus())
                    .isEqualTo("EXPIRED");

            assertNoRescheduleMutation();

        } finally {

            // Garante a liberação mesmo quando uma asserção falha.
            releaseLock.countDown();

            executor.shutdown();

            if (!executor.awaitTermination(
                    30,
                    TimeUnit.SECONDS
            )) {

                executor.shutdownNow();

                throw new AssertionError(
                        "As threads concorrentes não finalizaram."
                );
            }
        }
    }

    @Test
    void shouldRejectPublicRescheduleWhenPublicCancellationCommitsFirst()
            throws Exception {

        Booking before = reloadConcurrentBooking();

        assertThat(before.status())
                .isEqualTo(BookingStatus.CONFIRMED);

        assertThat(before.scheduleRevision()).isZero();

        assertThat(persistedRescheduleHistory()).isEmpty();

        assertThat(idempotencyCount()).isZero();

        String reason =
                "Cancelamento publico antes do reagendamento";

        UUID idempotencyKey = UUID.randomUUID();

        MvcResult result = executeAfterFirstBookingMutation(

                () -> {

                    var cancelled = publicCancellation.execute(
                            booking.slug(),
                            booking.bookingId(),
                            tokenA,
                            reason
                    );

                    assertThat(cancelled.status())
                            .isEqualTo(BookingStatus.CANCELLED);

                    Booking persisted = reloadConcurrentBooking();

                    assertThat(persisted.status())
                            .isEqualTo(BookingStatus.CANCELLED);

                    assertThat(persisted.scheduleRevision())
                            .isEqualTo(before.scheduleRevision());

                    assertThat(persisted.start())
                            .isEqualTo(before.start());

                    assertPublicCancellationAudit(
                            before,
                            persisted,
                            reason
                    );
                },

                () -> reschedule(
                        tokenB,
                        idempotencyKey,
                        before.start(),
                        before.scheduleRevision(),
                        targetA
                )
        );

        assertThat(result.getResponse().getStatus())
                .isEqualTo(409);

        Booking after = reloadConcurrentBooking();

        assertThat(after.status())
                .isEqualTo(BookingStatus.CANCELLED);

        assertThat(after)
                .usingRecursiveComparison()
                .ignoringFields(
                        "status",
                        "updatedAt"
                )
                .isEqualTo(before);

        assertNoRescheduleMutation();

        assertThat(persistedRescheduleHistory()).isEmpty();

        assertPublicCancellationAudit(
                before,
                after,
                reason
        );

        assertPhysicalIntervalReleased(
                before.occupiedStart(),
                before.occupiedEnd()
        );

        assertPhysicalIntervalReleased(
                targetA.minus(
                        before.bufferBeforeMinutesSnapshot(),
                        ChronoUnit.MINUTES
                ),
                targetA.plus(
                        before.durationMinutesSnapshot()
                                + before.bufferAfterMinutesSnapshot(),
                        ChronoUnit.MINUTES
                )
        );
    }

    @Test
    void shouldAllowPublicCancellationWhenPublicRescheduleCommitsFirst()
            throws Exception {

        Booking before = reloadConcurrentBooking();

        assertThat(before.status())
                .isEqualTo(BookingStatus.CONFIRMED);

        assertThat(before.scheduleRevision()).isZero();

        assertThat(persistedRescheduleHistory()).isEmpty();

        assertThat(idempotencyCount()).isZero();

        UUID idempotencyKey = UUID.randomUUID();

        String rescheduleReason =
                "Reagendamento publico antes do cancelamento";

        var firstResult =
                new java.util.concurrent.atomic.AtomicReference<Booking>();

        MvcResult result = executeAfterFirstBookingMutation(

                () -> {

                    var rescheduled = publicReschedule.execute(
                            booking.slug(),
                            booking.bookingId(),
                            tokenA,
                            idempotencyKey,
                            before.start(),
                            before.scheduleRevision(),
                            targetA,
                            rescheduleReason
                    );

                    assertThat(rescheduled.status())
                            .isEqualTo(BookingStatus.CONFIRMED);

                    assertThat(rescheduled.scheduleRevision())
                            .isEqualTo(before.scheduleRevision() + 1);

                    assertThat(rescheduled.replayed()).isFalse();

                    Booking persisted = reloadConcurrentBooking();

                    assertPublicRescheduleIntegrity(
                            before,
                            persisted,
                            targetA,
                            rescheduleReason
                    );

                    firstResult.set(persisted);
                },

                () -> cancel(tokenB)
        );

        assertThat(result.getResponse().getStatus())
                .isEqualTo(200);

        Booking rescheduled = firstResult.get();

        assertThat(rescheduled).isNotNull();

        Booking after = reloadConcurrentBooking();

        assertThat(after.status())
                .isEqualTo(BookingStatus.CANCELLED);

        assertThat(after)
                .usingRecursiveComparison()
                .ignoringFields(
                        "status",
                        "updatedAt"
                )
                .isEqualTo(rescheduled);

        assertThat(after.start())
                .isEqualTo(targetA);

        assertThat(after.scheduleRevision())
                .isEqualTo(before.scheduleRevision() + 1);

        assertThat(after.updatedAt())
                .isAfterOrEqualTo(rescheduled.updatedAt());

        assertPublicRescheduleIntegrity(
                before,
                rescheduled,
                targetA,
                rescheduleReason
        );

        assertPublicCancellationAudit(
                rescheduled,
                after,
                "Cancelamento concorrente"
        );

        assertPhysicalIntervalReleased(
                before.occupiedStart(),
                before.occupiedEnd()
        );

        assertPhysicalIntervalReleased(
                rescheduled.occupiedStart(),
                rescheduled.occupiedEnd()
        );
    }

    @Test
    void shouldRejectAdministrativeRescheduleWhenPublicCancellationCommitsFirst()
            throws Exception {

        assertCrossChannelCancellationFirst(
                BookingStatus.CONFIRMED,
                true
        );
    }

    @Test
    void shouldAllowPublicCancellationWhenAdministrativeRescheduleCommitsFirst()
            throws Exception {

        assertCrossChannelRescheduleFirst(
                BookingStatus.CONFIRMED,
                false
        );
    }

    @Test
    void shouldRejectPublicRescheduleWhenAdministrativeCancellationCommitsFirst()
            throws Exception {

        assertCrossChannelCancellationFirst(
                BookingStatus.CONFIRMED,
                false
        );
    }

    @Test
    void shouldAllowAdministrativeCancellationWhenPublicRescheduleCommitsFirst()
            throws Exception {

        assertCrossChannelRescheduleFirst(
                BookingStatus.CONFIRMED,
                true
        );
    }

    @Test
    void shouldRejectAdministrativeRescheduleWhenPendingPublicCancellationCommitsFirst()
            throws Exception {

        assertCrossChannelCancellationFirst(
                BookingStatus.PENDING_CONFIRMATION,
                true
        );
    }

    @Test
    void shouldAllowPublicCancellationWhenPendingAdministrativeRescheduleCommitsFirst()
            throws Exception {

        assertCrossChannelRescheduleFirst(
                BookingStatus.PENDING_CONFIRMATION,
                false
        );
    }

    @Test
    void shouldAllowAdministrativeCancellationWhenPendingPublicRescheduleCommitsFirst()
            throws Exception {

        assertCrossChannelRescheduleFirst(
                BookingStatus.PENDING_CONFIRMATION,
                true
        );
    }

    @Test
    void shouldRejectPublicRescheduleWhenPendingAdministrativeCancellationCommitsFirst()
            throws Exception {

        assertCrossChannelCancellationFirst(
                BookingStatus.PENDING_CONFIRMATION,
                false
        );
    }

    @Test
    void shouldReplayOriginalRescheduleResultAfterCancellation()
            throws Exception {

        Booking before = prepareCrossChannelBooking(
                BookingStatus.CONFIRMED
        );

        UUID idempotencyKey = UUID.randomUUID();

        String rescheduleReason =
                "Reagendamento antes do cancelamento";

        String cancellationReason =
                "Cancelamento antes do replay";

        List<BookingStatusHistory> statusHistoryBefore =
                crossChannelStatusHistory();

        long cancelQuotaBefore =
                crossChannelQuotaConsumption(CROSS_CANCEL_POLICY);

        long rescheduleQuotaBefore =
                crossChannelQuotaConsumption(CROSS_RESCHEDULE_POLICY);

        // 1. Executar o reagendamento original.

        var originalResult = publicReschedule.execute(
                booking.slug(),
                booking.bookingId(),
                tokenA,
                idempotencyKey,
                before.start(),
                before.scheduleRevision(),
                targetA,
                rescheduleReason
        );

        assertThat(originalResult.replayed()).isFalse();

        assertThat(originalResult.status())
                .isEqualTo(BookingStatus.CONFIRMED);

        assertThat(originalResult.scheduleRevision())
                .isEqualTo(before.scheduleRevision() + 1);

        Booking rescheduled = reloadConcurrentBooking();

        assertPublicRescheduleIntegrity(
                before,
                rescheduled,
                targetA,
                rescheduleReason
        );

        PublicBookingRescheduleIdempotency originalSnapshot =
                persistedIdempotencyResult(idempotencyKey);

        assertPersistedIdempotencyResult(
                originalSnapshot,
                idempotencyKey,
                originalResult
        );

        List<BookingRescheduleHistory> rescheduleHistoryBefore =
                persistedRescheduleHistory();

        // 2. Cancelar o agendamento reagendado.

        Instant lowerBound = crossChannelDatabaseNow();

        var cancellationResult = publicCancellation.execute(
                booking.slug(),
                booking.bookingId(),
                tokenB,
                cancellationReason
        );

        assertThat(cancellationResult.status())
                .isEqualTo(BookingStatus.CANCELLED);

        Instant upperBound = crossChannelDatabaseNow();

        Booking cancelled = reloadConcurrentBooking();

        assertCrossChannelCancellationIntegrity(
                rescheduled,
                cancelled,
                statusHistoryBefore,
                true,
                null,
                cancellationReason,
                lowerBound,
                upperBound
        );

        List<BookingStatusHistory> historyAfterCancellation =
                crossChannelStatusHistory();

        // 3. Repetir exatamente a solicitacao original.

        var replay = publicReschedule.execute(
                booking.slug(),
                booking.bookingId(),
                tokenA,
                idempotencyKey,
                before.start(),
                before.scheduleRevision(),
                targetA,
                rescheduleReason
        );

        assertThat(replay.replayed()).isTrue();

        assertThat(replay)
                .usingRecursiveComparison()
                .ignoringFields("replayed")
                .isEqualTo(originalResult);

        // 4. O replay nao pode reativar a reserva.

        Booking afterReplay = reloadConcurrentBooking();

        assertThat(afterReplay).isEqualTo(cancelled);

        assertThat(afterReplay.status())
                .isEqualTo(BookingStatus.CANCELLED);

        assertThat(afterReplay.start())
                .isEqualTo(targetA);

        assertThat(afterReplay.scheduleRevision())
                .isEqualTo(before.scheduleRevision() + 1);

        // 5. Preservar integralmente os historicos.

        assertThat(crossChannelStatusHistory())
                .containsExactlyElementsOf(
                        historyAfterCancellation
                );

        assertThat(persistedRescheduleHistory())
                .containsExactlyElementsOf(
                        rescheduleHistoryBefore
                );

        assertThat(cancellationHistoryCount())
                .isEqualTo(1L);

        assertThat(expirationHistoryCount())
                .isZero();

        // 6. Preservar integralmente o resultado idempotente.

        assertThat(idempotencyCount()).isEqualTo(1L);

        assertThat(
                persistedIdempotencyResult(idempotencyKey)
        ).isEqualTo(originalSnapshot);

        assertPersistedIdempotencyResult(
                originalSnapshot,
                idempotencyKey,
                replay
        );

        // 7. Validar consumo de rate limit.

        assertThat(
                crossChannelQuotaConsumption(CROSS_CANCEL_POLICY)
        ).isEqualTo(cancelQuotaBefore + 1L);

        assertThat(
                crossChannelQuotaConsumption(CROSS_RESCHEDULE_POLICY)
        ).isEqualTo(rescheduleQuotaBefore + 2L);

        // 8. Nenhum intervalo pode voltar a ficar ocupado.

        assertPhysicalIntervalReleased(
                before.occupiedStart(),
                before.occupiedEnd()
        );

        assertPhysicalIntervalReleased(
                rescheduled.occupiedStart(),
                rescheduled.occupiedEnd()
        );

        assertCrossChannelNoOverrideAudit();
    }

    @Test
    void shouldCancelOriginalBookingWhenConcurrentRescheduleRollsBack()
            throws Exception {

        Booking before = prepareCrossChannelBooking(
                BookingStatus.CONFIRMED
        );

        UUID idempotencyKey = UUID.randomUUID();

        String rescheduleReason =
                "Reagendamento concorrente revertido";

        String cancellationReason =
                "Cancelamento apos rollback do reagendamento";

        List<BookingStatusHistory> statusHistoryBefore =
                crossChannelStatusHistory();

        List<BookingRescheduleHistory> rescheduleHistoryBefore =
                persistedRescheduleHistory();

        long cancelQuotaBefore =
                crossChannelQuotaConsumption(CROSS_CANCEL_POLICY);

        long rescheduleQuotaBefore =
                crossChannelQuotaConsumption(CROSS_RESCHEDULE_POLICY);

        Instant lowerBound = crossChannelDatabaseNow();

        AtomicReference<Booking> uncommittedReschedule =
                new AtomicReference<>();

        // T1: reagendar, manter o lock e executar rollback.
        // T2: aguardar o lock e cancelar.

        var cancellationResult = executeAfterFirstBookingMutation(

                () -> {

                    var result = publicReschedule.execute(
                            booking.slug(),
                            booking.bookingId(),
                            tokenA,
                            idempotencyKey,
                            before.start(),
                            before.scheduleRevision(),
                            targetA,
                            rescheduleReason
                    );

                    assertThat(result.replayed()).isFalse();

                    assertThat(result.status())
                            .isEqualTo(BookingStatus.CONFIRMED);

                    Booking rescheduled =
                            reloadConcurrentBooking();

                    assertPublicRescheduleIntegrity(
                            before,
                            rescheduled,
                            targetA,
                            rescheduleReason
                    );

                    // Confirmar que a idempotencia existe
                    // dentro da transacao ainda nao confirmada.

                    var snapshot =
                            persistedIdempotencyResult(
                                    idempotencyKey
                            );

                    assertPersistedIdempotencyResult(
                            snapshot,
                            idempotencyKey,
                            result
                    );

                    assertThat(crossChannelStatusHistory())
                            .containsExactlyElementsOf(
                                    statusHistoryBefore
                            );

                    assertThat(cancellationHistoryCount())
                            .isZero();

                    assertPhysicalIntervalOccupied(rescheduled);

                    uncommittedReschedule.set(rescheduled);
                },

                () -> publicCancellation.execute(
                        booking.slug(),
                        booking.bookingId(),
                        tokenB,
                        cancellationReason
                ),

                true
        );

        assertThat(cancellationResult.status())
                .isEqualTo(BookingStatus.CANCELLED);

        Instant upperBound = crossChannelDatabaseNow();

        Booking attemptedReschedule =
                uncommittedReschedule.get();

        assertThat(attemptedReschedule).isNotNull();

        Booking after = reloadConcurrentBooking();

        // O cancelamento deve utilizar o estado original,
        // e nao o reagendamento revertido.

        assertCrossChannelCancellationIntegrity(
                before,
                after,
                statusHistoryBefore,
                true,
                null,
                cancellationReason,
                lowerBound,
                upperBound
        );

        assertThat(after.start())
                .isEqualTo(before.start());

        assertThat(after.scheduleRevision())
                .isEqualTo(before.scheduleRevision());

        // Nenhum historico de reagendamento pode sobreviver.

        assertThat(persistedRescheduleHistory())
                .containsExactlyElementsOf(
                        rescheduleHistoryBefore
                );

        assertThat(idempotencyCount()).isZero();

        assertIdempotencyResultAbsent(idempotencyKey);

        assertThat(cancellationHistoryCount())
                .isEqualTo(1L);

        assertThat(expirationHistoryCount())
                .isZero();

        // O consumo de rate limit permanece,
        // mesmo quando a operacao de negocio sofre rollback.

        assertThat(
                crossChannelQuotaConsumption(CROSS_RESCHEDULE_POLICY)
        ).isEqualTo(rescheduleQuotaBefore + 1L);

        assertThat(
                crossChannelQuotaConsumption(CROSS_CANCEL_POLICY)
        ).isEqualTo(cancelQuotaBefore + 1L);

        // Origem e destino devem estar livres.

        assertPhysicalIntervalReleased(
                before.occupiedStart(),
                before.occupiedEnd()
        );

        assertPhysicalIntervalReleased(
                attemptedReschedule.occupiedStart(),
                attemptedReschedule.occupiedEnd()
        );

        assertCrossChannelNoOverrideAudit();
    }

    @Test
    void shouldRescheduleOriginalBookingWhenConcurrentCancellationRollsBack()
            throws Exception {

        Booking before = prepareCrossChannelBooking(
                BookingStatus.CONFIRMED
        );

        UUID idempotencyKey = UUID.randomUUID();

        String cancellationReason =
                "Cancelamento concorrente revertido";

        String rescheduleReason =
                "Reagendamento apos rollback do cancelamento";

        List<BookingStatusHistory> statusHistoryBefore =
                crossChannelStatusHistory();

        List<BookingRescheduleHistory> rescheduleHistoryBefore =
                persistedRescheduleHistory();

        long cancelQuotaBefore =
                crossChannelQuotaConsumption(CROSS_CANCEL_POLICY);

        long rescheduleQuotaBefore =
                crossChannelQuotaConsumption(CROSS_RESCHEDULE_POLICY);

        Instant lowerBound = crossChannelDatabaseNow();

        AtomicReference<Booking> uncommittedCancellation =
                new AtomicReference<>();

        // T1: cancelar, manter o lock e executar rollback.
        // T2: aguardar o lock e reagendar.

        var rescheduleResult = executeAfterFirstBookingMutation(

                () -> {

                    var result = publicCancellation.execute(
                            booking.slug(),
                            booking.bookingId(),
                            tokenA,
                            cancellationReason
                    );

                    assertThat(result.status())
                            .isEqualTo(BookingStatus.CANCELLED);

                    Booking cancelled =
                            reloadConcurrentBooking();

                    assertCrossChannelCancellationIntegrity(
                            before,
                            cancelled,
                            statusHistoryBefore,
                            true,
                            null,
                            cancellationReason,
                            lowerBound,
                            crossChannelDatabaseNow()
                    );

                    assertThat(persistedRescheduleHistory())
                            .containsExactlyElementsOf(
                                    rescheduleHistoryBefore
                            );

                    assertThat(idempotencyCount())
                            .isZero();

                    assertIdempotencyResultAbsent(
                            idempotencyKey
                    );

                    assertPhysicalIntervalReleased(
                            before.occupiedStart(),
                            before.occupiedEnd()
                    );

                    uncommittedCancellation.set(cancelled);
                },

                () -> publicReschedule.execute(
                        booking.slug(),
                        booking.bookingId(),
                        tokenB,
                        idempotencyKey,
                        before.start(),
                        before.scheduleRevision(),
                        targetA,
                        rescheduleReason
                ),

                true
        );

        assertThat(uncommittedCancellation.get())
                .isNotNull();

        assertThat(rescheduleResult.replayed())
                .isFalse();

        assertThat(rescheduleResult.status())
                .isEqualTo(BookingStatus.CONFIRMED);

        assertThat(rescheduleResult.start())
                .isEqualTo(targetA);

        assertThat(rescheduleResult.scheduleRevision())
                .isEqualTo(before.scheduleRevision() + 1);

        Booking after = reloadConcurrentBooking();

        assertPublicRescheduleIntegrity(
                before,
                after,
                targetA,
                rescheduleReason
        );

        // O cancelamento revertido nao pode deixar
        // nenhuma transicao de status persistida.

        assertThat(crossChannelStatusHistory())
                .containsExactlyElementsOf(
                        statusHistoryBefore
                );

        assertThat(cancellationHistoryCount())
                .isZero();

        assertThat(expirationHistoryCount())
                .isZero();

        // Somente o reagendamento confirmado deve existir.

        assertThat(persistedRescheduleHistory())
                .hasSize(rescheduleHistoryBefore.size() + 1)
                .containsAll(rescheduleHistoryBefore);

        assertThat(idempotencyCount())
                .isEqualTo(1L);

        var persisted =
                persistedIdempotencyResult(idempotencyKey);

        assertPersistedIdempotencyResult(
                persisted,
                idempotencyKey,
                rescheduleResult
        );

        // O consumo de quota das duas solicitacoes
        // deve permanecer registrado.

        assertThat(
                crossChannelQuotaConsumption(CROSS_CANCEL_POLICY)
        ).isEqualTo(cancelQuotaBefore + 1L);

        assertThat(
                crossChannelQuotaConsumption(CROSS_RESCHEDULE_POLICY)
        ).isEqualTo(rescheduleQuotaBefore + 1L);

        // O horario original deve estar livre.
        // O destino deve continuar ocupado.

        assertPhysicalIntervalReleased(
                before.occupiedStart(),
                before.occupiedEnd()
        );

        assertPhysicalIntervalOccupied(after);

        assertCrossChannelNoOverrideAudit();
    }

    // =====================================================
    // EXECUÇÃO CONCORRENTE CONTROLADA
    // =====================================================

    private List<MvcResult> executeConcurrently(
            Callable<MvcResult> firstRequest,
            Callable<MvcResult> secondRequest
    ) throws Exception {

        ExecutorService executor =
                Executors.newFixedThreadPool(3);

        CompletableFuture<Integer> blockingPid =
                new CompletableFuture<>();

        CountDownLatch releaseLock =
                new CountDownLatch(1);

        Future<?> blocker = executor.submit(() -> {

            try {

                transactions.executeWithoutResult(
                        transaction -> {

                            jdbc.queryForObject(
                                    """
                                            SELECT id
                                              FROM appointments
                                             WHERE tenant_id = ?
                                               AND id = ?
                                             FOR UPDATE
                                            """,
                                    UUID.class,
                                    booking.tenantId(),
                                    booking.bookingId()
                            );

                            int pid =
                                    PostgresConcurrencyTestSupport
                                            .currentBackendPid(jdbc);

                            blockingPid.complete(pid);

                            PostgresConcurrencyTestSupport
                                    .awaitLatch(
                                            releaseLock,
                                            Duration.ofSeconds(60)
                                    );
                        }
                );

            } catch (RuntimeException | Error exception) {

                blockingPid.completeExceptionally(
                        exception
                );

                throw exception;
            }
        });

        try {

            int pid = blockingPid.get(
                    TIMEOUT.toSeconds(),
                    TimeUnit.SECONDS
            );

            Future<MvcResult> first =
                    executor.submit(firstRequest);

            PostgresConcurrencyTestSupport
                    .awaitBlockedSessions(
                            jdbc,
                            pid,
                            1,
                            TIMEOUT
                    );

            Future<MvcResult> second =
                    executor.submit(secondRequest);

            PostgresConcurrencyTestSupport
                    .awaitBlockedSessions(
                            jdbc,
                            pid,
                            2,
                            TIMEOUT
                    );

            releaseLock.countDown();

            blocker.get(
                    TIMEOUT.toSeconds(),
                    TimeUnit.SECONDS
            );

            return List.of(
                    first.get(
                            TIMEOUT.toSeconds(),
                            TimeUnit.SECONDS
                    ),
                    second.get(
                            TIMEOUT.toSeconds(),
                            TimeUnit.SECONDS
                    )
            );

        } finally {

            releaseLock.countDown();

            executor.shutdown();

            if (!executor.awaitTermination(
                    30,
                    TimeUnit.SECONDS
            )) {
                executor.shutdownNow();

                throw new AssertionError(
                        "As threads concorrentes não finalizaram."
                );
            }
        }
    }

    private <T> T executeWhileBookingIsLocked(
            Callable<T> operation,
            Runnable beforeRelease
    ) throws Exception {

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

        CompletableFuture<Integer> blockingPid =
                new CompletableFuture<>();

        CountDownLatch releaseLock =
                new CountDownLatch(1);

        Future<?> blocker = executor.submit(() -> {

            try {

                transactions.executeWithoutResult(transaction -> {

                    jdbc.queryForObject(
                            """
                                    SELECT id
                                    FROM appointments
                                    WHERE tenant_id = ?
                                      AND id = ?
                                    FOR UPDATE
                                    """,
                            UUID.class,
                            booking.tenantId(),
                            booking.bookingId()
                    );

                    blockingPid.complete(
                            PostgresConcurrencyTestSupport
                                    .currentBackendPid(jdbc)
                    );

                    PostgresConcurrencyTestSupport.awaitLatch(
                            releaseLock,
                            Duration.ofSeconds(60)
                    );
                });

            } catch (RuntimeException | Error exception) {

                blockingPid.completeExceptionally(exception);

                throw exception;
            }
        });

        try {

            int pid = blockingPid.get(
                    TIMEOUT.toSeconds(),
                    TimeUnit.SECONDS
            );

            Future<T> request = executor.submit(operation);

            PostgresConcurrencyTestSupport.awaitBlockedSessions(
                    jdbc,
                    pid,
                    1,
                    TIMEOUT
            );

            assertThat(request.isDone()).isFalse();

            beforeRelease.run();

            releaseLock.countDown();

            blocker.get(
                    TIMEOUT.toSeconds(),
                    TimeUnit.SECONDS
            );

            return request.get(
                    TIMEOUT.toSeconds(),
                    TimeUnit.SECONDS
            );

        } finally {

            releaseLock.countDown();

            executor.shutdown();

            if (!executor.awaitTermination(
                    30,
                    TimeUnit.SECONDS
            )) {

                executor.shutdownNow();

                throw new AssertionError(
                        "As threads concorrentes não finalizaram."
                );
            }
        }
    }

    // =====================================================
    // REQUISIÇÃO HTTP
    // =====================================================

    private MvcResult reschedule(
            String rawToken,
            UUID key,
            Instant requestedStart
    ) throws Exception {

        return reschedule(
                rawToken,
                key,
                originalStart,
                0L,
                requestedStart
        );
    }

    private MvcResult reschedule(
            String rawToken,
            UUID key,
            Instant expectedStart,
            long expectedRevision,
            Instant requestedStart
    ) throws Exception {

        String body = mapper.writeValueAsString(
                Map.of(
                        "expectedStart",
                        expectedStart.toString(),

                        "expectedScheduleRevision",
                        expectedRevision,

                        "start",
                        requestedStart.toString(),

                        "reason",
                        "Teste de concorrência"
                )
        );

        return mvc.perform(
                        post(
                                "/api/v1/public/{slug}/bookings/"
                                        + "{bookingId}/reschedule",
                                booking.slug(),
                                booking.bookingId()
                        )
                                .header(
                                        HttpHeaders.AUTHORIZATION,
                                        "Bearer " + rawToken
                                )
                                .header(
                                        "Idempotency-Key",
                                        key.toString()
                                )
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(body)
                                .with(request -> {
                                    request.setRemoteAddr(
                                            "192.0.2.120"
                                    );

                                    return request;
                                })
                )
                .andReturn();
    }

    // =====================================================
    // CREDENCIAL
    // =====================================================

    private String issueToken() {

        return issueToken(Duration.ofMinutes(30));
    }

    private String issueToken(Duration validity) {

        String rawToken = crypto.generateToken();

        Instant now = mutableClock.instant()
                .truncatedTo(ChronoUnit.MICROS);

        transactions.executeWithoutResult(
                transaction -> tokens.save(
                        new PublicBookingAccessToken(
                                UUID.randomUUID(),
                                booking.tenantId(),
                                booking.bookingId(),
                                crypto.hashToken(rawToken),
                                now.minusSeconds(1),
                                now.plus(validity),
                                null
                        )
                )
        );

        return rawToken;
    }

    // =====================================================
    // ASSERTIVAS
    // =====================================================

    private boolean isReplayed(
            MvcResult result
    ) throws Exception {

        return mapper.readTree(
                        result.getResponse()
                                .getContentAsString()
                )
                .get("replayed")
                .asBoolean();
    }

    private void assertSingleWinner(
            List<MvcResult> results
    ) throws Exception {

        assertThat(results)
                .extracting(
                        result -> result.getResponse()
                                .getStatus()
                )
                .containsExactlyInAnyOrder(200, 409);

        MvcResult winner = results.stream()
                .filter(
                        result -> result.getResponse()
                                .getStatus() == 200
                )
                .findFirst()
                .orElseThrow();

        var response = mapper.readTree(
                winner.getResponse()
                        .getContentAsString()
        );

        assertThat(
                response.get("replayed").asBoolean()
        ).isFalse();

        assertThat(
                response.get("scheduleRevision").asLong()
        ).isEqualTo(1L);

        Instant winningStart = Instant.parse(
                response.get("start").stringValue()
        );

        assertThat(currentStart())
                .isEqualTo(winningStart);
    }

    private void assertSingleMutation() {

        assertThat(currentRevision())
                .isEqualTo(1L);

        assertThat(historyCount())
                .isEqualTo(1L);

        assertThat(idempotencyCount())
                .isEqualTo(1L);

        assertThat(currentStatus())
                .isEqualTo("CONFIRMED");

        assertThat(resultRevision())
                .isEqualTo(1L);
    }

    // =====================================================
    // CONSULTAS AO BANCO
    // =====================================================

    private long currentRevision() {

        return jdbc.queryForObject(
                """
                        SELECT schedule_revision
                          FROM appointments
                         WHERE tenant_id = ?
                           AND id = ?
                        """,
                Long.class,
                booking.tenantId(),
                booking.bookingId()
        );
    }

    private Instant currentStart() {

        return jdbc.queryForObject(
                """
                        SELECT start_at
                          FROM appointments
                         WHERE tenant_id = ?
                           AND id = ?
                        """,
                Timestamp.class,
                booking.tenantId(),
                booking.bookingId()
        ).toInstant();
    }

    private String currentStatus() {

        return jdbc.queryForObject(
                """
                        SELECT status
                          FROM appointments
                         WHERE tenant_id = ?
                           AND id = ?
                        """,
                String.class,
                booking.tenantId(),
                booking.bookingId()
        );
    }

    private long historyCount() {

        return jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                          FROM appointment_reschedule_history
                         WHERE tenant_id = ?
                           AND appointment_id = ?
                        """,
                Long.class,
                booking.tenantId(),
                booking.bookingId()
        );
    }

    private long idempotencyCount() {

        return jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                          FROM public_booking_reschedule_idempotency
                         WHERE tenant_id = ?
                           AND booking_id = ?
                        """,
                Long.class,
                booking.tenantId(),
                booking.bookingId()
        );
    }

    private long resultRevision() {

        return jdbc.queryForObject(
                """
                        SELECT result_schedule_revision
                          FROM public_booking_reschedule_idempotency
                         WHERE tenant_id = ?
                           AND booking_id = ?
                        """,
                Long.class,
                booking.tenantId(),
                booking.bookingId()
        );
    }

    private String rescheduleActorType() {

        return jdbc.queryForObject(
                """
                        SELECT actor_type
                          FROM appointment_reschedule_history
                         WHERE tenant_id = ?
                           AND appointment_id = ?
                        """,
                String.class,
                booking.tenantId(),
                booking.bookingId()
        );
    }

    private MvcResult cancel(
            String rawToken
    ) throws Exception {

        String body = mapper.writeValueAsString(
                Map.of(
                        "reason",
                        "Cancelamento concorrente"
                )
        );

        return mvc.perform(
                        post(
                                "/api/v1/public/{slug}/bookings/"
                                        + "{bookingId}/cancel",
                                booking.slug(),
                                booking.bookingId()
                        )
                                .header(
                                        HttpHeaders.AUTHORIZATION,
                                        "Bearer " + rawToken
                                )
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(body)
                                .with(request -> {

                                    request.setRemoteAddr(
                                            "192.0.2.120"
                                    );

                                    return request;
                                })
                )
                .andReturn();
    }

    private long cancellationHistoryCount() {

        return jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                          FROM appointment_status_history
                         WHERE tenant_id = ?
                           AND appointment_id = ?
                           AND new_status = 'CANCELLED'
                        """,
                Long.class,
                booking.tenantId(),
                booking.bookingId()
        );
    }

    private void revokeToken(String rawToken) {

        PublicBookingAccessToken accessToken =
                tokens.findForUpdate(
                        booking.tenantId(),
                        booking.bookingId(),
                        crypto.hashToken(rawToken)
                ).orElseThrow();

        boolean revoked = tokens.revoke(
                booking.tenantId(),
                booking.bookingId(),
                accessToken.id(),
                mutableClock.instant()
        );

        assertThat(revoked).isTrue();
    }

    private void assertNoRescheduleMutation() {

        assertThat(currentStart())
                .isEqualTo(originalStart);

        assertThat(currentRevision())
                .isZero();

        assertThat(historyCount())
                .isZero();

        assertThat(idempotencyCount())
                .isZero();
    }

    private int expireOverlappingBooking() {

        return transactions.execute(transaction ->
                expirationUseCase.execute(
                        booking.tenantId(),
                        fixture.professionalId(),
                        originalStart,
                        originalStart.plus(
                                60,
                                ChronoUnit.MINUTES
                        )
                )
        );
    }

    private long expirationHistoryCount() {

        return jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                        FROM appointment_status_history
                        WHERE tenant_id = ?
                          AND appointment_id = ?
                          AND new_status = 'EXPIRED'
                        """,
                Long.class,
                booking.tenantId(),
                booking.bookingId()
        );
    }

    private <T> T executeAfterFirstBookingMutation(
            Runnable firstMutation,
            Callable<T> concurrentMutation
    ) throws Exception {

        return executeAfterFirstBookingMutation(
                firstMutation,
                concurrentMutation,
                false
        );
    }

    private <T> T executeAfterFirstBookingMutation(
            Runnable firstMutation,
            Callable<T> concurrentMutation,
            boolean rollbackFirstTransaction
    ) throws Exception {

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

        CompletableFuture<Integer> blockingPid =
                new CompletableFuture<>();

        CountDownLatch releaseFirstTransaction =
                new CountDownLatch(1);

        Future<?> first = executor.submit(() -> {

            try {

                transactions.executeWithoutResult(transaction -> {

                    int pid = PostgresConcurrencyTestSupport
                            .currentBackendPid(jdbc);

                    firstMutation.run();

                    blockingPid.complete(pid);

                    PostgresConcurrencyTestSupport.awaitLatch(
                            releaseFirstTransaction,
                            Duration.ofSeconds(40)
                    );

                    if (rollbackFirstTransaction) {

                        transaction.setRollbackOnly();
                    }
                });

            } catch (RuntimeException | Error exception) {

                blockingPid.completeExceptionally(exception);

                throw exception;
            }
        });

        Future<T> second = null;

        try {

            int pid = blockingPid.get(
                    TIMEOUT.toSeconds(),
                    TimeUnit.SECONDS
            );

            assertThat(pid).isPositive();

            assertThat(first.isDone()).isFalse();

            second = executor.submit(concurrentMutation);

            PostgresConcurrencyTestSupport.awaitBlockedSessions(
                    jdbc,
                    pid,
                    1,
                    TIMEOUT
            );

            assertThat(first.isDone()).isFalse();

            assertThat(second.isDone()).isFalse();

            assertThat(
                    PostgresConcurrencyTestSupport
                            .blockedSessionCount(jdbc, pid)
            ).isGreaterThanOrEqualTo(1);

            releaseFirstTransaction.countDown();

            first.get(
                    50,
                    TimeUnit.SECONDS
            );

            return second.get(
                    50,
                    TimeUnit.SECONDS
            );

        } finally {

            releaseFirstTransaction.countDown();

            executor.shutdown();

            try {

                if (!executor.awaitTermination(
                        50,
                        TimeUnit.SECONDS
                )) {

                    first.cancel(true);

                    if (second != null) {

                        second.cancel(true);
                    }

                    executor.shutdownNow();

                    if (!executor.awaitTermination(
                            10,
                            TimeUnit.SECONDS
                    )) {

                        throw new AssertionError(
                                "As threads concorrentes "
                                        + "não foram finalizadas."
                        );
                    }
                }

            } catch (InterruptedException exception) {

                executor.shutdownNow();

                Thread.currentThread().interrupt();

                throw exception;
            }
        }
    }

    private Booking reloadConcurrentBooking() {

        return bookingRepository.findById(
                booking.tenantId(),
                booking.bookingId()
        ).orElseThrow();
    }

    private List<BookingRescheduleHistory> persistedRescheduleHistory() {

        return List.copyOf(
                rescheduleHistoryRepository.findByBookingId(
                        booking.tenantId(),
                        booking.bookingId()
                )
        );
    }

    private void assertPhysicalIntervalReleased(
            Instant occupiedStart,
            Instant occupiedEnd
    ) {

        Long occupied = jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                          FROM appointments
                         WHERE tenant_id = ?
                           AND professional_id = ?
                           AND occupied_start_at < ?
                           AND occupied_end_at > ?
                           AND status IN (
                               'PENDING_CONFIRMATION',
                               'CONFIRMED',
                               'COMPLETED'
                           )
                        """,
                Long.class,
                booking.tenantId(),
                fixture.professionalId(),
                Timestamp.from(occupiedEnd),
                Timestamp.from(occupiedStart)
        );

        assertThat(occupied).isZero();
    }

    private void assertPublicCancellationAudit(
            Booking beforeCancellation,
            Booking cancelled,
            String expectedReason
    ) {

        Long matchingHistory = jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                          FROM appointment_status_history
                         WHERE tenant_id = ?
                           AND appointment_id = ?
                           AND previous_status = ?
                           AND new_status = 'CANCELLED'
                           AND actor_type = 'PUBLIC_CUSTOMER'
                           AND actor_customer_id = ?
                           AND changed_by IS NULL
                           AND reason = ?
                           AND changed_at = ?
                        """,
                Long.class,
                cancelled.tenantId(),
                cancelled.id(),
                beforeCancellation.status().name(),
                cancelled.customerId(),
                expectedReason,
                Timestamp.from(cancelled.updatedAt())
        );

        assertThat(matchingHistory).isEqualTo(1L);

        Long totalCancellationHistory = jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                          FROM appointment_status_history
                         WHERE tenant_id = ?
                           AND appointment_id = ?
                           AND new_status = 'CANCELLED'
                        """,
                Long.class,
                cancelled.tenantId(),
                cancelled.id()
        );

        assertThat(totalCancellationHistory).isEqualTo(1L);

        assertThat(cancelled.updatedAt())
                .isBefore(cancelled.start());

        assertThat(cancelled.updatedAt().getNano() % 1000)
                .isZero();
    }

    private void assertPublicRescheduleIntegrity(
            Booking before,
            Booking rescheduled,
            Instant expectedStart,
            String expectedReason
    ) {

        assertThat(rescheduled.status())
                .isEqualTo(before.status());

        assertThat(rescheduled.start())
                .isEqualTo(expectedStart);

        assertThat(rescheduled.end())
                .isEqualTo(
                        expectedStart.plus(
                                before.durationMinutesSnapshot(),
                                ChronoUnit.MINUTES
                        )
                );

        assertThat(rescheduled.occupiedStart())
                .isEqualTo(
                        expectedStart.minus(
                                before.bufferBeforeMinutesSnapshot(),
                                ChronoUnit.MINUTES
                        )
                );

        assertThat(rescheduled.occupiedEnd())
                .isEqualTo(
                        rescheduled.end().plus(
                                before.bufferAfterMinutesSnapshot(),
                                ChronoUnit.MINUTES
                        )
                );

        assertThat(rescheduled.scheduleRevision())
                .isEqualTo(before.scheduleRevision() + 1);

        assertThat(rescheduled)
                .usingRecursiveComparison()
                .ignoringFields(
                        "start",
                        "end",
                        "occupiedStart",
                        "occupiedEnd",
                        "updatedAt",
                        "scheduleRevision"
                )
                .isEqualTo(before);

        List<BookingRescheduleHistory> history =
                persistedRescheduleHistory();

        assertThat(history).hasSize(1);

        BookingRescheduleHistory entry = history.getFirst();

        assertThat(entry.tenantId())
                .isEqualTo(before.tenantId());

        assertThat(entry.bookingId())
                .isEqualTo(before.id());

        assertThat(entry.previousStartAt())
                .isEqualTo(before.start());

        assertThat(entry.previousEndAt())
                .isEqualTo(before.end());

        assertThat(entry.newStartAt())
                .isEqualTo(rescheduled.start());

        assertThat(entry.newEndAt())
                .isEqualTo(rescheduled.end());

        assertThat(entry.actorType())
                .isEqualTo(BookingActorType.PUBLIC_CUSTOMER);

        assertThat(entry.actorCustomerId())
                .isEqualTo(before.customerId());

        assertThat(entry.changedBy()).isNull();

        assertThat(entry.reason())
                .isEqualTo(expectedReason);

        assertThat(entry.changedAt())
                .isEqualTo(rescheduled.updatedAt());

        assertThat(idempotencyCount()).isEqualTo(1L);

        assertThat(resultRevision())
                .isEqualTo(rescheduled.scheduleRevision());
    }

    private Booking prepareCrossChannelBooking(
            BookingStatus initialStatus
    ) {

        if (initialStatus == BookingStatus.PENDING_CONFIRMATION) {

            Instant expiration = crossChannelDatabaseNow()
                    .plus(30, ChronoUnit.MINUTES)
                    .truncatedTo(ChronoUnit.MICROS);

            int updated = jdbc.update(
                    """
                            UPDATE appointments
                               SET status = 'PENDING_CONFIRMATION',
                                   expires_at = ?,
                                   updated_at = clock_timestamp()
                             WHERE tenant_id = ?
                               AND id = ?
                               AND status = 'CONFIRMED'
                            """,
                    Timestamp.from(expiration),
                    booking.tenantId(),
                    booking.bookingId()
            );

            assertThat(updated).isEqualTo(1);
        }

        Booking current = reloadConcurrentBooking();

        assertThat(current.status())
                .isEqualTo(initialStatus);

        assertThat(current.scheduleRevision())
                .isZero();

        assertThat(current.start())
                .isEqualTo(originalStart);

        assertThat(persistedRescheduleHistory())
                .isEmpty();

        assertThat(idempotencyCount())
                .isZero();

        assertThat(cancellationHistoryCount())
                .isZero();

        assertThat(expirationHistoryCount())
                .isZero();

        if (initialStatus == BookingStatus.PENDING_CONFIRMATION) {

            assertThat(current.expiresAt())
                    .isNotNull()
                    .isAfter(crossChannelDatabaseNow());
        }

        return current;
    }

    private Instant crossChannelDatabaseNow() {

        return jdbc.queryForObject(
                "SELECT clock_timestamp()",
                java.time.OffsetDateTime.class
        ).toInstant();
    }

    private UUID createCrossChannelAdministrator() {

        UUID administratorId = UUID.randomUUID();

        transactions.executeWithoutResult(transaction -> {

            int insertedUser = jdbc.update(
                    """
                            INSERT INTO users (
                                id,
                                email,
                                password_hash,
                                full_name,
                                status
                            )
                            VALUES (?, ?, ?, ?, 'ACTIVE')
                            """,
                    administratorId,
                    "cross-channel-" + administratorId
                            + "@example.test",
                    "test-only",
                    "Administrador de concorrencia"
            );

            assertThat(insertedUser).isEqualTo(1);

            int insertedMembership = jdbc.update(
                    """
                            INSERT INTO tenant_memberships (
                                tenant_id,
                                user_id,
                                role,
                                status
                            )
                            VALUES (?, ?, 'TENANT_STAFF', 'ACTIVE')
                            """,
                    booking.tenantId(),
                    administratorId
            );

            assertThat(insertedMembership).isEqualTo(1);
        });

        return administratorId;
    }

    private List<BookingStatusHistory> crossChannelStatusHistory() {

        return List.copyOf(
                statusHistoryRepository.findByBookingId(
                        booking.tenantId(),
                        booking.bookingId()
                )
        );
    }

    private long crossChannelQuotaConsumption(
            String policy
    ) {

        Long consumed = jdbc.queryForObject(
                """
                        SELECT COALESCE(SUM(request_count), 0)
                          FROM rate_limit_counters
                         WHERE policy = ?
                        """,
                Long.class,
                policy
        );

        assertThat(consumed).isNotNull();

        return consumed;
    }

    private void assertCrossChannelCancellationFirst(
            BookingStatus initialStatus,
            boolean publicCancellationFirst
    ) throws Exception {

        Booking before = prepareCrossChannelBooking(
                initialStatus
        );

        UUID administratorId =
                createCrossChannelAdministrator();

        UUID idempotencyKey = UUID.randomUUID();

        String cancellationReason =
                "Cancelamento publico antes do reagendamento administrativo";

        String rescheduleReason =
                "Reagendamento administrativo concorrente";

        List<BookingStatusHistory> statusHistoryBefore =
                crossChannelStatusHistory();

        List<BookingRescheduleHistory> rescheduleHistoryBefore =
                persistedRescheduleHistory();

        long cancelQuotaBefore =
                crossChannelQuotaConsumption(CROSS_CANCEL_POLICY);

        long rescheduleQuotaBefore =
                crossChannelQuotaConsumption(CROSS_RESCHEDULE_POLICY);

        Instant lowerBound = crossChannelDatabaseNow();

        AtomicReference<Booking> firstResult =
                new AtomicReference<>();

        Boolean rejected = executeAfterFirstBookingMutation(

                // =============================================
                // PRIMEIRA TRANSACAO: CANCELAMENTO
                // =============================================

                () -> {

                    if (publicCancellationFirst) {

                        var result = publicCancellation.execute(
                                booking.slug(),
                                booking.bookingId(),
                                tokenA,
                                cancellationReason
                        );

                        assertThat(result.status())
                                .isEqualTo(BookingStatus.CANCELLED);

                    } else {

                        Booking result = adminCancellation.execute(
                                booking.tenantId(),
                                booking.bookingId(),
                                administratorId
                        );

                        assertThat(result.status())
                                .isEqualTo(BookingStatus.CANCELLED);
                    }

                    Booking cancelled = reloadConcurrentBooking();

                    assertThat(cancelled.status())
                            .isEqualTo(BookingStatus.CANCELLED);

                    assertThat(cancelled.start())
                            .isEqualTo(before.start());

                    assertThat(cancelled.scheduleRevision())
                            .isEqualTo(before.scheduleRevision());

                    assertThat(cancellationHistoryCount())
                            .isEqualTo(1L);

                    assertThat(persistedRescheduleHistory())
                            .containsExactlyElementsOf(
                                    rescheduleHistoryBefore
                            );

                    assertThat(idempotencyCount())
                            .isZero();

                    firstResult.set(cancelled);
                },

                // =============================================
                // SEGUNDA TRANSACAO: REAGENDAMENTO
                // =============================================

                () -> {

                    if (publicCancellationFirst) {

                        assertThatThrownBy(
                                () -> adminReschedule.execute(
                                        booking.tenantId(),
                                        booking.bookingId(),
                                        targetA,
                                        administratorId,
                                        rescheduleReason
                                )
                        ).isInstanceOf(
                                BookingConflictException.class
                        );

                    } else {

                        MvcResult result = reschedule(
                                tokenB,
                                idempotencyKey,
                                before.start(),
                                before.scheduleRevision(),
                                targetA
                        );

                        assertThat(
                                result.getResponse().getStatus()
                        ).isEqualTo(409);
                    }

                    return true;
                }
        );

        assertThat(rejected).isTrue();

        Instant upperBound = crossChannelDatabaseNow();

        Booking after = reloadConcurrentBooking();

        assertThat(firstResult.get()).isNotNull();

        // O reagendamento rejeitado nao pode modificar
        // nenhum atributo do cancelamento confirmado.
        assertThat(after)
                .isEqualTo(firstResult.get());

        assertCrossChannelCancellationIntegrity(
                before,
                after,
                statusHistoryBefore,
                publicCancellationFirst,
                administratorId,
                publicCancellationFirst
                        ? cancellationReason
                        : null,
                lowerBound,
                upperBound
        );

        assertThat(persistedRescheduleHistory())
                .containsExactlyElementsOf(
                        rescheduleHistoryBefore
                );

        assertThat(idempotencyCount())
                .isZero();

        assertThat(expirationHistoryCount())
                .isZero();

        assertThat(
                crossChannelQuotaConsumption(CROSS_CANCEL_POLICY)
        ).isEqualTo(
                cancelQuotaBefore
                        + (publicCancellationFirst ? 1L : 0L)
        );

        assertThat(
                crossChannelQuotaConsumption(CROSS_RESCHEDULE_POLICY)
        ).isEqualTo(
                rescheduleQuotaBefore
                        + (publicCancellationFirst ? 0L : 1L)
        );

        // O horario original deve estar liberado.
        assertPhysicalIntervalReleased(
                before.occupiedStart(),
                before.occupiedEnd()
        );

        // O horario solicitado pelo reagendamento rejeitado
        // tambem deve permanecer livre.
        assertPhysicalIntervalReleased(
                targetA.minus(
                        before.bufferBeforeMinutesSnapshot(),
                        ChronoUnit.MINUTES
                ),
                targetA.plus(
                        before.durationMinutesSnapshot()
                                + before.bufferAfterMinutesSnapshot(),
                        ChronoUnit.MINUTES
                )
        );

        assertCrossChannelNoOverrideAudit();
    }

    private void assertCrossChannelRescheduleFirst(
            BookingStatus initialStatus,
            boolean publicRescheduleFirst
    ) throws Exception {

        Booking before = prepareCrossChannelBooking(
                initialStatus
        );

        UUID administratorId =
                createCrossChannelAdministrator();

        UUID idempotencyKey = UUID.randomUUID();

        String rescheduleReason =
                "Reagendamento antes do cancelamento cruzado";

        String publicCancellationReason =
                "Cancelamento concorrente";

        List<BookingStatusHistory> statusHistoryBefore =
                crossChannelStatusHistory();

        long cancelQuotaBefore =
                crossChannelQuotaConsumption(CROSS_CANCEL_POLICY);

        long rescheduleQuotaBefore =
                crossChannelQuotaConsumption(CROSS_RESCHEDULE_POLICY);

        Instant lowerBound = crossChannelDatabaseNow();

        AtomicReference<Booking> firstResult =
                new AtomicReference<>();

        AtomicReference<Booking> administrativeCancellationResult =
                new AtomicReference<>();

        Boolean cancelled = executeAfterFirstBookingMutation(

                // =============================================
                // PRIMEIRA TRANSACAO: REAGENDAMENTO
                // =============================================

                () -> {

                    if (publicRescheduleFirst) {

                        var result = publicReschedule.execute(
                                booking.slug(),
                                booking.bookingId(),
                                tokenA,
                                idempotencyKey,
                                before.start(),
                                before.scheduleRevision(),
                                targetA,
                                rescheduleReason
                        );

                        assertThat(result.status())
                                .isEqualTo(initialStatus);

                        assertThat(result.scheduleRevision())
                                .isEqualTo(
                                        before.scheduleRevision() + 1
                                );

                        assertThat(result.replayed())
                                .isFalse();

                    } else {

                        Booking result = adminReschedule.execute(
                                booking.tenantId(),
                                booking.bookingId(),
                                targetA,
                                administratorId,
                                rescheduleReason
                        );

                        assertThat(result.status())
                                .isEqualTo(initialStatus);

                        assertThat(result.scheduleRevision())
                                .isEqualTo(
                                        before.scheduleRevision() + 1
                                );
                    }

                    Booking rescheduled =
                            reloadConcurrentBooking();

                    assertCrossChannelRescheduleIntegrity(
                            before,
                            rescheduled,
                            publicRescheduleFirst,
                            administratorId,
                            rescheduleReason
                    );

                    // Reagendamento nao representa
                    // uma transicao de status.
                    assertThat(crossChannelStatusHistory())
                            .containsExactlyElementsOf(
                                    statusHistoryBefore
                            );

                    assertThat(cancellationHistoryCount())
                            .isZero();

                    firstResult.set(rescheduled);
                },

                // =============================================
                // SEGUNDA TRANSACAO: CANCELAMENTO
                // =============================================

                () -> {

                    if (publicRescheduleFirst) {

                        Booking result = adminCancellation.execute(
                                booking.tenantId(),
                                booking.bookingId(),
                                administratorId
                        );

                        assertThat(result.status())
                                .isEqualTo(BookingStatus.CANCELLED);

                        administrativeCancellationResult.set(
                                result
                        );

                    } else {

                        MvcResult result = cancel(tokenB);

                        assertThat(
                                result.getResponse().getStatus()
                        ).isEqualTo(200);

                        var response = mapper.readTree(
                                result.getResponse()
                                        .getContentAsString()
                        );

                        assertThat(
                                response.get("status").stringValue()
                        ).isEqualTo("CANCELLED");
                    }

                    return true;
                }
        );

        assertThat(cancelled).isTrue();

        Instant upperBound = crossChannelDatabaseNow();

        Booking rescheduled = firstResult.get();

        assertThat(rescheduled).isNotNull();

        Booking after = reloadConcurrentBooking();

        assertThat(after.status())
                .isEqualTo(BookingStatus.CANCELLED);

        if (publicRescheduleFirst) {

            assertThat(
                    administrativeCancellationResult.get()
            ).isEqualTo(after);
        }

        assertCrossChannelCancellationIntegrity(
                rescheduled,
                after,
                statusHistoryBefore,
                !publicRescheduleFirst,
                administratorId,
                publicRescheduleFirst
                        ? null
                        : publicCancellationReason,
                lowerBound,
                upperBound
        );

        assertThat(after.start())
                .isEqualTo(targetA);

        assertThat(after.scheduleRevision())
                .isEqualTo(before.scheduleRevision() + 1);

        // O cancelamento nao pode remover ou modificar
        // o historico do reagendamento confirmado.
        assertCrossChannelRescheduleIntegrity(
                before,
                rescheduled,
                publicRescheduleFirst,
                administratorId,
                rescheduleReason
        );

        assertThat(expirationHistoryCount())
                .isZero();

        assertThat(
                crossChannelQuotaConsumption(CROSS_CANCEL_POLICY)
        ).isEqualTo(
                cancelQuotaBefore
                        + (publicRescheduleFirst ? 0L : 1L)
        );

        assertThat(
                crossChannelQuotaConsumption(CROSS_RESCHEDULE_POLICY)
        ).isEqualTo(
                rescheduleQuotaBefore
                        + (publicRescheduleFirst ? 1L : 0L)
        );

        // Tanto a origem quanto o destino devem estar livres.
        assertPhysicalIntervalReleased(
                before.occupiedStart(),
                before.occupiedEnd()
        );

        assertPhysicalIntervalReleased(
                rescheduled.occupiedStart(),
                rescheduled.occupiedEnd()
        );

        assertCrossChannelNoOverrideAudit();
    }

    private void assertCrossChannelCancellationIntegrity(
            Booking beforeCancellation,
            Booking cancelled,
            List<BookingStatusHistory> historyBefore,
            boolean publicActor,
            UUID administratorId,
            String expectedReason,
            Instant lowerBound,
            Instant upperBound
    ) {

        assertThat(cancelled.status())
                .isEqualTo(BookingStatus.CANCELLED);

        assertThat(cancelled)
                .usingRecursiveComparison()
                .ignoringFields(
                        "status",
                        "updatedAt"
                )
                .isEqualTo(beforeCancellation);

        assertThat(cancelled.scheduleRevision())
                .isEqualTo(
                        beforeCancellation.scheduleRevision()
                );

        assertThat(cancelled.updatedAt())
                .isAfterOrEqualTo(lowerBound)
                .isBeforeOrEqualTo(upperBound)
                .isBefore(cancelled.start());

        assertThat(cancelled.updatedAt().getNano() % 1000)
                .isZero();

        if (beforeCancellation.status()
                == BookingStatus.PENDING_CONFIRMATION) {

            assertThat(cancelled.expiresAt())
                    .isEqualTo(beforeCancellation.expiresAt());

            assertThat(cancelled.updatedAt())
                    .isBefore(cancelled.expiresAt());
        }

        List<BookingStatusHistory> historyAfter =
                crossChannelStatusHistory();

        assertThat(historyAfter)
                .hasSize(historyBefore.size() + 1)
                .containsAll(historyBefore);

        List<BookingStatusHistory> newEntries =
                historyAfter.stream()
                        .filter(entry -> !historyBefore.contains(entry))
                        .toList();

        assertThat(newEntries).hasSize(1);

        BookingStatusHistory cancellation =
                newEntries.getFirst();

        assertThat(cancellation.tenantId())
                .isEqualTo(cancelled.tenantId());

        assertThat(cancellation.bookingId())
                .isEqualTo(cancelled.id());

        assertThat(cancellation.previousStatus())
                .isEqualTo(beforeCancellation.status());

        assertThat(cancellation.newStatus())
                .isEqualTo(BookingStatus.CANCELLED);

        assertThat(cancellation.changedAt())
                .isEqualTo(cancelled.updatedAt());

        assertThat(cancellation.reason())
                .isEqualTo(expectedReason);

        if (publicActor) {

            assertThat(cancellation.actorType())
                    .isEqualTo(BookingActorType.PUBLIC_CUSTOMER);

            assertThat(cancellation.actorCustomerId())
                    .isEqualTo(cancelled.customerId());

            assertThat(cancellation.changedBy())
                    .isNull();

            assertPublicCancellationAudit(
                    beforeCancellation,
                    cancelled,
                    expectedReason
            );

        } else {

            assertThat(cancellation.actorType())
                    .isEqualTo(BookingActorType.ADMIN_USER);

            assertThat(cancellation.changedBy())
                    .isEqualTo(administratorId);

            assertThat(cancellation.actorCustomerId())
                    .isNull();
        }

        assertThat(cancellationHistoryCount())
                .isEqualTo(1L);
    }

    private void assertCrossChannelRescheduleIntegrity(
            Booking before,
            Booking rescheduled,
            boolean publicActor,
            UUID administratorId,
            String expectedReason
    ) {

        if (publicActor) {

            assertPublicRescheduleIntegrity(
                    before,
                    rescheduled,
                    targetA,
                    expectedReason
            );

            return;
        }

        assertThat(rescheduled.status())
                .isEqualTo(before.status());

        assertThat(rescheduled.start())
                .isEqualTo(targetA);

        assertThat(rescheduled.end())
                .isEqualTo(
                        targetA.plus(
                                before.durationMinutesSnapshot(),
                                ChronoUnit.MINUTES
                        )
                );

        assertThat(rescheduled.occupiedStart())
                .isEqualTo(
                        targetA.minus(
                                before.bufferBeforeMinutesSnapshot(),
                                ChronoUnit.MINUTES
                        )
                );

        assertThat(rescheduled.occupiedEnd())
                .isEqualTo(
                        rescheduled.end().plus(
                                before.bufferAfterMinutesSnapshot(),
                                ChronoUnit.MINUTES
                        )
                );

        assertThat(rescheduled.scheduleRevision())
                .isEqualTo(before.scheduleRevision() + 1);

        assertThat(rescheduled)
                .usingRecursiveComparison()
                .ignoringFields(
                        "start",
                        "end",
                        "occupiedStart",
                        "occupiedEnd",
                        "updatedAt",
                        "scheduleRevision"
                )
                .isEqualTo(before);

        List<BookingRescheduleHistory> history =
                persistedRescheduleHistory();

        assertThat(history).hasSize(1);

        BookingRescheduleHistory entry =
                history.getFirst();

        assertThat(entry.tenantId())
                .isEqualTo(before.tenantId());

        assertThat(entry.bookingId())
                .isEqualTo(before.id());

        assertThat(entry.previousStartAt())
                .isEqualTo(before.start());

        assertThat(entry.previousEndAt())
                .isEqualTo(before.end());

        assertThat(entry.newStartAt())
                .isEqualTo(rescheduled.start());

        assertThat(entry.newEndAt())
                .isEqualTo(rescheduled.end());

        assertThat(entry.actorType())
                .isEqualTo(BookingActorType.ADMIN_USER);

        assertThat(entry.changedBy())
                .isEqualTo(administratorId);

        assertThat(entry.actorCustomerId())
                .isNull();

        assertThat(entry.reason())
                .isEqualTo(expectedReason);

        assertThat(entry.changedAt())
                .isEqualTo(rescheduled.updatedAt());

        // Reagendamento administrativo nao utiliza
        // a tabela de idempotencia do portal publico.
        assertThat(idempotencyCount())
                .isZero();
    }

    private void assertCrossChannelNoOverrideAudit() {

        Long auditCount = jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                          FROM booking_policy_override_audit
                         WHERE tenant_id = ?
                           AND booking_id = ?
                           AND operation IN (
                               'CANCEL',
                               'RESCHEDULE'
                           )
                        """,
                Long.class,
                booking.tenantId(),
                booking.bookingId()
        );

        assertThat(auditCount).isZero();
    }

    private PublicBookingRescheduleIdempotency persistedIdempotencyResult(UUID idempotencyKey) {

        return transactions.execute(transaction ->

                rescheduleIdempotencyRepository.find(
                        booking.tenantId(),
                        booking.bookingId(),
                        idempotencyKey
                ).orElseThrow()
        );
    }

    private void assertIdempotencyResultAbsent(UUID idempotencyKey) {

        transactions.executeWithoutResult(transaction -> {

            assertThat(
                    rescheduleIdempotencyRepository.find(
                            booking.tenantId(),
                            booking.bookingId(),
                            idempotencyKey
                    )
            ).isEmpty();
        });
    }

    private void assertPersistedIdempotencyResult(
            PublicBookingRescheduleIdempotency persisted,
            UUID idempotencyKey,
            ReschedulePublicBookingUseCase.Result result
    ) {

        assertThat(persisted.tenantId())
                .isEqualTo(booking.tenantId());

        assertThat(persisted.bookingId())
                .isEqualTo(booking.bookingId());

        assertThat(persisted.idempotencyKey())
                .isEqualTo(idempotencyKey);

        assertThat(persisted.requestHash())
                .matches("^[a-f0-9]{64}$");

        assertThat(persisted.resultStart())
                .isEqualTo(result.start());

        assertThat(persisted.resultEnd())
                .isEqualTo(result.end());

        assertThat(persisted.resultStatus())
                .isEqualTo(result.status());

        assertThat(persisted.resultScheduleRevision())
                .isEqualTo(result.scheduleRevision());

        assertThat(persisted.resultCanCancel())
                .isEqualTo(result.actions().canCancel());

        assertThat(persisted.resultCanReschedule())
                .isEqualTo(result.actions().canReschedule());

        assertThat(persisted.createdAt())
                .isNotNull();

        assertThat(persisted.createdAt().getNano() % 1000)
                .isZero();
    }

    private void assertPhysicalIntervalOccupied(
            Booking expected
    ) {

        Long occupied = jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                          FROM appointments
                         WHERE tenant_id = ?
                           AND id = ?
                           AND professional_id = ?
                           AND occupied_start_at = ?
                           AND occupied_end_at = ?
                           AND status IN (
                               'PENDING_CONFIRMATION',
                               'CONFIRMED',
                               'COMPLETED'
                           )
                        """,
                Long.class,
                expected.tenantId(),
                expected.id(),
                expected.professionalId(),
                Timestamp.from(expected.occupiedStart()),
                Timestamp.from(expected.occupiedEnd())
        );

        assertThat(occupied).isEqualTo(1L);
    }
}
