
package com.spaflow.booking.application.usecase;

import com.spaflow.booking.application.port.out.BookingRepositoryPort;
import com.spaflow.booking.application.port.out.PublicBookingAccessTokenRepositoryPort;
import com.spaflow.booking.domain.exception.BookingConflictException;
import com.spaflow.booking.domain.model.Booking;
import com.spaflow.booking.domain.model.BookingStatus;
import com.spaflow.booking.domain.model.PublicBookingAccessToken;
import com.spaflow.booking.support.OrderedScheduleConcurrencyTestSupport;
import com.spaflow.booking.support.PostgresConcurrencyTestSupport;
import com.spaflow.booking.support.PublicBookingIntegrationTestSupport;
import com.spaflow.professional.application.port.in.ManageProfessionalsUseCase;
import com.spaflow.professional.domain.model.ProfessionalStatus;
import com.spaflow.service.application.port.in.ManageServiceCatalogUseCase;
import com.spaflow.service.domain.model.ServiceStatus;
import com.spaflow.shared.application.port.out.ScheduleLockPort;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

class BookingRescheduleOperationalEligibilityConcurrencyIntegrationTest
        extends PublicBookingIntegrationTestSupport {

    private static final String REASON = "Reagendamento concorrente com alteração de catálogo";

    @Autowired
    private BookingRepositoryPort bookings;

    @Autowired
    private ConfirmBookingUseCase confirmBooking;

    @Autowired
    private RescheduleBookingUseCase rescheduleBooking;

    @Autowired
    private ManageProfessionalsUseCase professionals;

    @Autowired
    private ManageServiceCatalogUseCase catalog;

    @Autowired
    private ScheduleLockPort scheduleLock;

    @Autowired
    private ReschedulePublicBookingUseCase reschedulePublicBooking;

    @Autowired
    private PublicBookingAccessTokenRepositoryPort accessTokens;

    @Autowired
    private PublicBookingAccessTokenCryptoService accessTokenCrypto;

    private Fixture fixture;

    private PublicBookingFixture booking;

    private UUID administrator;

    private Instant originalStart;

    private Instant destination;

    @PersistenceContext
    private EntityManager entityManager;

    private enum EligibilityMutation {

        SERVICE_DEACTIVATION,

        PROFESSIONAL_DEACTIVATION,

        ASSOCIATION_REMOVAL
    }

    // =====================================================
    // PREPARAÇÃO
    // =====================================================

    @BeforeEach
    void prepareBooking() throws Exception {

        fixture = createFixture();

        booking = createPublicBooking(fixture);

        administrator = createAdministrator();

        originalStart = fixture.start();

        destination = originalStart.plus(
                2,
                ChronoUnit.HOURS
        );

        confirmBooking.execute(
                fixture.tenantId(),
                booking.bookingId(),
                administrator
        );

        Booking persisted = persistedBooking();

        assertThat(persisted.status())
                .isEqualTo(BookingStatus.CONFIRMED);

        assertThat(persisted.start())
                .isEqualTo(originalStart);

        assertThat(persisted.scheduleRevision())
                .isZero();

        assertThat(isOperationallyEligible())
                .isTrue();

        assertThat(rescheduleHistoryCount())
                .isZero();

        assertThat(idempotencyCount())
                .isZero();
    }

    // =====================================================
    // CON-01, CON-03, CON-05
    //
    // ALTERAÇÃO DO CATÁLOGO PRIMEIRO
    // REAGENDAMENTO ADMINISTRATIVO DEPOIS
    // =====================================================

    @ParameterizedTest(
            name = "Catálogo primeiro: {0}"
    )
    @EnumSource(EligibilityMutation.class)
    void catalogMutationCommittedFirstMustPreventAdminReschedule(
            EligibilityMutation mutation
    ) throws Exception {

        Map<String, Object> before =
                bookingRow();

        long historyBefore =
                rescheduleHistoryCount();

        long statusHistoryBefore =
                statusHistoryCount();

        long idempotencyBefore =
                idempotencyCount();

        var result =
                OrderedScheduleConcurrencyTestSupport.execute(
                        fixture.tenantId(),
                        scheduleLock,
                        transactionManager,
                        jdbc,

                        // Transação A
                        () -> {
                            applyMutation(mutation);
                            return mutation;
                        },

                        // Transação B
                        () -> catchThrowable(
                                this::executeAdminReschedule
                        )
                );

        assertThat(result.first())
                .isEqualTo(mutation);

        assertThat(result.second())
                .isInstanceOf(BookingConflictException.class)
                .hasMessage(
                        "O serviço ou profissional não está disponível para reagendamento."
                );

        assertMutationCommitted(mutation);

        assertThat(isOperationallyEligible())
                .isFalse();

        assertThat(bookingRow())
                .isEqualTo(before);

        assertThat(rescheduleHistoryCount())
                .isEqualTo(historyBefore);

        assertThat(statusHistoryCount())
                .isEqualTo(statusHistoryBefore);

        assertThat(idempotencyCount())
                .isEqualTo(idempotencyBefore);

        Booking persisted = persistedBooking();

        assertThat(persisted.start())
                .isEqualTo(originalStart);

        assertThat(persisted.scheduleRevision())
                .isZero();

        assertThat(persisted.status())
                .isEqualTo(BookingStatus.CONFIRMED);

        assertThat(physicalOccupancyCount(originalStart))
                .isEqualTo(1L);

        assertThat(physicalOccupancyCount(destination))
                .isZero();
    }

    // =====================================================
    // CON-02, CON-04, CON-06
    //
    // REAGENDAMENTO ADMINISTRATIVO PRIMEIRO
    // ALTERAÇÃO DO CATÁLOGO DEPOIS
    // =====================================================

    @ParameterizedTest(
            name = "Reagendamento administrativo primeiro: {0}"
    )
    @EnumSource(EligibilityMutation.class)
    void adminRescheduleCommittedFirstMustBePreserved(
            EligibilityMutation mutation
    ) throws Exception {

        Booking before = persistedBooking();

        Map<String, Object> snapshotBefore =
                immutableBookingSnapshot();

        long historyBefore =
                rescheduleHistoryCount();

        long statusHistoryBefore =
                statusHistoryCount();

        long idempotencyBefore =
                idempotencyCount();

        var result =
                OrderedScheduleConcurrencyTestSupport.execute(
                        fixture.tenantId(),
                        scheduleLock,
                        transactionManager,
                        jdbc,

                        // Transação A
                        this::executeAdminReschedule,

                        // Transação B
                        () -> {
                            applyMutation(mutation);
                            return mutation;
                        }
                );

        Booking rescheduled = result.first();

        assertThat(rescheduled)
                .isNotNull();

        assertThat(rescheduled.start())
                .isEqualTo(destination);

        assertThat(rescheduled.scheduleRevision())
                .isEqualTo(
                        before.scheduleRevision() + 1
                );

        assertThat(result.second())
                .isEqualTo(mutation);

        assertMutationCommitted(mutation);

        assertThat(isOperationallyEligible())
                .isFalse();

        Booking persisted = persistedBooking();

        assertThat(persisted)
                .usingRecursiveComparison()
                .ignoringFields("updatedAt")
                .isEqualTo(rescheduled);

        assertThat(persisted.updatedAt())
                .isNotNull();

        assertThat(rescheduled.updatedAt())
                .isNotNull();

        assertThat(
                Duration.between(
                        rescheduled.updatedAt(),
                        persisted.updatedAt()
                ).abs()
        )
                .as("Diferença de precisão temporal entre Java e PostgreSQL")
                .isLessThanOrEqualTo(
                        Duration.of(1, ChronoUnit.MICROS)
                );

        assertThat(persisted.status())
                .isEqualTo(before.status());

        assertThat(persisted.start())
                .isEqualTo(destination);

        assertThat(persisted.end())
                .isEqualTo(
                        before.end().plus(
                                2,
                                ChronoUnit.HOURS
                        )
                );

        assertThat(persisted.occupiedStart())
                .isEqualTo(
                        before.occupiedStart().plus(
                                2,
                                ChronoUnit.HOURS
                        )
                );

        assertThat(persisted.occupiedEnd())
                .isEqualTo(
                        before.occupiedEnd().plus(
                                2,
                                ChronoUnit.HOURS
                        )
                );

        assertThat(persisted.scheduleRevision())
                .isEqualTo(
                        before.scheduleRevision() + 1
                );

        assertThat(immutableBookingSnapshot())
                .isEqualTo(snapshotBefore);

        assertThat(rescheduleHistoryCount())
                .isEqualTo(historyBefore + 1);

        assertThat(statusHistoryCount())
                .isEqualTo(statusHistoryBefore);

        assertThat(idempotencyCount())
                .isEqualTo(idempotencyBefore);

        assertThat(physicalOccupancyCount(originalStart))
                .isZero();

        assertThat(physicalOccupancyCount(destination))
                .isEqualTo(1L);
    }

    @ParameterizedTest(
            name = "Catálogo antes do reagendamento público: {0}"
    )
    @EnumSource(EligibilityMutation.class)
    void catalogMutationCommittedFirstMustPreventPublicReschedule(
            EligibilityMutation mutation
    ) throws Exception {

        String token = issueValidAccessToken();

        UUID idempotencyKey = UUID.randomUUID();

        Map<String, Object> before = bookingRow();

        long historyBefore = rescheduleHistoryCount();

        long statusHistoryBefore = statusHistoryCount();

        long idempotencyBefore = idempotencyCount();

        var result =
                OrderedScheduleConcurrencyTestSupport.execute(
                        fixture.tenantId(),
                        scheduleLock,
                        transactionManager,
                        jdbc,

                        // Transação A: alteração do catálogo
                        () -> {
                            applyMutation(mutation);
                            return mutation;
                        },

                        // Transação B: reagendamento público
                        () -> catchThrowable(
                                () -> executePublicReschedule(
                                        token,
                                        idempotencyKey
                                )
                        )
                );

        assertThat(result.first())
                .isEqualTo(mutation);

        assertThat(result.second())
                .isInstanceOf(BookingConflictException.class)
                .hasMessage(
                        "O serviço ou profissional não está disponível para reagendamento."
                );

        assertMutationCommitted(mutation);

        assertThat(isOperationallyEligible())
                .isFalse();

        assertThat(bookingRow())
                .isEqualTo(before);

        assertThat(rescheduleHistoryCount())
                .isEqualTo(historyBefore);

        assertThat(statusHistoryCount())
                .isEqualTo(statusHistoryBefore);

        assertThat(idempotencyCount())
                .isEqualTo(idempotencyBefore);

        Booking persisted = persistedBooking();

        assertThat(persisted.status())
                .isEqualTo(BookingStatus.CONFIRMED);

        assertThat(persisted.start())
                .isEqualTo(originalStart);

        assertThat(persisted.scheduleRevision())
                .isZero();

        assertThat(physicalOccupancyCount(originalStart))
                .isEqualTo(1L);

        assertThat(physicalOccupancyCount(destination))
                .isZero();
    }

    @ParameterizedTest(
            name = "Reagendamento público antes do catálogo: {0}"
    )
    @EnumSource(EligibilityMutation.class)
    void publicRescheduleCommittedFirstMustBePreserved(
            EligibilityMutation mutation
    ) throws Exception {

        String token = issueValidAccessToken();

        UUID idempotencyKey = UUID.randomUUID();

        Booking before = persistedBooking();

        Map<String, Object> snapshotBefore =
                immutableBookingSnapshot();

        long historyBefore = rescheduleHistoryCount();

        long statusHistoryBefore = statusHistoryCount();

        long idempotencyBefore = idempotencyCount();

        var result =
                OrderedScheduleConcurrencyTestSupport.execute(
                        fixture.tenantId(),
                        scheduleLock,
                        transactionManager,
                        jdbc,

                        // Transação A: reagendamento público
                        () -> executePublicReschedule(
                                token,
                                idempotencyKey
                        ),

                        // Transação B: alteração do catálogo
                        () -> {
                            applyMutation(mutation);
                            return mutation;
                        }
                );

        var rescheduled = result.first();

        assertThat(rescheduled)
                .isNotNull();

        assertThat(rescheduled.bookingId())
                .isEqualTo(booking.bookingId());

        assertThat(rescheduled.start())
                .isEqualTo(destination);

        assertThat(rescheduled.end())
                .isEqualTo(destination.plusSeconds(3600));

        assertThat(rescheduled.status())
                .isEqualTo(BookingStatus.CONFIRMED);

        assertThat(rescheduled.scheduleRevision())
                .isEqualTo(before.scheduleRevision() + 1);

        assertThat(rescheduled.replayed())
                .isFalse();

        assertThat(result.second())
                .isEqualTo(mutation);

        assertMutationCommitted(mutation);

        assertThat(isOperationallyEligible())
                .isFalse();

        Booking persisted = persistedBooking();

        assertThat(persisted.status())
                .isEqualTo(before.status());

        assertThat(persisted.start())
                .isEqualTo(destination);

        assertThat(persisted.end())
                .isEqualTo(
                        before.end().plus(
                                2,
                                ChronoUnit.HOURS
                        )
                );

        assertThat(persisted.occupiedStart())
                .isEqualTo(
                        before.occupiedStart().plus(
                                2,
                                ChronoUnit.HOURS
                        )
                );

        assertThat(persisted.occupiedEnd())
                .isEqualTo(
                        before.occupiedEnd().plus(
                                2,
                                ChronoUnit.HOURS
                        )
                );

        assertThat(persisted.scheduleRevision())
                .isEqualTo(before.scheduleRevision() + 1);

        assertThat(immutableBookingSnapshot())
                .isEqualTo(snapshotBefore);

        assertThat(rescheduleHistoryCount())
                .isEqualTo(historyBefore + 1);

        assertThat(statusHistoryCount())
                .isEqualTo(statusHistoryBefore);

        assertThat(idempotencyCount())
                .isEqualTo(idempotencyBefore + 1);

        assertThat(physicalOccupancyCount(originalStart))
                .isZero();

        assertThat(physicalOccupancyCount(destination))
                .isEqualTo(1L);

        // =====================================================
        // VALIDAR RESULTADO IDEMPOTENTE PERSISTIDO
        // =====================================================

        Map<String, Object> idempotencyBeforeReplay =
                idempotencyRow(idempotencyKey);

        assertThat(
                idempotencyBeforeReplay.get("result_status")
        ).isEqualTo("CONFIRMED");

        assertThat(
                idempotencyBeforeReplay.get("result_schedule_revision")
        ).isEqualTo(1L);

        assertThat(
                idempotencyBeforeReplay.get("result_can_cancel")
        ).isEqualTo(
                rescheduled.actions().canCancel()
        );

        assertThat(
                idempotencyBeforeReplay.get("result_can_reschedule")
        ).isEqualTo(
                rescheduled.actions().canReschedule()
        );

        // =====================================================
        // REPLAY APÓS PERDA DA ELEGIBILIDADE
        // =====================================================

        Map<String, Object> bookingBeforeReplay =
                bookingRow();

        var replay = executePublicReschedule(
                token,
                idempotencyKey
        );

        assertThat(replay.replayed())
                .isTrue();

        assertThat(replay)
                .usingRecursiveComparison()
                .ignoringFields("replayed")
                .isEqualTo(rescheduled);

        assertThat(bookingRow())
                .isEqualTo(bookingBeforeReplay);

        assertThat(idempotencyRow(idempotencyKey))
                .isEqualTo(idempotencyBeforeReplay);

        assertThat(rescheduleHistoryCount())
                .isEqualTo(historyBefore + 1);

        assertThat(statusHistoryCount())
                .isEqualTo(statusHistoryBefore);

        assertThat(idempotencyCount())
                .isEqualTo(idempotencyBefore + 1);

        assertThat(physicalOccupancyCount(originalStart))
                .isZero();

        assertThat(physicalOccupancyCount(destination))
                .isEqualTo(1L);
    }


    @Test
    void rolledBackServiceDeactivationMustNotPreventPublicReschedule()
            throws Exception {

        String token = issueValidAccessToken();

        UUID idempotencyKey = UUID.randomUUID();

        Map<String, Object> snapshotBefore =
                immutableBookingSnapshot();

        long historyBefore = rescheduleHistoryCount();

        long statusHistoryBefore = statusHistoryCount();

        long idempotencyBefore = idempotencyCount();

        CompletableFuture<Integer> blockerPid = new CompletableFuture<>();

        CountDownLatch allowRollback = new CountDownLatch(1);

        ExecutorService executor = Executors.newFixedThreadPool(2);


        try {

            Future<?> mutationFuture = executor.submit(() -> {

                try {

                    transactions.executeWithoutResult(status -> {

                        jdbc.execute(
                                "SET LOCAL lock_timeout = '20s'"
                        );

                        jdbc.execute(
                                "SET LOCAL statement_timeout = '30s'"
                        );

                        scheduleLock.acquire(
                                fixture.tenantId()
                        );

                        catalog.changeStatus(
                                fixture.tenantId(),
                                fixture.serviceId(),
                                ServiceStatus.INACTIVE
                        );

                        entityManager.flush();

                        // A própria transação deve observar
                        // a inativação enviada ao PostgreSQL.

                        assertThat(isOperationallyEligible())
                                .isFalse();

                        status.setRollbackOnly();

                        // Identificar a sessão PostgreSQL que
                        // mantém o advisory lock do tenant.

                        blockerPid.complete(
                                PostgresConcurrencyTestSupport
                                        .currentBackendPid(jdbc)
                        );

                        awaitLatch(
                                allowRollback,
                                "Liberação do rollback"
                        );
                    });

                } catch (RuntimeException | Error exception) {

                    blockerPid.completeExceptionally(
                            exception
                    );

                    throw exception;
                }
            });

            int blockingPid = blockerPid.get(
                    15,
                    TimeUnit.SECONDS
            );

            Future<ReschedulePublicBookingUseCase.Result>
                    rescheduleFuture = executor.submit(() ->
                    executePublicReschedule(
                            token,
                            idempotencyKey
                    )
            );

            // Comprovar contenção real antes do rollback.

            PostgresConcurrencyTestSupport.awaitBlockedSessions(
                    jdbc,
                    blockingPid,
                    1,
                    Duration.ofSeconds(15)
            );

            assertThat(
                    PostgresConcurrencyTestSupport
                            .blockedSessionCount(
                                    jdbc,
                                    blockingPid
                            )
            )
                    .as("Sessões bloqueadas pela transação de catálogo")
                    .isGreaterThanOrEqualTo(1);

            // Outra sessão não deve observar a inativação
            // ainda não efetivada.

            assertThat(isOperationallyEligible())
                    .isTrue();

            assertThat(rescheduleFuture.isDone())
                    .isFalse();

            // Somente agora permitir o rollback.

            allowRollback.countDown();

        } finally {

            allowRollback.countDown();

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
    void tenantALockMustNotPreventPublicRescheduleInTenantB()
            throws Exception {

        Fixture tenantB = createFixture();

        PublicBookingFixture bookingB =
                createPublicBooking(tenantB);

        assertThat(tenantB.tenantId())
                .isNotEqualTo(fixture.tenantId());

        assertThat(bookingB.bookingId())
                .isNotEqualTo(booking.bookingId());

        String tokenB = issueValidAccessToken(
                tenantB,
                bookingB
        );

        UUID idempotencyKeyB = UUID.randomUUID();

        Instant destinationB = tenantB.start()
                .plus(2, ChronoUnit.HOURS);

        Map<String, Object> tenantABefore =
                bookingRow();

        long tenantAHistoryBefore =
                rescheduleHistoryCount();

        long tenantAStatusHistoryBefore =
                statusHistoryCount();

        long tenantAIdempotencyBefore =
                idempotencyCount();

        Booking tenantBBookingBefore = bookings.findById(
                tenantB.tenantId(),
                bookingB.bookingId()
        ).orElseThrow();

        CountDownLatch tenantALockAcquired =
                new CountDownLatch(1);

        CountDownLatch releaseTenantALock =
                new CountDownLatch(1);

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

        try {

            Future<?> tenantAFuture = executor.submit(() ->

                    transactions.executeWithoutResult(status -> {

                        scheduleLock.acquire(
                                fixture.tenantId()
                        );

                        tenantALockAcquired.countDown();

                        awaitLatch(
                                releaseTenantALock,
                                "Liberação do lock do tenant A"
                        );
                    })
            );

            awaitLatch(
                    tenantALockAcquired,
                    "Aquisição do lock do tenant A"
            );

            Future<ReschedulePublicBookingUseCase.Result>
                    tenantBFuture = executor.submit(() ->

                    reschedulePublicBooking.execute(
                            tenantB.slug(),
                            bookingB.bookingId(),
                            tokenB,
                            idempotencyKeyB,
                            tenantB.start(),
                            0L,
                            destinationB,
                            REASON
                    )
            );

            // Tenant B precisa concluir ANTES da liberação de A.

            var resultB = tenantBFuture.get(
                    15,
                    TimeUnit.SECONDS
            );

            assertThat(tenantAFuture.isDone())
                    .isFalse();

            assertThat(resultB.bookingId())
                    .isEqualTo(bookingB.bookingId());

            assertThat(resultB.start())
                    .isEqualTo(destinationB);

            assertThat(resultB.scheduleRevision())
                    .isEqualTo(1L);

            assertThat(resultB.replayed())
                    .isFalse();

            assertThat(resultB.status())
                    .isEqualTo(
                            tenantBBookingBefore.status()
                    );

            Booking tenantBBookingAfter =
                    bookings.findById(
                            tenantB.tenantId(),
                            bookingB.bookingId()
                    ).orElseThrow();

            assertThat(tenantBBookingAfter.start())
                    .isEqualTo(destinationB);

            assertThat(tenantBBookingAfter.scheduleRevision())
                    .isEqualTo(1L);

            assertThat(tenantBBookingAfter.status())
                    .isEqualTo(
                            tenantBBookingBefore.status()
                    );

            assertThat(tenantBBookingAfter.end())
                    .isEqualTo(
                            tenantBBookingBefore.end()
                                    .plus(2, ChronoUnit.HOURS)
                    );

            assertThat(tenantBBookingAfter.occupiedStart())
                    .isEqualTo(
                            tenantBBookingBefore.occupiedStart()
                                    .plus(2, ChronoUnit.HOURS)
                    );

            assertThat(tenantBBookingAfter.occupiedEnd())
                    .isEqualTo(
                            tenantBBookingBefore.occupiedEnd()
                                    .plus(2, ChronoUnit.HOURS)
                    );

            Long tenantBHistory = jdbc.queryForObject(
                    """
                            SELECT COUNT(*)
                              FROM appointment_reschedule_history
                             WHERE tenant_id = ?
                               AND appointment_id = ?
                            """,
                    Long.class,
                    tenantB.tenantId(),
                    bookingB.bookingId()
            );

            assertThat(tenantBHistory)
                    .isEqualTo(1L);

            Long tenantBIdempotency = jdbc.queryForObject(
                    """
                            SELECT COUNT(*)
                              FROM public_booking_reschedule_idempotency
                             WHERE tenant_id = ?
                               AND booking_id = ?
                               AND idempotency_key = ?
                            """,
                    Long.class,
                    tenantB.tenantId(),
                    bookingB.bookingId(),
                    idempotencyKeyB
            );

            assertThat(tenantBIdempotency)
                    .isEqualTo(1L);

            assertThat(bookingRow())
                    .isEqualTo(tenantABefore);

            assertThat(rescheduleHistoryCount())
                    .isEqualTo(tenantAHistoryBefore);

            assertThat(statusHistoryCount())
                    .isEqualTo(tenantAStatusHistoryBefore);

            assertThat(idempotencyCount())
                    .isEqualTo(tenantAIdempotencyBefore);

            assertThat(physicalOccupancyCount(originalStart))
                    .isEqualTo(1L);

            assertThat(physicalOccupancyCount(destination))
                    .isZero();

            releaseTenantALock.countDown();

            tenantAFuture.get(
                    30,
                    TimeUnit.SECONDS
            );

            assertThat(bookingRow())
                    .isEqualTo(tenantABefore);

        } finally {

            releaseTenantALock.countDown();

            executor.shutdownNow();

            assertThat(
                    executor.awaitTermination(
                            30,
                            TimeUnit.SECONDS
                    )
            ).isTrue();
        }
    }

    // =====================================================
    // OPERAÇÕES REAIS DE CATÁLOGO
    // =====================================================

    private void applyMutation(
            EligibilityMutation mutation
    ) {

        switch (mutation) {

            case SERVICE_DEACTIVATION -> catalog.changeStatus(
                    fixture.tenantId(),
                    fixture.serviceId(),
                    ServiceStatus.INACTIVE
            );

            case PROFESSIONAL_DEACTIVATION -> professionals.changeStatus(
                    fixture.tenantId(),
                    fixture.professionalId(),
                    ProfessionalStatus.INACTIVE
            );

            case ASSOCIATION_REMOVAL -> professionals.removeService(
                    fixture.tenantId(),
                    fixture.professionalId(),
                    fixture.serviceId()
            );
        }
    }

    private void assertMutationCommitted(
            EligibilityMutation mutation
    ) {

        switch (mutation) {

            case SERVICE_DEACTIVATION -> {

                assertThat(
                        catalog.getService(
                                fixture.tenantId(),
                                fixture.serviceId()
                        ).status()
                ).isEqualTo(ServiceStatus.INACTIVE);

                assertThat(
                        professionals.get(
                                fixture.tenantId(),
                                fixture.professionalId()
                        ).status()
                ).isEqualTo(ProfessionalStatus.ACTIVE);

                assertThat(associationExists())
                        .isTrue();
            }

            case PROFESSIONAL_DEACTIVATION -> {

                assertThat(
                        professionals.get(
                                fixture.tenantId(),
                                fixture.professionalId()
                        ).status()
                ).isEqualTo(ProfessionalStatus.INACTIVE);

                assertThat(
                        catalog.getService(
                                fixture.tenantId(),
                                fixture.serviceId()
                        ).status()
                ).isEqualTo(ServiceStatus.ACTIVE);

                assertThat(associationExists())
                        .isTrue();
            }

            case ASSOCIATION_REMOVAL -> {

                assertThat(associationExists())
                        .isFalse();

                assertThat(
                        catalog.getService(
                                fixture.tenantId(),
                                fixture.serviceId()
                        ).status()
                ).isEqualTo(ServiceStatus.ACTIVE);

                assertThat(
                        professionals.get(
                                fixture.tenantId(),
                                fixture.professionalId()
                        ).status()
                ).isEqualTo(ProfessionalStatus.ACTIVE);
            }
        }
    }

    // =====================================================
    // REAGENDAMENTO ADMINISTRATIVO REAL
    // =====================================================

    private Booking executeAdminReschedule() {

        return rescheduleBooking.execute(
                fixture.tenantId(),
                booking.bookingId(),
                destination,
                administrator,
                REASON
        );
    }

    private Booking persistedBooking() {

        return bookings.findById(
                fixture.tenantId(),
                booking.bookingId()
        ).orElseThrow();
    }

    private boolean isOperationallyEligible() {

        return bookings.isOperationallyEligible(
                fixture.tenantId(),
                fixture.professionalId(),
                fixture.serviceId()
        );
    }

    // =====================================================
    // ADMINISTRADOR DE TESTE
    // =====================================================

    private UUID createAdministrator() {

        UUID userId = UUID.randomUUID();

        jdbc.update(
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
                userId,
                userId + "@example.test",
                "test-only",
                "Administrador Concorrência"
        );

        jdbc.update(
                """
                        INSERT INTO tenant_memberships (
                            tenant_id,
                            user_id,
                            role,
                            status
                        )
                        VALUES (?, ?, 'TENANT_STAFF', 'ACTIVE')
                        """,
                fixture.tenantId(),
                userId
        );

        return userId;
    }

    // =====================================================
    // VERIFICAÇÕES DIRETAS NO POSTGRESQL
    // =====================================================

    private Map<String, Object> bookingRow() {

        return jdbc.queryForMap(
                """
                        SELECT *
                          FROM appointments
                         WHERE tenant_id = ?
                           AND id = ?
                        """,
                fixture.tenantId(),
                booking.bookingId()
        );
    }

    private Map<String, Object> immutableBookingSnapshot() {

        Map<String, Object> snapshot =
                new LinkedHashMap<>(bookingRow());

        snapshot.remove("start_at");
        snapshot.remove("end_at");
        snapshot.remove("occupied_start_at");
        snapshot.remove("occupied_end_at");
        snapshot.remove("updated_at");
        snapshot.remove("schedule_revision");

        return snapshot;
    }

    private boolean associationExists() {

        Boolean exists = jdbc.queryForObject(
                """
                        SELECT EXISTS (
                            SELECT 1
                              FROM professional_services
                             WHERE tenant_id = ?
                               AND professional_id = ?
                               AND service_id = ?
                        )
                        """,
                Boolean.class,
                fixture.tenantId(),
                fixture.professionalId(),
                fixture.serviceId()
        );

        return Boolean.TRUE.equals(exists);
    }

    private long rescheduleHistoryCount() {

        return jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                          FROM appointment_reschedule_history
                         WHERE tenant_id = ?
                           AND appointment_id = ?
                        """,
                Long.class,
                fixture.tenantId(),
                booking.bookingId()
        );
    }

    private long statusHistoryCount() {

        return jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                          FROM appointment_status_history
                         WHERE tenant_id = ?
                           AND appointment_id = ?
                        """,
                Long.class,
                fixture.tenantId(),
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
                fixture.tenantId(),
                booking.bookingId()
        );
    }

    private long physicalOccupancyCount(
            Instant intervalStart
    ) {

        return jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                          FROM appointments
                         WHERE tenant_id = ?
                           AND professional_id = ?
                           AND status IN (
                               'PENDING_CONFIRMATION',
                               'CONFIRMED',
                               'COMPLETED'
                           )
                           AND occupied_start_at < ?
                           AND occupied_end_at > ?
                        """,
                Long.class,
                fixture.tenantId(),
                fixture.professionalId(),
                java.sql.Timestamp.from(
                        intervalStart.plusSeconds(3600)
                ),
                java.sql.Timestamp.from(intervalStart)
        );
    }

    private String issueValidAccessToken() {

        return issueValidAccessToken(
                fixture,
                booking
        );
    }

    private String issueValidAccessToken(
            Fixture targetFixture,
            PublicBookingFixture targetBooking
    ) {

        String rawToken =
                accessTokenCrypto.generateToken();

        Instant now = Instant.now();

        transactions.executeWithoutResult(status ->
                accessTokens.save(
                        new PublicBookingAccessToken(
                                UUID.randomUUID(),
                                targetFixture.tenantId(),
                                targetBooking.bookingId(),
                                accessTokenCrypto.hashToken(rawToken),
                                now.minusSeconds(1),
                                now.plusSeconds(1800),
                                null
                        )
                )
        );

        return rawToken;
    }

    private ReschedulePublicBookingUseCase.Result executePublicReschedule(
            String token,
            UUID idempotencyKey
    ) {

        return reschedulePublicBooking.execute(
                fixture.slug(),
                booking.bookingId(),
                token,
                idempotencyKey,
                originalStart,
                0L,
                destination,
                REASON
        );
    }

    private Map<String, Object> idempotencyRow(
            UUID idempotencyKey
    ) {

        return jdbc.queryForMap(
                """
                        SELECT *
                          FROM public_booking_reschedule_idempotency
                         WHERE tenant_id = ?
                           AND booking_id = ?
                           AND idempotency_key = ?
                        """,
                fixture.tenantId(),
                booking.bookingId(),
                idempotencyKey
        );
    }

    private void awaitLatch(
            CountDownLatch latch,
            String description
    ) {

        try {

            if (!latch.await(30, TimeUnit.SECONDS)) {

                throw new AssertionError(
                        "Timeout aguardando: " + description
                );
            }

        } catch (InterruptedException exception) {

            Thread.currentThread().interrupt();

            throw new IllegalStateException(
                    "Execução interrompida: " + description,
                    exception
            );
        }
    }
}
