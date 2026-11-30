package com.spaflow.booking.application.usecase;

import com.spaflow.availability.application.usecase.AvailabilityApplicationService;
import com.spaflow.booking.application.port.out.BookingRepositoryPort;
import com.spaflow.booking.domain.exception.BookingConflictException;
import com.spaflow.booking.domain.model.Booking;
import com.spaflow.booking.support.PublicBookingIntegrationTestSupport;
import com.spaflow.professional.application.usecase.ProfessionalApplicationService;
import com.spaflow.service.application.port.in.ManageServiceCatalogUseCase;
import com.spaflow.service.domain.model.SpaService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BookingBufferRescheduleIntegrationTest extends PublicBookingIntegrationTestSupport {

    @Autowired
    private CreateBookingUseCase createBooking;

    @Autowired
    private RescheduleBookingUseCase rescheduleBooking;

    @Autowired
    private BookingRepositoryPort bookings;

    @Autowired
    private ManageServiceCatalogUseCase catalog;

    @Autowired
    private ProfessionalApplicationService professionals;

    @Autowired
    private AvailabilityApplicationService availability;

    // =========================================================
    // REAGENDAMENTO E INTERVALOS DE OCUPAÇÃO
    // =========================================================

    @Test
    void shouldRescheduleBookingWithoutBuffers() {

        Fixture fixture = createFixture();

        Booking original = book(fixture);

        Instant target = atTime(
                fixture,
                LocalTime.of(17, 0)
        );

        Booking updated = reschedule(
                fixture,
                original,
                target
        );

        assertRescheduledBooking(
                fixture,
                original,
                updated,
                target
        );

        assertThat(updated.occupiedStart())
                .isEqualTo(updated.start());

        assertThat(updated.occupiedEnd())
                .isEqualTo(updated.end());
    }

    @Test
    void shouldRecalculateOccupiedStartUsingOriginalBufferBefore() {

        Fixture fixture = createFixture();

        configureBuffers(fixture, 10, 0);

        Booking original = book(fixture);

        Instant target = atTime(
                fixture,
                LocalTime.of(17, 0)
        );

        Booking updated = reschedule(
                fixture,
                original,
                target
        );

        assertRescheduledBooking(
                fixture,
                original,
                updated,
                target
        );

        assertThat(updated.occupiedStart())
                .isEqualTo(target.minusSeconds(600));

        assertThat(updated.occupiedEnd())
                .isEqualTo(updated.end());
    }

    @Test
    void shouldRecalculateOccupiedEndUsingOriginalBufferAfter() {

        Fixture fixture = createFixture();

        configureBuffers(fixture, 0, 15);

        Booking original = book(fixture);

        Instant target = atTime(
                fixture,
                LocalTime.of(17, 0)
        );

        Booking updated = reschedule(
                fixture,
                original,
                target
        );

        assertRescheduledBooking(
                fixture,
                original,
                updated,
                target
        );

        assertThat(updated.occupiedEnd())
                .isEqualTo(target.plusSeconds(4500));
    }

    @Test
    void shouldRescheduleBookingWithBothBuffers() {

        Fixture fixture = createFixture();

        configureBuffers(fixture, 10, 15);

        Booking original = book(fixture);

        Instant target = atTime(
                fixture,
                LocalTime.of(17, 0)
        );

        Booking updated = reschedule(
                fixture,
                original,
                target
        );

        assertRescheduledBooking(
                fixture,
                original,
                updated,
                target
        );

        assertThat(updated.occupiedStart())
                .isEqualTo(target.minusSeconds(600));

        assertThat(updated.occupiedEnd())
                .isEqualTo(target.plusSeconds(4500));

        assertThat(countBookings(fixture))
                .isEqualTo(1);
    }

    // =========================================================
    // PRESERVAÇÃO DOS SNAPSHOTS
    // =========================================================

    @Test
    void shouldPreserveOriginalSnapshotAfterCatalogUpdate() {

        Fixture fixture = createFixture();

        configureBuffers(fixture, 10, 15);

        Booking original = book(fixture);

        SpaService current = catalog.getService(
                fixture.tenantId(),
                fixture.serviceId()
        );

        catalog.updateService(
                current.tenantId(),
                current.id(),
                current.categoryId(),
                "Massagem Premium",
                current.description(),
                90,
                20,
                30,
                new BigDecimal("250.00")
        );

        Instant target = atTime(
                fixture,
                LocalTime.of(17, 0)
        );

        Booking updated = reschedule(
                fixture,
                original,
                target
        );

        assertRescheduledBooking(
                fixture,
                original,
                updated,
                target
        );

        assertThat(updated.serviceNameSnapshot())
                .isEqualTo("Massagem Relaxante");

        assertThat(updated.durationMinutesSnapshot())
                .isEqualTo(60);

        assertThat(updated.bufferBeforeMinutesSnapshot())
                .isEqualTo(10);

        assertThat(updated.bufferAfterMinutesSnapshot())
                .isEqualTo(15);

        assertThat(updated.priceSnapshot())
                .isEqualByComparingTo("150.00");
    }

    @Test
    void shouldPreserveOriginalProfessionalCustomization() {

        Fixture fixture = createFixture();

        configureBuffers(fixture, 10, 15);

        configureProfessionalService(
                fixture,
                new BigDecimal("220.00"),
                90
        );

        Booking original = book(fixture);

        configureProfessionalService(
                fixture,
                new BigDecimal("300.00"),
                120
        );

        configureBuffers(fixture, 30, 45);

        Instant target = atTime(
                fixture,
                LocalTime.of(17, 0)
        );

        Booking updated = reschedule(
                fixture,
                original,
                target
        );

        assertRescheduledBooking(
                fixture,
                original,
                updated,
                target
        );

        assertThat(updated.durationMinutesSnapshot())
                .isEqualTo(90);

        assertThat(updated.priceSnapshot())
                .isEqualByComparingTo("220.00");

        assertThat(updated.bufferBeforeMinutesSnapshot())
                .isEqualTo(10);

        assertThat(updated.bufferAfterMinutesSnapshot())
                .isEqualTo(15);
    }

    // =========================================================
    // CONFLITOS EXCLUSIVAMENTE NOS BUFFERS
    // =========================================================

    @Test
    void shouldRejectRescheduleConflictingOnlyInBufferBefore() {

        Fixture fixture = createFixture();

        configureBuffers(fixture, 15, 0);

        Booking original = book(fixture);

        book(
                fixture,
                atTime(fixture, LocalTime.of(16, 0))
        );

        // Reserva existente: 16:00 - 17:00
        // Novo atendimento: 17:00 - 18:00
        // Nova preparação:  16:45 - 17:00

        Instant target = atTime(
                fixture,
                LocalTime.of(17, 0)
        );

        assertRescheduleRejected(
                fixture,
                original,
                target
        );

        assertThat(countBookings(fixture))
                .isEqualTo(2);
    }

    @Test
    void shouldRejectRescheduleConflictingOnlyInBufferAfter() {

        Fixture fixture = createFixture();

        configureBuffers(fixture, 0, 15);

        Booking original = book(fixture);

        book(
                fixture,
                atTime(fixture, LocalTime.of(17, 0))
        );

        // Novo atendimento: 16:00 - 17:00
        // Nova finalização: 17:00 - 17:15
        // Reserva existente: 17:00 - 18:00

        Instant target = atTime(
                fixture,
                LocalTime.of(16, 0)
        );

        assertRescheduleRejected(
                fixture,
                original,
                target
        );

        assertThat(countBookings(fixture))
                .isEqualTo(2);
    }

    @Test
    void shouldAllowRescheduleWithAdjacentOccupiedIntervals() {

        Fixture fixture = createFixture();

        configureBuffers(fixture, 15, 15);

        Booking original = book(fixture);

        Booking existing = book(
                fixture,
                atTime(fixture, LocalTime.of(16, 0))
        );

        // Ocupação existente: 15:45 - 17:15
        // Nova ocupação:      17:15 - 18:45

        Instant target = atTime(
                fixture,
                LocalTime.of(17, 30)
        );

        Booking updated = reschedule(
                fixture,
                original,
                target
        );

        assertRescheduledBooking(
                fixture,
                original,
                updated,
                target
        );

        assertThat(updated.occupiedStart())
                .isEqualTo(existing.occupiedEnd());

        assertThat(countBookings(fixture))
                .isEqualTo(2);
    }

    // =========================================================
    // EXCLUSÃO DA PRÓPRIA OCUPAÇÃO
    // =========================================================

    @Test
    void shouldExcludeOwnOccupiedIntervalWhenRescheduling() {

        Fixture fixture = createFixture();

        configureBuffers(fixture, 15, 15);

        Booking original = book(fixture);

        // Ocupação original: 13:45 - 15:15
        // Nova ocupação:     14:00 - 15:30
        //
        // A própria reserva não deve gerar conflito.

        Instant target = original.start()
                .plusSeconds(900);

        Booking updated = reschedule(
                fixture,
                original,
                target
        );

        assertRescheduledBooking(
                fixture,
                original,
                updated,
                target
        );

        assertThat(countBookings(fixture))
                .isEqualTo(1);
    }

    // =========================================================
    // BLOQUEIOS EXCLUSIVAMENTE NOS BUFFERS
    // =========================================================

    @Test
    void shouldRejectRescheduleWhenBlockOverlapsBufferBefore() {

        Fixture fixture = createFixture();

        configureBuffers(fixture, 10, 15);

        Booking original = book(fixture);

        Instant target = atTime(
                fixture,
                LocalTime.of(17, 0)
        );

        addBlock(
                fixture,
                target.minusSeconds(600),
                target
        );

        assertRescheduleRejected(
                fixture,
                original,
                target
        );
    }

    @Test
    void shouldRejectRescheduleWhenBlockOverlapsBufferAfter() {

        Fixture fixture = createFixture();

        configureBuffers(fixture, 10, 15);

        Booking original = book(fixture);

        Instant target = atTime(
                fixture,
                LocalTime.of(17, 0)
        );

        Instant targetEnd = target.plusSeconds(3600);

        addBlock(
                fixture,
                targetEnd,
                targetEnd.plusSeconds(900)
        );

        assertRescheduleRejected(
                fixture,
                original,
                target
        );
    }

    // =========================================================
    // LIMITES DO EXPEDIENTE
    // =========================================================

    @Test
    void shouldRejectRescheduleWhenBufferBeforeExceedsOpening() {

        Fixture fixture = createFixture();

        configureBuffers(fixture, 10, 15);

        Booking original = book(fixture);

        Instant target = atTime(
                fixture,
                LocalTime.of(8, 0)
        );

        assertRescheduleRejected(
                fixture,
                original,
                target
        );
    }

    @Test
    void shouldRejectRescheduleWhenBufferAfterExceedsClosing() {

        Fixture fixture = createFixture();

        configureBuffers(fixture, 10, 15);

        Booking original = book(fixture);

        Instant target = atTime(
                fixture,
                LocalTime.of(19, 0)
        );

        assertRescheduleRejected(
                fixture,
                original,
                target
        );
    }

    // =========================================================
    // HELPERS — AGENDAMENTOS
    // =========================================================

    private Booking book(Fixture fixture) {

        return book(fixture, fixture.start());
    }

    private Booking book(
            Fixture fixture,
            Instant start
    ) {

        UUID customerId = createCustomer(fixture);

        Booking created = createBooking.execute(
                fixture.tenantId(),
                customerId,
                fixture.professionalId(),
                fixture.serviceId(),
                start,
                "Teste de reagendamento com buffers",
                null
        );

        return reload(fixture, created.id());
    }

    private Booking reschedule(
            Fixture fixture,
            Booking original,
            Instant target
    ) {

        return rescheduleBooking.execute(
                fixture.tenantId(),
                original.id(),
                target,
                UUID.randomUUID(),
                "Reagendamento para teste dos buffers"
        );
    }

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
                "Cliente teste de reagendamento",
                phone
        );

        return customerId;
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
    // HELPERS — CATÁLOGO E DISPONIBILIDADE
    // =========================================================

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

    private void configureProfessionalService(
            Fixture fixture,
            BigDecimal price,
            Integer duration
    ) {

        professionals.removeService(
                fixture.tenantId(),
                fixture.professionalId(),
                fixture.serviceId()
        );

        professionals.assignService(
                fixture.tenantId(),
                fixture.professionalId(),
                fixture.serviceId(),
                price,
                duration
        );
    }

    private void addBlock(
            Fixture fixture,
            Instant start,
            Instant end
    ) {

        availability.addBlock(
                fixture.tenantId(),
                fixture.professionalId(),
                start,
                end,
                "Bloqueio para teste de reagendamento"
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

    private void assertRescheduledBooking(
            Fixture fixture,
            Booking original,
            Booking updated,
            Instant expectedStart
    ) {

        Instant expectedEnd = expectedStart.plusSeconds(
                original.durationMinutesSnapshot() * 60L
        );

        Instant expectedOccupiedStart =
                expectedStart.minusSeconds(
                        original.bufferBeforeMinutesSnapshot() * 60L
                );

        Instant expectedOccupiedEnd =
                expectedEnd.plusSeconds(
                        original.bufferAfterMinutesSnapshot() * 60L
                );

        Booking persisted = reload(
                fixture,
                original.id()
        );

        // Validar tanto o retorno do caso de uso
        // quanto o estado reconstruído do PostgreSQL.

        assertThat(updated.id())
                .isEqualTo(original.id());

        assertThat(updated.start())
                .isEqualTo(expectedStart);

        assertThat(updated.end())
                .isEqualTo(expectedEnd);

        assertThat(updated.occupiedStart())
                .isEqualTo(expectedOccupiedStart);

        assertThat(updated.occupiedEnd())
                .isEqualTo(expectedOccupiedEnd);

        assertThat(persisted.start())
                .isEqualTo(expectedStart);

        assertThat(persisted.end())
                .isEqualTo(expectedEnd);

        assertThat(persisted.occupiedStart())
                .isEqualTo(expectedOccupiedStart);

        assertThat(persisted.occupiedEnd())
                .isEqualTo(expectedOccupiedEnd);

        assertThat(persisted.scheduleRevision())
                .isEqualTo(
                        original.scheduleRevision() + 1
                );

        assertThat(updated.scheduleRevision())
                .isEqualTo(persisted.scheduleRevision());

        assertThat(persisted.updatedAt())
                .isAfterOrEqualTo(original.updatedAt());

        assertSnapshotPreserved(original, updated);

        assertSnapshotPreserved(original, persisted);
    }

    private void assertSnapshotPreserved(
            Booking original,
            Booking current
    ) {

        assertThat(current.id())
                .isEqualTo(original.id());

        assertThat(current.tenantId())
                .isEqualTo(original.tenantId());

        assertThat(current.customerId())
                .isEqualTo(original.customerId());

        assertThat(current.professionalId())
                .isEqualTo(original.professionalId());

        assertThat(current.serviceId())
                .isEqualTo(original.serviceId());

        assertThat(current.status())
                .isEqualTo(original.status());

        assertThat(current.serviceNameSnapshot())
                .isEqualTo(original.serviceNameSnapshot());

        assertThat(current.durationMinutesSnapshot())
                .isEqualTo(original.durationMinutesSnapshot());

        assertThat(current.bufferBeforeMinutesSnapshot())
                .isEqualTo(original.bufferBeforeMinutesSnapshot());

        assertThat(current.bufferAfterMinutesSnapshot())
                .isEqualTo(original.bufferAfterMinutesSnapshot());

        assertThat(current.priceSnapshot())
                .isEqualByComparingTo(original.priceSnapshot());

        assertThat(current.customerMessage())
                .isEqualTo(original.customerMessage());

        assertThat(current.expiresAt())
                .isEqualTo(original.expiresAt());

        assertThat(current.createdAt())
                .isEqualTo(original.createdAt());
    }

    private void assertRescheduleRejected(
            Fixture fixture,
            Booking original,
            Instant target
    ) {

        Booking before = reload(
                fixture,
                original.id()
        );

        assertThatThrownBy(
                () -> reschedule(
                        fixture,
                        original,
                        target
                )
        ).isInstanceOf(
                BookingConflictException.class
        );

        Booking after = reload(
                fixture,
                original.id()
        );

        // Nenhuma alteração parcial pode permanecer
        // após a rejeição do reagendamento.

        assertThat(after)
                .isEqualTo(before);
    }

    private int countBookings(Fixture fixture) {

        Integer count = jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                          FROM appointments
                         WHERE tenant_id = ?
                        """,
                Integer.class,
                fixture.tenantId()
        );

        assertThat(count).isNotNull();

        return count;
    }
}
