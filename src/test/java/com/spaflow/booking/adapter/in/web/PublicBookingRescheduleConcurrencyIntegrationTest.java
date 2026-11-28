package com.spaflow.booking.adapter.in.web;

import com.spaflow.booking.application.port.out.BookingPolicyRepositoryPort;
import com.spaflow.booking.application.port.out.BookingRepositoryPort;
import com.spaflow.booking.application.port.out.PublicBookingAccessTokenRepositoryPort;
import com.spaflow.booking.application.usecase.ExpireProfessionalPendingBookingsUseCase;
import com.spaflow.booking.application.usecase.PublicBookingAccessTokenCryptoService;
import com.spaflow.booking.application.usecase.RescheduleBookingUseCase;
import com.spaflow.booking.domain.model.Booking;
import com.spaflow.booking.domain.model.BookingPolicy;
import com.spaflow.booking.domain.model.PublicBookingAccessToken;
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

import static org.assertj.core.api.Assertions.assertThat;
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
                           AND actor_type = 'PUBLIC_CUSTOMER'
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
}
