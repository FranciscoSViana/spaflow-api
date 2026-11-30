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
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class BookingExpirationBoundaryIntegrationTest extends PublicBookingIntegrationTestSupport {

    @Autowired
    private CreateBookingUseCase createBooking;

    @Autowired
    private RescheduleBookingUseCase rescheduleBooking;

    @Autowired
    private BookingRepositoryPort bookings;

    @MockitoSpyBean
    private BookingExpirationRepositoryPort expirationRepository;

    @AfterEach
    void resetExpirationSpy() {
        reset(expirationSpy());
    }

    @Test
    void shouldRecoverExpirationBoundaryDuringCreation()
            throws Exception {

        Fixture fixture = createFixture();

        UUID originalId = createPublicBooking(fixture)
                .bookingId();

        UUID customerId = createCustomer(fixture);

        AtomicBoolean injected = expireAfterCleanup(
                fixture,
                originalId
        );

        Booking replacement = book(
                fixture,
                customerId,
                fixture.start()
        );

        assertThat(injected).isTrue();

        assertThat(replacement.id())
                .isNotEqualTo(originalId);

        Booking persisted = reload(
                fixture,
                replacement.id()
        );

        assertThat(persisted.start())
                .isEqualTo(fixture.start());

        assertThat(persisted.status())
                .isEqualTo(BookingStatus.PENDING_CONFIRMATION);

        assertThat(persisted.customerId())
                .isEqualTo(customerId);

        assertThat(persisted.professionalId())
                .isEqualTo(fixture.professionalId());

        assertExpiredExactlyOnce(
                fixture,
                originalId
        );

        assertThat(countBookings(fixture))
                .isEqualTo(2L);

        verify(expirationSpy(), times(2))
                .findDueOverlappingForUpdate(
                        eq(fixture.tenantId()),
                        eq(fixture.professionalId()),
                        eq(replacement.occupiedStart()),
                        eq(replacement.occupiedEnd())
                );
    }

    @Test
    void shouldRecoverExpirationBoundaryDuringReschedule()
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

        UUID actor = UUID.randomUUID();

        AtomicBoolean injected = expireAfterCleanup(
                fixture,
                destinationId
        );

        Booking moved = rescheduleBooking.execute(
                fixture.tenantId(),
                source.id(),
                fixture.start(),
                actor,
                "Reagendamento na fronteira de expiração"
        );

        assertThat(injected).isTrue();

        assertThat(moved.id())
                .isEqualTo(source.id());

        Booking persisted = reload(
                fixture,
                source.id()
        );

        assertThat(persisted.start())
                .isEqualTo(fixture.start());

        assertThat(persisted.scheduleRevision())
                .isEqualTo(
                        original.scheduleRevision() + 1
                );

        assertThat(persisted.status())
                .isEqualTo(original.status());

        assertThat(persisted.expiresAt())
                .isEqualTo(original.expiresAt());

        assertThat(persisted.customerId())
                .isEqualTo(original.customerId());

        assertThat(persisted.professionalId())
                .isEqualTo(original.professionalId());

        assertThat(persisted.serviceId())
                .isEqualTo(original.serviceId());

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

        assertThat(persisted.createdAt())
                .isEqualTo(original.createdAt());

        assertThat(countReschedules(
                fixture,
                source.id()
        )).isEqualTo(1L);

        assertExpiredExactlyOnce(
                fixture,
                destinationId
        );

        assertThat(countBookings(fixture))
                .isEqualTo(2L);

        verify(expirationSpy(), times(2))
                .findDueOverlappingForUpdate(
                        eq(fixture.tenantId()),
                        eq(fixture.professionalId()),
                        eq(persisted.occupiedStart()),
                        eq(persisted.occupiedEnd())
                );
    }

    private AtomicBoolean expireAfterCleanup(
            Fixture fixture,
            UUID bookingId
    ) {

        BookingExpirationRepositoryPort spy = expirationSpy();

        /*
         * Desconsiderar as invocações realizadas durante
         * a preparação dos dados do teste.
         *
         * A partir deste ponto, contabilizar somente
         * as invocações da operação efetivamente testada.
         */
        clearInvocations(spy);

        AtomicBoolean injected = new AtomicBoolean();

        doAnswer(invocation -> {

            @SuppressWarnings("unchecked")
            List<ExpiredBookingCandidate> candidates =
                    (List<ExpiredBookingCandidate>)
                            invocation.callRealMethod();

            if (injected.compareAndSet(false, true)) {

                assertThat(candidates).isEmpty();

                TransactionTemplate independent =
                        new TransactionTemplate(
                                transactionManager
                        );

                independent.setPropagationBehavior(
                        TransactionDefinition.PROPAGATION_REQUIRES_NEW
                );

                independent.setTimeout(10);

                independent.executeWithoutResult(status -> {

                    jdbc.execute(
                            "SET LOCAL lock_timeout = '5s'"
                    );

                    int updated = jdbc.update("""
                                    UPDATE appointments
                                       SET expires_at =
                                           clock_timestamp() - INTERVAL '1 second'
                                     WHERE tenant_id = ?
                                       AND id = ?
                                       AND status = 'PENDING_CONFIRMATION'
                                       AND expires_at > clock_timestamp()
                                    """,
                            fixture.tenantId(),
                            bookingId
                    );

                    assertThat(updated).isEqualTo(1);
                });
            }

            return candidates;

        }).when(spy)
                .findDueOverlappingForUpdate(
                        eq(fixture.tenantId()),
                        eq(fixture.professionalId()),
                        any(Instant.class),
                        any(Instant.class)
                );

        return injected;
    }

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

    private Booking reload(
            Fixture fixture,
            UUID id
    ) {

        return bookings.findById(
                fixture.tenantId(),
                id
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
                "Teste de fronteira de expiração",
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

        assertThat(jdbc.update("""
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
                "Cliente Fronteira",
                phone
        )).isEqualTo(1);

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
            UUID id
    ) {

        return jdbc.queryForObject("""
                        SELECT COUNT(*)
                          FROM appointment_status_history
                         WHERE tenant_id = ?
                           AND appointment_id = ?
                           AND previous_status = 'PENDING_CONFIRMATION'
                           AND new_status = 'EXPIRED'
                        """,
                Long.class,
                fixture.tenantId(),
                id
        );
    }

    private long countReschedules(
            Fixture fixture,
            UUID id
    ) {

        return jdbc.queryForObject("""
                        SELECT COUNT(*)
                          FROM appointment_reschedule_history
                         WHERE tenant_id = ?
                           AND appointment_id = ?
                        """,
                Long.class,
                fixture.tenantId(),
                id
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
}
