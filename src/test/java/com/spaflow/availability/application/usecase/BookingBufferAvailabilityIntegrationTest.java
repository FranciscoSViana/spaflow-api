package com.spaflow.availability.application.usecase;

import com.spaflow.availability.domain.model.AvailableSlot;
import com.spaflow.booking.support.PublicBookingIntegrationTestSupport;
import com.spaflow.professional.application.usecase.ProfessionalApplicationService;
import com.spaflow.service.application.port.in.ManageServiceCatalogUseCase;
import com.spaflow.service.domain.model.SpaService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class BookingBufferAvailabilityIntegrationTest extends PublicBookingIntegrationTestSupport {

    @Autowired
    private PublicAvailabilityApplicationService publicAvailability;

    @Autowired
    private AvailabilityApplicationService availability;

    @Autowired
    private ManageServiceCatalogUseCase catalog;

    @Autowired
    private ProfessionalApplicationService professionals;

    // =========================================================
    // DISPONIBILIDADE E CONFIGURAÇÃO DO CATÁLOGO
    // =========================================================

    @Test
    void shouldReturnNormalAvailabilityWithoutBuffers() {

        Fixture fixture = createFixture();

        List<AvailableSlot> slots = findSlots(fixture);

        assertThat(slots).isNotEmpty();

        assertThat(startTimes(slots))
                .contains(
                        LocalTime.of(8, 0),
                        LocalTime.of(14, 0),
                        LocalTime.of(19, 0)
                );

        assertThat(slots.getFirst().start().toLocalTime())
                .isEqualTo(LocalTime.of(8, 0));

        assertThat(slots.getLast().end().toLocalTime())
                .isEqualTo(LocalTime.of(20, 0));
    }

    @Test
    void shouldApplyBufferBeforeFromServiceCatalog() {

        Fixture fixture = createFixture();

        configureBuffers(fixture, 10, 0);

        List<AvailableSlot> slots = findSlots(fixture);

        assertThat(slots).isNotEmpty();

        assertThat(startTimes(slots))
                .doesNotContain(LocalTime.of(8, 0))
                .contains(LocalTime.of(8, 15));

        assertThat(slots.getFirst().start().toLocalTime())
                .isEqualTo(LocalTime.of(8, 15));
    }

    @Test
    void shouldApplyBufferAfterFromServiceCatalog() {

        Fixture fixture = createFixture();

        configureBuffers(fixture, 0, 15);

        List<AvailableSlot> slots = findSlots(fixture);

        assertThat(slots).isNotEmpty();

        assertThat(startTimes(slots))
                .doesNotContain(LocalTime.of(19, 0))
                .contains(LocalTime.of(18, 45));

        assertThat(slots.getLast().end().toLocalTime())
                .isEqualTo(LocalTime.of(19, 45));
    }

    @Test
    void shouldRespectBothBuffersAndServiceStartGrid() {

        Fixture fixture = createFixture();

        configureBuffers(fixture, 10, 15);

        List<AvailableSlot> slots = findSlots(fixture);

        assertThat(slots).isNotEmpty();

        assertThat(slots.getFirst().start().toLocalTime())
                .isEqualTo(LocalTime.of(8, 15));

        assertThat(slots.getLast().start().toLocalTime())
                .isEqualTo(LocalTime.of(18, 45));

        assertThat(slots).allSatisfy(slot -> {

            assertThat(slot.start().getMinute() % 15)
                    .isZero();

            assertThat(
                    slot.start()
                            .minusMinutes(10)
                            .toLocalTime()
            ).isAfterOrEqualTo(LocalTime.of(8, 0));

            assertThat(
                    slot.end()
                            .plusMinutes(15)
                            .toLocalTime()
            ).isBeforeOrEqualTo(LocalTime.of(20, 0));

            assertThat(slot.end().toInstant())
                    .isEqualTo(
                            slot.start()
                                    .toInstant()
                                    .plusSeconds(60 * 60L)
                    );
        });
    }

    // =========================================================
    // BLOQUEIOS NOS BUFFERS
    // =========================================================

    @Test
    void shouldRejectSlotWhenBlockOverlapsOnlyBufferBefore() {

        Fixture fixture = createFixture();

        configureBuffers(fixture, 10, 15);

        addBlock(
                fixture,
                fixture.start().minusSeconds(10 * 60L),
                fixture.start()
        );

        assertThat(startTimes(findSlots(fixture)))
                .doesNotContain(LocalTime.of(14, 0))
                .contains(LocalTime.of(14, 15));
    }

    @Test
    void shouldRejectSlotWhenBlockOverlapsOnlyBufferAfter() {

        Fixture fixture = createFixture();

        configureBuffers(fixture, 10, 15);

        Instant serviceEnd = fixture.start()
                .plusSeconds(60 * 60L);

        addBlock(
                fixture,
                serviceEnd,
                serviceEnd.plusSeconds(15 * 60L)
        );

        assertThat(startTimes(findSlots(fixture)))
                .doesNotContain(LocalTime.of(14, 0))
                .contains(LocalTime.of(13, 45));
    }

    @Test
    void shouldAllowBlockEndingExactlyAtOccupiedStart() {

        Fixture fixture = createFixture();

        configureBuffers(fixture, 10, 15);

        Instant occupiedStart = fixture.start()
                .minusSeconds(10 * 60L);

        addBlock(
                fixture,
                occupiedStart.minusSeconds(30 * 60L),
                occupiedStart
        );

        assertThat(startTimes(findSlots(fixture)))
                .contains(LocalTime.of(14, 0));
    }

    @Test
    void shouldAllowBlockStartingExactlyAtOccupiedEnd() {

        Fixture fixture = createFixture();

        configureBuffers(fixture, 10, 15);

        Instant occupiedEnd = fixture.start()
                .plusSeconds(75 * 60L);

        addBlock(
                fixture,
                occupiedEnd,
                occupiedEnd.plusSeconds(30 * 60L)
        );

        assertThat(startTimes(findSlots(fixture)))
                .contains(LocalTime.of(14, 0));
    }

    // =========================================================
    // AGENDAMENTOS REAIS
    // =========================================================

    @Test
    void shouldRejectSlotsConflictingOnlyWithExistingBookingBuffers()
            throws Exception {

        Fixture fixture = createFixture();

        configureBuffers(fixture, 10, 15);

        // Atendimento: 14:00 - 15:00
        // Ocupação:    13:50 - 15:15
        createPublicBooking(fixture);

        List<LocalTime> starts = startTimes(
                findSlots(fixture)
        );

        assertThat(starts)
                .doesNotContain(
                        LocalTime.of(13, 0),
                        LocalTime.of(14, 0),
                        LocalTime.of(15, 0),
                        LocalTime.of(15, 15)
                )
                .contains(
                        LocalTime.of(12, 30),
                        LocalTime.of(15, 30)
                );
    }

    @Test
    void shouldAllowAdjacentBookingOccupiedIntervals()
            throws Exception {

        Fixture fixture = createFixture();

        configureBuffers(fixture, 15, 15);

        // Atendimento: 14:00 - 15:00
        // Ocupação:    13:45 - 15:15
        createPublicBooking(fixture);

        List<LocalTime> starts = startTimes(
                findSlots(fixture)
        );

        assertThat(starts)
                .contains(
                        LocalTime.of(12, 30),
                        LocalTime.of(15, 30)
                )
                .doesNotContain(
                        LocalTime.of(12, 45),
                        LocalTime.of(15, 15)
                );
    }

    // =========================================================
    // PERSONALIZAÇÃO DO PROFISSIONAL
    // =========================================================

    @Test
    void shouldCombineCustomProfessionalDurationWithServiceBuffers() {

        Fixture fixture = createFixture();

        configureBuffers(fixture, 10, 15);

        professionals.removeService(
                fixture.tenantId(),
                fixture.professionalId(),
                fixture.serviceId()
        );

        professionals.assignService(
                fixture.tenantId(),
                fixture.professionalId(),
                fixture.serviceId(),
                null,
                90
        );

        List<AvailableSlot> slots = findSlots(fixture);

        assertThat(slots).isNotEmpty();

        assertThat(slots.getFirst().start().toLocalTime())
                .isEqualTo(LocalTime.of(8, 15));

        assertThat(slots.getLast().start().toLocalTime())
                .isEqualTo(LocalTime.of(18, 15));

        assertThat(slots).allSatisfy(slot -> {

            assertThat(slot.end().toInstant())
                    .isEqualTo(
                            slot.start()
                                    .toInstant()
                                    .plusSeconds(90 * 60L)
                    );
        });
    }

    // =========================================================
    // ISOLAMENTO MULTI-TENANT
    // =========================================================

    @Test
    void shouldNotApplyBuffersFromAnotherTenant() {

        Fixture tenantA = createFixture();

        Fixture tenantB = createFixture();

        configureBuffers(tenantA, 10, 15);

        List<LocalTime> startsA = startTimes(
                findSlots(tenantA)
        );

        List<LocalTime> startsB = startTimes(
                findSlots(tenantB)
        );

        assertThat(startsA)
                .doesNotContain(
                        LocalTime.of(8, 0),
                        LocalTime.of(19, 0)
                );

        assertThat(startsB)
                .contains(
                        LocalTime.of(8, 0),
                        LocalTime.of(19, 0)
                );
    }

    // =========================================================
    // MÉTODOS AUXILIARES
    // =========================================================

    private List<AvailableSlot> findSlots(
            Fixture fixture
    ) {

        LocalDate date = fixture.start()
                .atZone(ZONE)
                .toLocalDate();

        return publicAvailability.execute(
                fixture.slug(),
                fixture.serviceId(),
                fixture.professionalId(),
                date
        );
    }

    private List<LocalTime> startTimes(
            List<AvailableSlot> slots
    ) {

        return slots.stream()
                .map(slot -> slot.start().toLocalTime())
                .toList();
    }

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
                "Bloqueio para teste de integração dos buffers"
        );
    }
}
