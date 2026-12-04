
package com.spaflow.availability.application.usecase;

import com.spaflow.availability.application.port.out.BookingOccupancyPort;
import com.spaflow.booking.application.usecase.CancelBookingUseCase;
import com.spaflow.booking.application.usecase.ConfirmBookingUseCase;
import com.spaflow.booking.application.usecase.RescheduleBookingUseCase;
import com.spaflow.booking.support.PublicBookingIntegrationTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

class BookingAvailabilityConcurrencyIntegrationTest extends PublicBookingIntegrationTestSupport {

    @Autowired
    private FindAvailableSlotsUseCase findAvailableSlots;

    @Autowired
    private AvailabilityApplicationService availability;

    @Autowired
    private BookingOccupancyPort occupancy;

    @Autowired
    private ConfirmBookingUseCase confirmBooking;

    @Autowired
    private CancelBookingUseCase cancelBooking;

    @Autowired
    private RescheduleBookingUseCase rescheduleBooking;

    // =====================================================
    // MP-01: PROFISSIONAIS DIFERENTES
    // =====================================================

    @Test
    void concurrentBookingsForDifferentProfessionalsMustAllowBoth()
            throws Exception {

        Fixture first = createFixture();
        Fixture second = createSecondProfessional(first);

        assertThat(isAvailable(first)).isTrue();
        assertThat(isAvailable(second)).isTrue();

        List<Integer> statuses = createConcurrently(
                first,
                second
        );

        assertThat(statuses)
                .containsExactlyInAnyOrder(201, 201);

        assertThat(countBookings(first)).isEqualTo(1L);
        assertThat(countBookings(second)).isEqualTo(1L);

        assertThat(countTenantBookings(first.tenantId()))
                .isEqualTo(2L);

        assertThat(countOccupancy(first)).isEqualTo(1);
        assertThat(countOccupancy(second)).isEqualTo(1);

        assertThat(isAvailable(first)).isFalse();
        assertThat(isAvailable(second)).isFalse();
    }

    // =====================================================
    // MP-02: MESMA PROFISSIONAL
    // =====================================================

    @Test
    void concurrentBookingsForSameProfessionalMustAllowOnlyOne()
            throws Exception {

        Fixture fixture = createFixture();

        assertThat(isAvailable(fixture)).isTrue();

        List<Integer> statuses = createConcurrently(
                fixture,
                fixture
        );

        assertThat(statuses)
                .containsExactlyInAnyOrder(201, 409);

        assertThat(countBookings(fixture)).isEqualTo(1L);
        assertThat(countOccupancy(fixture)).isEqualTo(1);
        assertThat(isAvailable(fixture)).isFalse();
    }

    // =====================================================
    // MP-03: SOBREPOSIÇÃO PARCIAL
    // =====================================================

    @Test
    void concurrentPartiallyOverlappingBookingsMustAllowOnlyOne()
            throws Exception {

        Fixture first = createFixture();

        Fixture second = at(
                first,
                first.start().plusSeconds(1800)
        );

        assertThat(isAvailable(first)).isTrue();
        assertThat(isAvailable(second)).isTrue();

        List<Integer> statuses = createConcurrently(
                first,
                second
        );

        assertThat(statuses)
                .containsExactlyInAnyOrder(201, 409);

        assertThat(countBookings(first)).isEqualTo(1L);

        assertThat(isAvailable(first)).isFalse();
        assertThat(isAvailable(second)).isFalse();
    }

    // =====================================================
    // MP-04: INTERVALOS CONSECUTIVOS
    // =====================================================

    @Test
    void concurrentAdjacentBookingsWithoutBuffersMustAllowBoth()
            throws Exception {

        Fixture first = createFixture();

        Fixture second = at(
                first,
                first.start().plusSeconds(3600)
        );

        assertThat(isAvailable(first)).isTrue();
        assertThat(isAvailable(second)).isTrue();

        List<Integer> statuses = createConcurrently(
                first,
                second
        );

        assertThat(statuses)
                .containsExactlyInAnyOrder(201, 201);

        assertThat(countBookings(first)).isEqualTo(2L);
        assertThat(countOccupancy(first)).isEqualTo(2);

        assertThat(isAvailable(first)).isFalse();
        assertThat(isAvailable(second)).isFalse();
    }

    // =====================================================
    // MP-05: BLOQUEIO INDIVIDUAL
    // =====================================================

    @Test
    void individualBlockMustNotPreventBookingForAnotherProfessional()
            throws Exception {

        Fixture first = createFixture();
        Fixture second = createSecondProfessional(first);

        availability.addBlock(
                first.tenantId(),
                first.professionalId(),
                first.start(),
                first.start().plusSeconds(3600),
                "Bloqueio individual"
        );

        assertThat(isAvailable(first)).isFalse();
        assertThat(isAvailable(second)).isTrue();

        assertThat(createStatus(first)).isEqualTo(409);
        assertThat(createStatus(second)).isEqualTo(201);

        assertThat(countBookings(first)).isZero();
        assertThat(countBookings(second)).isEqualTo(1L);
    }

    // =====================================================
    // MP-06: BLOQUEIO GERAL
    // =====================================================

    @Test
    void generalBlockMustPreventBookingsForBothProfessionals()
            throws Exception {

        Fixture first = createFixture();
        Fixture second = createSecondProfessional(first);

        availability.addBlock(
                first.tenantId(),
                null,
                first.start(),
                first.start().plusSeconds(3600),
                "Bloqueio geral do estabelecimento"
        );

        assertThat(isAvailable(first)).isFalse();
        assertThat(isAvailable(second)).isFalse();

        List<Integer> statuses = createConcurrently(
                first,
                second
        );

        assertThat(statuses)
                .containsExactlyInAnyOrder(409, 409);

        assertThat(countTenantBookings(first.tenantId()))
                .isZero();
    }

    // =====================================================
    // MP-07: REAGENDAMENTO INDEPENDENTE
    // =====================================================

    @Test
    void rescheduleMustIgnoreOccupancyOfAnotherProfessional()
            throws Exception {

        Fixture first = createFixture();
        Fixture second = createSecondProfessional(first);

        Fixture destination = at(
                first,
                first.start().plusSeconds(7200)
        );

        Fixture secondAtDestination = at(
                second,
                destination.start()
        );

        var original = createPublicBooking(first);

        var other = createPublicBooking(
                secondAtDestination
        );

        UUID actorId = UUID.randomUUID();

        confirmBooking.execute(
                first.tenantId(),
                original.bookingId(),
                actorId
        );

        confirmBooking.execute(
                second.tenantId(),
                other.bookingId(),
                actorId
        );

        assertThat(isAvailable(destination)).isTrue();
        assertThat(isAvailable(secondAtDestination)).isFalse();

        var updated = rescheduleBooking.execute(
                first.tenantId(),
                original.bookingId(),
                destination.start(),
                actorId,
                "Reagendamento independente"
        );

        assertThat(updated.id())
                .isEqualTo(original.bookingId());

        assertThat(updated.start())
                .isEqualTo(destination.start());

        assertThat(updated.scheduleRevision())
                .isEqualTo(1);

        assertThat(isAvailable(first)).isTrue();
        assertThat(isAvailable(destination)).isFalse();
        assertThat(isAvailable(secondAtDestination)).isFalse();

        assertThat(countBookings(first)).isEqualTo(1L);
        assertThat(countBookings(second)).isEqualTo(1L);

        assertThat(bookingStatus(
                second.tenantId(),
                other.bookingId()
        )).isEqualTo("CONFIRMED");

        assertThat(bookingStart(
                second.tenantId(),
                other.bookingId()
        )).isEqualTo(secondAtDestination.start());
    }

    // =====================================================
    // MP-08: CANCELAMENTO INDEPENDENTE
    // =====================================================

    @Test
    void cancellationMustReleaseOnlyAffectedProfessionalAvailability()
            throws Exception {

        Fixture first = createFixture();
        Fixture second = createSecondProfessional(first);

        var firstBooking = createPublicBooking(first);
        var secondBooking = createPublicBooking(second);

        UUID actorId = UUID.randomUUID();

        confirmBooking.execute(
                first.tenantId(),
                firstBooking.bookingId(),
                actorId
        );

        confirmBooking.execute(
                second.tenantId(),
                secondBooking.bookingId(),
                actorId
        );

        assertThat(isAvailable(first)).isFalse();
        assertThat(isAvailable(second)).isFalse();

        cancelBooking.execute(
                first.tenantId(),
                firstBooking.bookingId(),
                actorId
        );

        assertThat(bookingStatus(
                first.tenantId(),
                firstBooking.bookingId()
        )).isEqualTo("CANCELLED");

        assertThat(bookingStatus(
                second.tenantId(),
                secondBooking.bookingId()
        )).isEqualTo("CONFIRMED");

        assertThat(isAvailable(first)).isTrue();
        assertThat(isAvailable(second)).isFalse();

        assertThat(countOccupancy(first)).isZero();
        assertThat(countOccupancy(second)).isEqualTo(1);

        assertThat(countTenantBookings(first.tenantId()))
                .isEqualTo(2L);
    }

    // =====================================================
    // MP-09: CONFIRMAÇÃO E DISPONIBILIDADE
    // =====================================================

    @Test
    void confirmedBookingsMustBeReflectedInIndependentAvailability()
            throws Exception {

        Fixture first = createFixture();
        Fixture second = createSecondProfessional(first);

        var firstBooking = createPublicBooking(first);

        confirmBooking.execute(
                first.tenantId(),
                firstBooking.bookingId(),
                UUID.randomUUID()
        );

        assertThat(isAvailable(first)).isFalse();
        assertThat(isAvailable(second)).isTrue();

        var secondBooking = createPublicBooking(second);

        confirmBooking.execute(
                second.tenantId(),
                secondBooking.bookingId(),
                UUID.randomUUID()
        );

        assertThat(bookingStatus(
                first.tenantId(),
                firstBooking.bookingId()
        )).isEqualTo("CONFIRMED");

        assertThat(bookingStatus(
                second.tenantId(),
                secondBooking.bookingId()
        )).isEqualTo("CONFIRMED");

        assertThat(isAvailable(first)).isFalse();
        assertThat(isAvailable(second)).isFalse();

        assertThat(countOccupancy(first)).isEqualTo(1);
        assertThat(countOccupancy(second)).isEqualTo(1);

        assertThat(countTenantBookings(first.tenantId()))
                .isEqualTo(2L);
    }

    // =====================================================
    // FIXTURE: SEGUNDA PROFISSIONAL
    // =====================================================

    private Fixture createSecondProfessional(Fixture first) {

        UUID professionalId = UUID.randomUUID();

        Timestamp now = Timestamp.from(Instant.now());

        jdbc.update("""
                        INSERT INTO professionals (
                            id,
                            tenant_id,
                            full_name,
                            status,
                            public_visible,
                            created_at,
                            updated_at
                        )
                        VALUES (?, ?, ?, 'ACTIVE', TRUE, ?, ?)
                        """,
                professionalId,
                first.tenantId(),
                "Segunda Profissional Teste",
                now,
                now
        );

        jdbc.update("""
                        INSERT INTO professional_services (
                            tenant_id,
                            professional_id,
                            service_id,
                            created_at
                        )
                        VALUES (?, ?, ?, ?)
                        """,
                first.tenantId(),
                professionalId,
                first.serviceId(),
                now
        );

        availability.addHours(
                first.tenantId(),
                professionalId,
                first.start().atZone(ZONE).getDayOfWeek(),
                LocalTime.of(8, 0),
                LocalTime.of(20, 0)
        );

        return new Fixture(
                first.tenantId(),
                first.slug(),
                first.serviceId(),
                professionalId,
                first.start()
        );
    }

    // =====================================================
    // FIXTURE: ALTERAÇÃO DO HORÁRIO
    // =====================================================

    private Fixture at(
            Fixture fixture,
            Instant start
    ) {

        return new Fixture(
                fixture.tenantId(),
                fixture.slug(),
                fixture.serviceId(),
                fixture.professionalId(),
                start
        );
    }

    // =====================================================
    // EXECUÇÃO CONCORRENTE
    // =====================================================

    private List<Integer> createConcurrently(
            Fixture first,
            Fixture second
    ) throws Exception {

        // Tokens distintos para evitar que a proteção contra
        // reutilização de token interfira no teste de agenda.
        VerifiedToken firstToken = createVerifiedToken(first);
        VerifiedToken secondToken = createVerifiedToken(second);

        String firstKey = UUID.randomUUID().toString();
        String secondKey = UUID.randomUUID().toString();

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

        try {

            Future<Integer> firstResult = executor.submit(
                    () -> {

                        ready.countDown();

                        if (!start.await(10, TimeUnit.SECONDS)) {
                            throw new IllegalStateException(
                                    "Timeout aguardando início."
                            );
                        }

                        return createStatus(
                                first,
                                firstToken,
                                firstKey
                        );
                    }
            );

            Future<Integer> secondResult = executor.submit(
                    () -> {

                        ready.countDown();

                        if (!start.await(10, TimeUnit.SECONDS)) {
                            throw new IllegalStateException(
                                    "Timeout aguardando início."
                            );
                        }

                        return createStatus(
                                second,
                                secondToken,
                                secondKey
                        );
                    }
            );

            assertThat(
                    ready.await(10, TimeUnit.SECONDS)
            ).isTrue();

            start.countDown();

            return List.of(
                    firstResult.get(30, TimeUnit.SECONDS),
                    secondResult.get(30, TimeUnit.SECONDS)
            );

        } finally {

            start.countDown();

            executor.shutdownNow();

            assertThat(
                    executor.awaitTermination(
                            10,
                            TimeUnit.SECONDS
                    )
            ).isTrue();
        }
    }

    // =====================================================
    // REQUISIÇÃO HTTP
    // =====================================================

    private int createStatus(Fixture fixture)
            throws Exception {

        return createStatus(
                fixture,
                createVerifiedToken(fixture),
                UUID.randomUUID().toString()
        );
    }

    private int createStatus(
            Fixture fixture,
            VerifiedToken verification,
            String idempotencyKey
    ) throws Exception {

        return mvc.perform(
                        post(
                                "/api/v1/public/"
                                        + fixture.slug()
                                        + "/bookings"
                        )
                                .header(
                                        "Idempotency-Key",
                                        idempotencyKey
                                )
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content("""
                                        {
                                            "verificationToken": "%s",
                                            "serviceId": "%s",
                                            "professionalId": "%s",
                                            "start": "%s",
                                            "customerMessage": "Teste concorrente"
                                        }
                                        """.formatted(
                                        verification.token(),
                                        fixture.serviceId(),
                                        fixture.professionalId(),
                                        fixture.start()
                                ))
                )
                .andReturn()
                .getResponse()
                .getStatus();
    }

    // =====================================================
    // DISPONIBILIDADE
    // =====================================================

    private boolean isAvailable(Fixture fixture) {

        return findAvailableSlots.execute(
                fixture.tenantId(),
                fixture.professionalId(),
                fixture.start().atZone(ZONE).toLocalDate(),
                60,
                0,
                0,
                15
        ).stream().anyMatch(
                slot -> slot.start()
                        .toInstant()
                        .equals(fixture.start())
        );
    }

    // =====================================================
    // OCUPAÇÃO
    // =====================================================

    private int countOccupancy(Fixture fixture) {

        return occupancy.findOccupiedIntervals(
                fixture.tenantId(),
                fixture.professionalId(),
                fixture.start().minusSeconds(3600),
                fixture.start().plusSeconds(10800)
        ).size();
    }

    // =====================================================
    // CONSULTAS DE PERSISTÊNCIA
    // =====================================================

    private Long countBookings(Fixture fixture) {

        return jdbc.queryForObject("""
                        SELECT COUNT(*)
                          FROM appointments
                         WHERE tenant_id = ?
                           AND professional_id = ?
                        """,
                Long.class,
                fixture.tenantId(),
                fixture.professionalId()
        );
    }

    private Long countTenantBookings(UUID tenantId) {

        return jdbc.queryForObject("""
                        SELECT COUNT(*)
                          FROM appointments
                         WHERE tenant_id = ?
                        """,
                Long.class,
                tenantId
        );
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

    private Instant bookingStart(
            UUID tenantId,
            UUID bookingId
    ) {

        return jdbc.queryForObject("""
                        SELECT start_at
                          FROM appointments
                         WHERE tenant_id = ?
                           AND id = ?
                        """,
                (rs, rowNum) ->
                        rs.getTimestamp("start_at").toInstant(),
                tenantId,
                bookingId
        );
    }
}
