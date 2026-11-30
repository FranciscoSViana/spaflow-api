package com.spaflow.booking.application.usecase;

import com.spaflow.availability.application.usecase.AvailabilityApplicationService;
import com.spaflow.booking.application.port.out.BookingRepositoryPort;
import com.spaflow.booking.domain.exception.BookingConflictException;
import com.spaflow.booking.domain.model.Booking;
import com.spaflow.booking.domain.model.BookingStatus;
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

class BookingBufferCreationIntegrationTest extends PublicBookingIntegrationTestSupport {

    private static final BigDecimal DEFAULT_PRICE = new BigDecimal("150.00");

    @Autowired
    private CreateBookingUseCase createBooking;

    @Autowired
    private BookingRepositoryPort bookings;

    @Autowired
    private ManageServiceCatalogUseCase catalog;

    @Autowired
    private ProfessionalApplicationService professionals;

    @Autowired
    private AvailabilityApplicationService availability;

    // =========================================================
    // CRIAÇÃO E PERSISTÊNCIA
    // =========================================================

    @Test
    void shouldCreateBookingWithoutBuffers() {

        Fixture fixture = createFixture();

        Booking booking = book(fixture);

        assertPersistedBooking(
                fixture,
                booking.id(),
                fixture.start(),
                60,
                0,
                0,
                DEFAULT_PRICE
        );
    }

    @Test
    void shouldCreateBookingWithBufferBefore() {

        Fixture fixture = createFixture();

        configureBuffers(fixture, 10, 0);

        Booking booking = book(fixture);

        assertPersistedBooking(
                fixture,
                booking.id(),
                fixture.start(),
                60,
                10,
                0,
                DEFAULT_PRICE
        );
    }

    @Test
    void shouldCreateBookingWithBufferAfter() {

        Fixture fixture = createFixture();

        configureBuffers(fixture, 0, 15);

        Booking booking = book(fixture);

        assertPersistedBooking(
                fixture,
                booking.id(),
                fixture.start(),
                60,
                0,
                15,
                DEFAULT_PRICE
        );
    }

    @Test
    void shouldCreateBookingWithBothBuffers() {

        Fixture fixture = createFixture();

        configureBuffers(fixture, 10, 15);

        Booking booking = book(fixture);

        assertPersistedBooking(
                fixture,
                booking.id(),
                fixture.start(),
                60,
                10,
                15,
                DEFAULT_PRICE
        );

        assertThat(countBookings(fixture))
                .isEqualTo(1);
    }

    @Test
    void shouldPersistServiceBufferSnapshot() {

        Fixture fixture = createFixture();

        configureBuffers(fixture, 20, 25);

        Booking booking = book(fixture);

        Booking persisted = reload(
                fixture,
                booking.id()
        );

        assertThat(persisted.serviceNameSnapshot())
                .isEqualTo("Massagem Relaxante");

        assertThat(persisted.durationMinutesSnapshot())
                .isEqualTo(60);

        assertThat(persisted.bufferBeforeMinutesSnapshot())
                .isEqualTo(20);

        assertThat(persisted.bufferAfterMinutesSnapshot())
                .isEqualTo(25);

        assertThat(persisted.priceSnapshot())
                .isEqualByComparingTo(DEFAULT_PRICE);

        assertPersistedBooking(
                fixture,
                booking.id(),
                fixture.start(),
                60,
                20,
                25,
                DEFAULT_PRICE
        );
    }

    @Test
    void shouldPersistCompleteOccupiedInterval() {

        Fixture fixture = createFixture();

        configureBuffers(fixture, 10, 15);

        Booking booking = book(fixture);

        PersistedBooking persisted = readDatabase(
                fixture,
                booking.id()
        );

        assertThat(persisted.start())
                .isEqualTo(fixture.start());

        assertThat(persisted.end())
                .isEqualTo(
                        fixture.start().plusSeconds(3600)
                );

        assertThat(persisted.occupiedStart())
                .isEqualTo(
                        fixture.start().minusSeconds(600)
                );

        assertThat(persisted.occupiedEnd())
                .isEqualTo(
                        fixture.start().plusSeconds(4500)
                );

        assertThat(
                java.time.Duration.between(
                        persisted.occupiedStart(),
                        persisted.occupiedEnd()
                ).toMinutes()
        ).isEqualTo(85);
    }

    // =========================================================
    // PERSONALIZAÇÃO DO PROFISSIONAL
    // =========================================================

    @Test
    void shouldApplyCustomProfessionalDuration() {

        Fixture fixture = createFixture();

        configureBuffers(fixture, 10, 15);

        configureProfessionalService(
                fixture,
                null,
                90
        );

        Booking booking = book(fixture);

        assertPersistedBooking(
                fixture,
                booking.id(),
                fixture.start(),
                90,
                10,
                15,
                DEFAULT_PRICE
        );
    }

    @Test
    void shouldApplyCustomProfessionalPrice() {

        Fixture fixture = createFixture();

        configureBuffers(fixture, 10, 15);

        BigDecimal customPrice =
                new BigDecimal("220.00");

        configureProfessionalService(
                fixture,
                customPrice,
                null
        );

        Booking booking = book(fixture);

        assertPersistedBooking(
                fixture,
                booking.id(),
                fixture.start(),
                60,
                10,
                15,
                customPrice
        );
    }

    // =========================================================
    // CONFLITOS DE OCUPAÇÃO
    // =========================================================

    @Test
    void shouldRejectConflictOnlyInCandidateBufferBefore() {

        Fixture fixture = createFixture();

        configureBuffers(fixture, 15, 0);

        Booking original = book(fixture);

        // Original:
        // Atendimento: 14:00 - 15:00
        // Ocupação:    13:45 - 15:00
        //
        // Candidato:
        // Atendimento: 15:00 - 16:00
        // Ocupação:    14:45 - 16:00

        Instant candidateStart =
                fixture.start().plusSeconds(3600);

        assertBookingRejected(
                fixture,
                candidateStart
        );

        assertThat(countBookings(fixture))
                .isEqualTo(1);

        assertPersistedBooking(
                fixture,
                original.id(),
                fixture.start(),
                60,
                15,
                0,
                DEFAULT_PRICE
        );
    }

    @Test
    void shouldRejectConflictOnlyInCandidateBufferAfter() {

        Fixture fixture = createFixture();

        configureBuffers(fixture, 0, 15);

        Booking original = book(fixture);

        // Original:
        // Atendimento: 14:00 - 15:00
        // Ocupação:    14:00 - 15:15
        //
        // Candidato:
        // Atendimento: 13:00 - 14:00
        // Ocupação:    13:00 - 14:15

        Instant candidateStart =
                fixture.start().minusSeconds(3600);

        assertBookingRejected(
                fixture,
                candidateStart
        );

        assertThat(countBookings(fixture))
                .isEqualTo(1);

        assertPersistedBooking(
                fixture,
                original.id(),
                fixture.start(),
                60,
                0,
                15,
                DEFAULT_PRICE
        );
    }

    @Test
    void shouldAllowAdjacentOccupiedIntervals() {

        Fixture fixture = createFixture();

        configureBuffers(fixture, 15, 15);

        Booking first = book(fixture);

        // Primeira ocupação: 13:45 - 15:15
        // Segunda ocupação:  15:15 - 16:45

        Instant secondStart =
                fixture.start().plusSeconds(90 * 60L);

        Booking second = book(
                fixture,
                secondStart
        );

        Booking persistedFirst = reload(
                fixture,
                first.id()
        );

        Booking persistedSecond = reload(
                fixture,
                second.id()
        );

        assertThat(persistedFirst.occupiedEnd())
                .isEqualTo(
                        persistedSecond.occupiedStart()
                );

        assertPersistedBooking(
                fixture,
                second.id(),
                secondStart,
                60,
                15,
                15,
                DEFAULT_PRICE
        );

        assertThat(countBookings(fixture))
                .isEqualTo(2);
    }

    // =========================================================
    // IMUTABILIDADE DOS SNAPSHOTS
    // =========================================================

    @Test
    void shouldPreserveExistingSnapshotAfterCatalogUpdate() {

        Fixture fixture = createFixture();

        configureBuffers(fixture, 10, 15);

        Booking original = book(fixture);

        SpaService current = catalog.getService(
                fixture.tenantId(),
                fixture.serviceId()
        );

        BigDecimal newPrice =
                new BigDecimal("250.00");

        catalog.updateService(
                current.tenantId(),
                current.id(),
                current.categoryId(),
                "Massagem Premium",
                current.description(),
                90,
                20,
                30,
                newPrice
        );

        // O agendamento existente deve preservar
        // integralmente as condições originais.

        assertPersistedBooking(
                fixture,
                original.id(),
                fixture.start(),
                60,
                10,
                15,
                DEFAULT_PRICE
        );

        assertThat(
                reload(fixture, original.id())
                        .serviceNameSnapshot()
        ).isEqualTo("Massagem Relaxante");

        // Um novo agendamento deve utilizar
        // as condições atualizadas do catálogo.

        Instant newStart =
                fixture.start().plusSeconds(120 * 60L);

        Booking newBooking = book(
                fixture,
                newStart
        );

        assertPersistedBooking(
                fixture,
                newBooking.id(),
                newStart,
                90,
                20,
                30,
                newPrice
        );

        assertThat(
                reload(fixture, newBooking.id())
                        .serviceNameSnapshot()
        ).isEqualTo("Massagem Premium");

        assertThat(countBookings(fixture))
                .isEqualTo(2);
    }

    // =========================================================
    // AGENDAMENTO PÚBLICO VIA HTTP
    // =========================================================

    @Test
    void shouldPersistBuffersWhenCreatingPublicBooking()
            throws Exception {

        Fixture fixture = createFixture();

        configureBuffers(fixture, 10, 15);

        PublicBookingFixture publicBooking =
                createPublicBooking(fixture);

        assertPersistedBooking(
                fixture,
                publicBooking.bookingId(),
                fixture.start(),
                60,
                10,
                15,
                DEFAULT_PRICE
        );

        assertThat(countBookings(fixture))
                .isEqualTo(1);
    }

    // =========================================================
    // ISOLAMENTO MULTI-TENANT
    // =========================================================

    @Test
    void shouldIsolateBookingBuffersBetweenTenants() {

        Fixture tenantA = createFixture();

        Fixture tenantB = createFixture();

        configureBuffers(tenantA, 10, 15);

        configureBuffers(tenantB, 30, 45);

        Booking bookingA = book(tenantA);

        Booking bookingB = book(tenantB);

        assertPersistedBooking(
                tenantA,
                bookingA.id(),
                tenantA.start(),
                60,
                10,
                15,
                DEFAULT_PRICE
        );

        assertPersistedBooking(
                tenantB,
                bookingB.id(),
                tenantB.start(),
                60,
                30,
                45,
                DEFAULT_PRICE
        );

        assertThat(
                bookings.findById(
                        tenantA.tenantId(),
                        bookingB.id()
                )
        ).isEmpty();

        assertThat(
                bookings.findById(
                        tenantB.tenantId(),
                        bookingA.id()
                )
        ).isEmpty();

        assertThat(countBookings(tenantA))
                .isEqualTo(1);

        assertThat(countBookings(tenantB))
                .isEqualTo(1);
    }

    // =========================================================
    // LIMITES DO EXPEDIENTE
    // =========================================================

    @Test
    void shouldRejectBookingWhenBufferBeforeExceedsOpening() {

        Fixture fixture = createFixture();

        configureBuffers(fixture, 10, 0);

        Instant opening = atTime(
                fixture,
                LocalTime.of(8, 0)
        );

        assertBookingRejected(
                fixture,
                opening
        );

        assertThat(countBookings(fixture))
                .isZero();
    }

    @Test
    void shouldRejectBookingWhenBufferAfterExceedsClosing() {

        Fixture fixture = createFixture();

        configureBuffers(fixture, 0, 15);

        Instant candidateStart = atTime(
                fixture,
                LocalTime.of(19, 0)
        );

        assertBookingRejected(
                fixture,
                candidateStart
        );

        assertThat(countBookings(fixture))
                .isZero();
    }

    // =========================================================
    // BLOQUEIOS EXCLUSIVAMENTE NOS BUFFERS
    // =========================================================

    @Test
    void shouldRejectBookingWhenBlockOverlapsOnlyBufferBefore() {

        Fixture fixture = createFixture();

        configureBuffers(fixture, 10, 15);

        availability.addBlock(
                fixture.tenantId(),
                fixture.professionalId(),
                fixture.start().minusSeconds(600),
                fixture.start(),
                "Bloqueio durante a preparação"
        );

        assertBookingRejected(
                fixture,
                fixture.start()
        );

        assertThat(countBookings(fixture))
                .isZero();
    }

    @Test
    void shouldRejectBookingWhenBlockOverlapsOnlyBufferAfter() {

        Fixture fixture = createFixture();

        configureBuffers(fixture, 10, 15);

        Instant serviceEnd =
                fixture.start().plusSeconds(3600);

        availability.addBlock(
                fixture.tenantId(),
                fixture.professionalId(),
                serviceEnd,
                serviceEnd.plusSeconds(900),
                "Bloqueio durante a finalização"
        );

        assertBookingRejected(
                fixture,
                fixture.start()
        );

        assertThat(countBookings(fixture))
                .isZero();
    }

    // =========================================================
    // HELPERS — CRIAÇÃO DE AGENDAMENTOS
    // =========================================================

    private Booking book(Fixture fixture) {

        return book(
                fixture,
                fixture.start()
        );
    }

    private Booking book(
            Fixture fixture,
            Instant requestedStart
    ) {

        UUID customerId = createCustomer(fixture);

        return createBooking.execute(
                fixture.tenantId(),
                customerId,
                fixture.professionalId(),
                fixture.serviceId(),
                requestedStart,
                "Teste de integração dos buffers",
                null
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
                "Cliente teste de buffers",
                phone
        );

        return customerId;
    }

    private void assertBookingRejected(
            Fixture fixture,
            Instant requestedStart
    ) {

        assertThatThrownBy(
                () -> book(fixture, requestedStart)
        ).isInstanceOf(
                BookingConflictException.class
        );
    }

    // =========================================================
    // HELPERS — CATÁLOGO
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
            BigDecimal customPrice,
            Integer customDuration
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
                customPrice,
                customDuration
        );
    }

    // =========================================================
    // HELPERS — CONSULTAS E VALIDAÇÕES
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

    private void assertPersistedBooking(
            Fixture fixture,
            UUID bookingId,
            Instant expectedStart,
            int expectedDuration,
            int expectedBefore,
            int expectedAfter,
            BigDecimal expectedPrice
    ) {

        Instant expectedEnd =
                expectedStart.plusSeconds(
                        expectedDuration * 60L
                );

        Instant expectedOccupiedStart =
                expectedStart.minusSeconds(
                        expectedBefore * 60L
                );

        Instant expectedOccupiedEnd =
                expectedEnd.plusSeconds(
                        expectedAfter * 60L
                );

        // 1. Validar o domínio reconstruído pelo repository.

        Booking booking = reload(
                fixture,
                bookingId
        );

        assertThat(booking.tenantId())
                .isEqualTo(fixture.tenantId());

        assertThat(booking.professionalId())
                .isEqualTo(fixture.professionalId());

        assertThat(booking.serviceId())
                .isEqualTo(fixture.serviceId());

        assertThat(booking.start())
                .isEqualTo(expectedStart);

        assertThat(booking.end())
                .isEqualTo(expectedEnd);

        assertThat(booking.occupiedStart())
                .isEqualTo(expectedOccupiedStart);

        assertThat(booking.occupiedEnd())
                .isEqualTo(expectedOccupiedEnd);

        assertThat(booking.durationMinutesSnapshot())
                .isEqualTo(expectedDuration);

        assertThat(booking.bufferBeforeMinutesSnapshot())
                .isEqualTo(expectedBefore);

        assertThat(booking.bufferAfterMinutesSnapshot())
                .isEqualTo(expectedAfter);

        assertThat(booking.priceSnapshot())
                .isEqualByComparingTo(expectedPrice);

        assertThat(booking.status())
                .isEqualTo(
                        BookingStatus.PENDING_CONFIRMATION
                );

        assertThat(booking.scheduleRevision())
                .isZero();

        assertThat(booking.expiresAt())
                .isNotNull()
                .isAfter(booking.createdAt());

        // 2. Validar diretamente os dados do PostgreSQL.

        PersistedBooking persisted = readDatabase(
                fixture,
                bookingId
        );

        assertThat(persisted.start())
                .isEqualTo(expectedStart);

        assertThat(persisted.end())
                .isEqualTo(expectedEnd);

        assertThat(persisted.occupiedStart())
                .isEqualTo(expectedOccupiedStart);

        assertThat(persisted.occupiedEnd())
                .isEqualTo(expectedOccupiedEnd);

        assertThat(persisted.duration())
                .isEqualTo(expectedDuration);

        assertThat(persisted.bufferBefore())
                .isEqualTo(expectedBefore);

        assertThat(persisted.bufferAfter())
                .isEqualTo(expectedAfter);

        assertThat(persisted.price())
                .isEqualByComparingTo(expectedPrice);

        assertThat(persisted.status())
                .isEqualTo("PENDING_CONFIRMATION");

        assertThat(persisted.scheduleRevision())
                .isZero();
    }

    private PersistedBooking readDatabase(
            Fixture fixture,
            UUID bookingId
    ) {

        PersistedBooking persisted =
                jdbc.queryForObject(
                        """
                                SELECT start_at,
                                       end_at,
                                       occupied_start_at,
                                       occupied_end_at,
                                       duration_minutes_snapshot,
                                       buffer_before_minutes_snapshot,
                                       buffer_after_minutes_snapshot,
                                       price_snapshot,
                                       status,
                                       schedule_revision
                                  FROM appointments
                                 WHERE tenant_id = ?
                                   AND id = ?
                                """,
                        (rs, rowNum) -> new PersistedBooking(
                                rs.getTimestamp(
                                        "start_at"
                                ).toInstant(),
                                rs.getTimestamp(
                                        "end_at"
                                ).toInstant(),
                                rs.getTimestamp(
                                        "occupied_start_at"
                                ).toInstant(),
                                rs.getTimestamp(
                                        "occupied_end_at"
                                ).toInstant(),
                                rs.getInt(
                                        "duration_minutes_snapshot"
                                ),
                                rs.getInt(
                                        "buffer_before_minutes_snapshot"
                                ),
                                rs.getInt(
                                        "buffer_after_minutes_snapshot"
                                ),
                                rs.getBigDecimal(
                                        "price_snapshot"
                                ),
                                rs.getString(
                                        "status"
                                ),
                                rs.getLong(
                                        "schedule_revision"
                                )
                        ),
                        fixture.tenantId(),
                        bookingId
                );

        assertThat(persisted).isNotNull();

        return persisted;
    }

    private record PersistedBooking(
            Instant start,
            Instant end,
            Instant occupiedStart,
            Instant occupiedEnd,
            int duration,
            int bufferBefore,
            int bufferAfter,
            BigDecimal price,
            String status,
            long scheduleRevision
    ) {
    }
}
