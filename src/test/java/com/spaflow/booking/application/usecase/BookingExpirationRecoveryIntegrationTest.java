package com.spaflow.booking.application.usecase;

import com.spaflow.booking.application.port.out.BookingExpirationRepositoryPort;
import com.spaflow.booking.application.port.out.BookingRepositoryPort;
import com.spaflow.booking.application.port.out.ExpiredBookingCandidate;
import com.spaflow.booking.domain.model.Booking;
import com.spaflow.booking.domain.model.BookingStatus;
import com.spaflow.booking.support.PublicBookingIntegrationTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.AopTestUtils;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class BookingExpirationRecoveryIntegrationTest extends PublicBookingIntegrationTestSupport {

    @Autowired
    private CreateBookingUseCase createBooking;

    @Autowired
    private RescheduleBookingUseCase rescheduleBooking;

    @Autowired
    private ExpirePendingBookingsUseCase expirePendingBookings;

    @Autowired
    private BookingRepositoryPort bookings;

    @MockitoSpyBean
    private BookingExpirationRepositoryPort expirationRepository;

    @AfterEach
    void resetExpirationSpy() {

        reset(expirationSpy());
    }

    // =========================================================
    // 1. RECUPERAÇÃO CONCORRENTE DURANTE A CRIAÇÃO
    // =========================================================

    @Test
    void shouldRecoverCreationWhenSchedulerExpiresBooking()
            throws Exception {

        Fixture fixture = createFixture();

        UUID originalId = createPublicBooking(fixture)
                .bookingId();

        UUID customerId = createCustomer(fixture);

        AtomicInteger cleanupCalls = installExpirationBoundary(
                fixture,
                originalId,
                true
        );

        Booking replacement = book(
                fixture,
                customerId,
                fixture.start()
        );

        assertThat(cleanupCalls.get())
                .isEqualTo(2);

        assertThat(replacement.id())
                .isNotEqualTo(originalId);

        Booking persisted = reload(
                fixture,
                replacement.id()
        );

        assertThat(persisted.status())
                .isEqualTo(
                        BookingStatus.PENDING_CONFIRMATION
                );

        assertThat(persisted.start())
                .isEqualTo(fixture.start());

        assertThat(persisted.customerId())
                .isEqualTo(customerId);

        assertThat(persisted.professionalId())
                .isEqualTo(fixture.professionalId());

        assertThat(persisted.serviceId())
                .isEqualTo(fixture.serviceId());

        assertExpiredExactlyOnce(
                fixture,
                originalId
        );

        assertThat(countBookings(fixture))
                .isEqualTo(2L);

        assertThat(countCreationHistory(
                fixture,
                replacement.id()
        )).isEqualTo(1L);

        assertNoPhysicalOverlaps(fixture);
    }

    // =========================================================
    // 2. RECUPERAÇÃO CONCORRENTE DURANTE O REAGENDAMENTO
    // =========================================================

    @Test
    void shouldRecoverRescheduleWhenSchedulerExpiresBooking()
            throws Exception {

        Fixture fixture = createFixture();

        UUID destinationId = createPublicBooking(fixture)
                .bookingId();

        Booking source = book(
                fixture,
                createCustomer(fixture),
                fixture.start().minusSeconds(7200)
        );

        Booking original = reload(
                fixture,
                source.id()
        );

        AtomicInteger cleanupCalls = installExpirationBoundary(
                fixture,
                destinationId,
                true
        );

        Booking moved = rescheduleBooking.execute(
                fixture.tenantId(),
                source.id(),
                fixture.start(),
                UUID.randomUUID(),
                "Recuperação após expiração pelo scheduler"
        );

        assertThat(cleanupCalls.get())
                .isEqualTo(2);

        assertThat(moved.id())
                .isEqualTo(source.id());

        Booking persisted = reload(
                fixture,
                source.id()
        );

        assertRescheduledBooking(
                original,
                persisted,
                fixture.start()
        );

        assertExpiredExactlyOnce(
                fixture,
                destinationId
        );

        assertThat(countReschedules(
                fixture,
                source.id()
        )).isEqualTo(1L);

        assertThat(countBookings(fixture))
                .isEqualTo(2L);

        assertNoPhysicalOverlaps(fixture);
    }

    // =========================================================
    // 3. ROLLBACK DA CRIAÇÃO APÓS RECUPERAÇÃO
    // =========================================================

    @Test
    void shouldRollbackCreationAndExpirationAfterRecovery()
            throws Exception {

        Fixture fixture = createFixture();

        UUID originalId = createPublicBooking(fixture)
                .bookingId();

        UUID customerId = createCustomer(fixture);

        AtomicInteger cleanupCalls = installExpirationBoundary(
                fixture,
                originalId,
                false
        );

        TransactionTemplate transaction =
                new TransactionTemplate(
                        transactionManager
                );

        transaction.setTimeout(30);

        UUID[] replacementId = new UUID[1];

        assertThatThrownBy(() ->
                transaction.executeWithoutResult(status -> {

                    Booking replacement = book(
                            fixture,
                            customerId,
                            fixture.start()
                    );

                    replacementId[0] = replacement.id();

                    assertThat(cleanupCalls.get())
                            .isEqualTo(2);

                    assertExpiredExactlyOnce(
                            fixture,
                            originalId
                    );

                    assertThat(countBookings(fixture))
                            .isEqualTo(2L);

                    assertThat(countCreationHistory(
                            fixture,
                            replacement.id()
                    )).isEqualTo(1L);

                    assertNoPhysicalOverlaps(fixture);

                    /*
                     * Simular uma falha posterior à
                     * persistência e ao registro dos
                     * históricos.
                     */
                    throw new ForcedRollbackException();
                })
        ).isExactlyInstanceOf(
                ForcedRollbackException.class
        );

        assertThat(replacementId[0])
                .isNotNull();

        Booking original = reload(
                fixture,
                originalId
        );

        assertThat(original.status())
                .isEqualTo(
                        BookingStatus.PENDING_CONFIRMATION
                );

        assertThat(countExpirationHistory(
                fixture,
                originalId
        )).isZero();

        assertThat(bookings.findById(
                fixture.tenantId(),
                replacementId[0]
        )).isEmpty();

        assertThat(countCreationHistory(
                fixture,
                replacementId[0]
        )).isZero();

        assertThat(countBookings(fixture))
                .isEqualTo(1L);

        assertDeadlineIsDue(
                fixture,
                originalId
        );

        assertNoPhysicalOverlaps(fixture);
    }

    // =========================================================
    // 4. ROLLBACK DO REAGENDAMENTO APÓS RECUPERAÇÃO
    // =========================================================

    @Test
    void shouldRollbackRescheduleAndExpirationAfterRecovery()
            throws Exception {

        Fixture fixture = createFixture();

        UUID destinationId = createPublicBooking(fixture)
                .bookingId();

        Booking source = book(
                fixture,
                createCustomer(fixture),
                fixture.start().minusSeconds(7200)
        );

        Booking original = reload(
                fixture,
                source.id()
        );

        AtomicInteger cleanupCalls = installExpirationBoundary(
                fixture,
                destinationId,
                false
        );

        TransactionTemplate transaction =
                new TransactionTemplate(
                        transactionManager
                );

        transaction.setTimeout(30);

        assertThatThrownBy(() ->
                transaction.executeWithoutResult(status -> {

                    Booking moved = rescheduleBooking.execute(
                            fixture.tenantId(),
                            source.id(),
                            fixture.start(),
                            UUID.randomUUID(),
                            "Reagendamento com rollback forçado"
                    );

                    assertThat(moved.id())
                            .isEqualTo(source.id());

                    assertThat(cleanupCalls.get())
                            .isEqualTo(2);

                    Booking persisted = reload(
                            fixture,
                            source.id()
                    );

                    assertRescheduledBooking(
                            original,
                            persisted,
                            fixture.start()
                    );

                    assertExpiredExactlyOnce(
                            fixture,
                            destinationId
                    );

                    assertThat(countReschedules(
                            fixture,
                            source.id()
                    )).isEqualTo(1L);

                    assertNoPhysicalOverlaps(fixture);

                    throw new ForcedRollbackException();
                })
        ).isExactlyInstanceOf(
                ForcedRollbackException.class
        );

        Booking restored = reload(
                fixture,
                source.id()
        );

        /*
         * Comparar integralmente o agendamento,
         * incluindo revisão, snapshots e timestamps.
         */
        assertThat(restored)
                .isEqualTo(original);

        Booking destination = reload(
                fixture,
                destinationId
        );

        assertThat(destination.status())
                .isEqualTo(
                        BookingStatus.PENDING_CONFIRMATION
                );

        assertThat(countExpirationHistory(
                fixture,
                destinationId
        )).isZero();

        assertThat(countReschedules(
                fixture,
                source.id()
        )).isZero();

        assertThat(countBookings(fixture))
                .isEqualTo(2L);

        assertDeadlineIsDue(
                fixture,
                destinationId
        );

        assertNoPhysicalOverlaps(fixture);
    }

    // =========================================================
    // SUPORTE À FRONTEIRA DE EXPIRAÇÃO
    // =========================================================

    private AtomicInteger installExpirationBoundary(
            Fixture fixture,
            UUID bookingId,
            boolean schedulerRecovery
    ) {

        BookingExpirationRepositoryPort spy =
                expirationSpy();

        clearInvocations(spy);

        AtomicInteger cleanupCalls =
                new AtomicInteger();

        doAnswer(invocation -> {

            int currentCall =
                    cleanupCalls.incrementAndGet();

            /*
             * Na segunda expiração direcionada,
             * executar o mesmo caso de uso utilizado
             * pelo scheduler numa transação
             * independente.
             *
             * A consulta física anterior já identificou
             * o intervalo como ocupado.
             */
            if (currentCall == 2 && schedulerRecovery) {

                executeSchedulerIndependently(
                        fixture,
                        bookingId
                );
            }

            @SuppressWarnings("unchecked")
            List<ExpiredBookingCandidate> candidates =
                    (List<ExpiredBookingCandidate>)
                            invocation.callRealMethod();

            /*
             * A primeira consulta não encontra
             * reservas vencidas.
             *
             * Imediatamente após essa consulta,
             * provocar o vencimento em outra
             * transação.
             */
            if (currentCall == 1) {

                assertThat(candidates)
                        .isEmpty();

                expireDeadlineIndependently(
                        fixture,
                        bookingId
                );
            }

            if (currentCall == 2) {

                if (schedulerRecovery) {

                    /*
                     * O scheduler já liberou o intervalo.
                     * A expiração direcionada não deve
                     * encontrar candidatos.
                     */
                    assertThat(candidates)
                            .isEmpty();

                } else {

                    /*
                     * A própria operação deverá
                     * recuperar o intervalo.
                     */
                    assertThat(candidates)
                            .anySatisfy(candidate -> {

                                assertThat(
                                        candidate.tenantId()
                                ).isEqualTo(
                                        fixture.tenantId()
                                );

                                assertThat(
                                        candidate.bookingId()
                                ).isEqualTo(bookingId);
                            });
                }
            }

            return candidates;

        }).when(spy)
                .findDueOverlappingForUpdate(
                        eq(fixture.tenantId()),
                        eq(fixture.professionalId()),
                        any(Instant.class),
                        any(Instant.class)
                );

        return cleanupCalls;
    }

    private void expireDeadlineIndependently(
            Fixture fixture,
            UUID bookingId
    ) {

        TransactionTemplate independent =
                independentTransaction();

        independent.executeWithoutResult(status -> {

            jdbc.execute(
                    "SET LOCAL lock_timeout = '5s'"
            );

            int updated = jdbc.update("""
                            UPDATE appointments
                               SET expires_at =
                                   clock_timestamp()
                                   - INTERVAL '1 second'
                             WHERE tenant_id = ?
                               AND id = ?
                               AND status = 'PENDING_CONFIRMATION'
                               AND expires_at > clock_timestamp()
                            """,
                    fixture.tenantId(),
                    bookingId
            );

            assertThat(updated)
                    .isEqualTo(1);
        });
    }

    private void executeSchedulerIndependently(
            Fixture fixture,
            UUID bookingId
    ) {

        TransactionTemplate independent =
                independentTransaction();

        independent.executeWithoutResult(status -> {

            jdbc.execute(
                    "SET LOCAL lock_timeout = '5s'"
            );

            jdbc.execute(
                    "SET LOCAL statement_timeout = '10s'"
            );

            Booking pending = reload(
                    fixture,
                    bookingId
            );

            assertThat(pending.status())
                    .isEqualTo(
                            BookingStatus.PENDING_CONFIRMATION
                    );

            int expired =
                    expirePendingBookings.execute(500);

            assertThat(expired)
                    .isGreaterThanOrEqualTo(1);

            assertExpiredExactlyOnce(
                    fixture,
                    bookingId
            );
        });

        /*
         * Neste ponto, a transação independente
         * já foi efetivamente confirmada.
         */
    }

    private TransactionTemplate independentTransaction() {

        TransactionTemplate transaction =
                new TransactionTemplate(
                        transactionManager
                );

        transaction.setPropagationBehavior(
                TransactionDefinition.PROPAGATION_REQUIRES_NEW
        );

        transaction.setTimeout(15);

        return transaction;
    }

    // =========================================================
    // ASSERTIONS
    // =========================================================

    private void assertExpiredExactlyOnce(
            Fixture fixture,
            UUID bookingId
    ) {

        Booking expired = reload(
                fixture,
                bookingId
        );

        assertThat(expired.status())
                .isEqualTo(BookingStatus.EXPIRED);

        assertThat(countExpirationHistory(
                fixture,
                bookingId
        )).isEqualTo(1L);
    }

    private void assertDeadlineIsDue(
            Fixture fixture,
            UUID bookingId
    ) {

        Boolean due = jdbc.queryForObject("""
                        SELECT expires_at <= clock_timestamp()
                          FROM appointments
                         WHERE tenant_id = ?
                           AND id = ?
                        """,
                Boolean.class,
                fixture.tenantId(),
                bookingId
        );

        assertThat(due)
                .isTrue();
    }

    private void assertRescheduledBooking(
            Booking original,
            Booking persisted,
            Instant requestedStart
    ) {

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

        assertThat(persisted.start())
                .isEqualTo(requestedStart);

        Instant expectedEnd = requestedStart.plusSeconds(
                original.durationMinutesSnapshot() * 60L
        );

        Instant expectedOccupiedStart =
                requestedStart.minusSeconds(
                        original.bufferBeforeMinutesSnapshot()
                                * 60L
                );

        Instant expectedOccupiedEnd =
                expectedEnd.plusSeconds(
                        original.bufferAfterMinutesSnapshot()
                                * 60L
                );

        assertThat(persisted.end())
                .isEqualTo(expectedEnd);

        assertThat(persisted.occupiedStart())
                .isEqualTo(expectedOccupiedStart);

        assertThat(persisted.occupiedEnd())
                .isEqualTo(expectedOccupiedEnd);

        assertThat(persisted.status())
                .isEqualTo(original.status());

        assertThat(persisted.expiresAt())
                .isEqualTo(original.expiresAt());

        assertThat(persisted.serviceNameSnapshot())
                .isEqualTo(original.serviceNameSnapshot());

        assertThat(persisted.durationMinutesSnapshot())
                .isEqualTo(
                        original.durationMinutesSnapshot()
                );

        assertThat(persisted.bufferBeforeMinutesSnapshot())
                .isEqualTo(
                        original.bufferBeforeMinutesSnapshot()
                );

        assertThat(persisted.bufferAfterMinutesSnapshot())
                .isEqualTo(
                        original.bufferAfterMinutesSnapshot()
                );

        assertThat(persisted.priceSnapshot())
                .isEqualByComparingTo(
                        original.priceSnapshot()
                );

        assertThat(persisted.customerMessage())
                .isEqualTo(original.customerMessage());

        assertThat(persisted.createdAt())
                .isEqualTo(original.createdAt());

        assertThat(persisted.updatedAt())
                .isAfterOrEqualTo(original.updatedAt());

        assertThat(persisted.scheduleRevision())
                .isEqualTo(
                        original.scheduleRevision() + 1
                );
    }

    private void assertNoPhysicalOverlaps(
            Fixture fixture
    ) {

        Long overlaps = jdbc.queryForObject("""
                        SELECT COUNT(*)
                          FROM appointments first_booking
                          JOIN appointments second_booking
                            ON first_booking.tenant_id =
                               second_booking.tenant_id
                           AND first_booking.professional_id =
                               second_booking.professional_id
                           AND first_booking.id < second_booking.id
                           AND first_booking.occupied_start_at <
                               second_booking.occupied_end_at
                           AND first_booking.occupied_end_at >
                               second_booking.occupied_start_at
                         WHERE first_booking.tenant_id = ?
                           AND first_booking.status IN (
                               'PENDING_CONFIRMATION',
                               'CONFIRMED',
                               'COMPLETED'
                           )
                           AND second_booking.status IN (
                               'PENDING_CONFIRMATION',
                               'CONFIRMED',
                               'COMPLETED'
                           )
                        """,
                Long.class,
                fixture.tenantId()
        );

        assertThat(overlaps)
                .isZero();
    }

    // =========================================================
    // PERSISTÊNCIA E PREPARAÇÃO DOS DADOS
    // =========================================================

    private Booking reload(
            Fixture fixture,
            UUID bookingId
    ) {

        return bookings.findById(
                fixture.tenantId(),
                bookingId
        ).orElseThrow();
    }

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
                "Teste de recuperação de expiração",
                null
        );
    }

    private UUID createCustomer(Fixture fixture) {

        UUID id = UUID.randomUUID();

        String phone = "119" + String.format(
                "%08d",
                Math.floorMod(
                        id.hashCode(),
                        100_000_000
                )
        );

        int inserted = jdbc.update("""
                        INSERT INTO customers (
                            id,
                            tenant_id,
                            full_name,
                            phone
                        )
                        VALUES (?, ?, ?, ?)
                        """,
                id,
                fixture.tenantId(),
                "Cliente Recuperação Expiração",
                phone
        );

        assertThat(inserted)
                .isEqualTo(1);

        return id;
    }

    private long countBookings(Fixture fixture) {

        return jdbc.queryForObject("""
                        SELECT COUNT(*)
                          FROM appointments
                         WHERE tenant_id = ?
                        """,
                Long.class,
                fixture.tenantId()
        );
    }

    private long countExpirationHistory(
            Fixture fixture,
            UUID bookingId
    ) {

        return jdbc.queryForObject("""
                        SELECT COUNT(*)
                          FROM appointment_status_history
                         WHERE tenant_id = ?
                           AND appointment_id = ?
                           AND previous_status =
                               'PENDING_CONFIRMATION'
                           AND new_status = 'EXPIRED'
                        """,
                Long.class,
                fixture.tenantId(),
                bookingId
        );
    }

    private long countCreationHistory(
            Fixture fixture,
            UUID bookingId
    ) {

        return jdbc.queryForObject("""
                        SELECT COUNT(*)
                          FROM appointment_status_history
                         WHERE tenant_id = ?
                           AND appointment_id = ?
                           AND previous_status IS NULL
                           AND new_status =
                               'PENDING_CONFIRMATION'
                        """,
                Long.class,
                fixture.tenantId(),
                bookingId
        );
    }

    private long countReschedules(
            Fixture fixture,
            UUID bookingId
    ) {

        return jdbc.queryForObject("""
                        SELECT COUNT(*)
                          FROM appointment_reschedule_history
                         WHERE tenant_id = ?
                           AND appointment_id = ?
                        """,
                Long.class,
                fixture.tenantId(),
                bookingId
        );
    }

    private BookingExpirationRepositoryPort expirationSpy() {

        BookingExpirationRepositoryPort target =
                AopTestUtils.getUltimateTargetObject(
                        expirationRepository
                );

        assertThat(mockingDetails(target).isSpy())
                .isTrue();

        return target;
    }

    private static final class ForcedRollbackException
            extends RuntimeException {

        private ForcedRollbackException() {

            super("Rollback transacional forçado pelo teste.");
        }
    }
}
