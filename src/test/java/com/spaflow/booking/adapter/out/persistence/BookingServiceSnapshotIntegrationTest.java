package com.spaflow.booking.adapter.out.persistence;

import com.spaflow.booking.application.port.out.BookingRepositoryPort;
import com.spaflow.booking.application.port.out.ServiceSnapshot;
import com.spaflow.booking.support.PublicBookingIntegrationTestSupport;
import com.spaflow.professional.application.usecase.ProfessionalApplicationService;
import com.spaflow.professional.domain.model.ProfessionalStatus;
import com.spaflow.service.application.port.in.ManageServiceCatalogUseCase;
import com.spaflow.service.domain.model.ServiceStatus;
import com.spaflow.service.domain.model.SpaService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class BookingServiceSnapshotIntegrationTest extends PublicBookingIntegrationTestSupport {

    @Autowired
    private BookingRepositoryPort bookings;

    @Autowired
    private ManageServiceCatalogUseCase catalog;

    @Autowired
    private ProfessionalApplicationService professionals;

    // =========================================================
    // SNAPSHOT PADRÃO
    // =========================================================

    @Test
    void shouldRestoreDefaultServiceSnapshot() {

        Fixture fixture = createFixture();

        ServiceSnapshot snapshot = findSnapshot(fixture);

        assertThat(snapshot.serviceId())
                .isEqualTo(fixture.serviceId());

        assertThat(snapshot.name())
                .isEqualTo("Massagem Relaxante");

        assertThat(snapshot.durationMinutes())
                .isEqualTo(60);

        assertThat(snapshot.bufferBeforeMinutes())
                .isZero();

        assertThat(snapshot.bufferAfterMinutes())
                .isZero();

        assertThat(snapshot.price())
                .isEqualByComparingTo("150.00");
    }

    @Test
    void shouldRestoreConfiguredServiceBuffers() {

        Fixture fixture = createFixture();

        configureBuffers(fixture, 10, 15);

        ServiceSnapshot snapshot = findSnapshot(fixture);

        assertThat(snapshot.durationMinutes())
                .isEqualTo(60);

        assertThat(snapshot.bufferBeforeMinutes())
                .isEqualTo(10);

        assertThat(snapshot.bufferAfterMinutes())
                .isEqualTo(15);

        assertThat(snapshot.price())
                .isEqualByComparingTo("150.00");

        assertThat(totalOccupiedMinutes(snapshot))
                .isEqualTo(85);
    }

    // =========================================================
    // PERSONALIZAÇÃO DO PROFISSIONAL
    // =========================================================

    @Test
    void shouldInheritBuffersWithCustomDurationAndPrice() {

        Fixture fixture = createFixture();

        configureBuffers(fixture, 10, 15);

        configureProfessionalService(
                fixture,
                new BigDecimal("220.00"),
                75
        );

        ServiceSnapshot snapshot = findSnapshot(fixture);

        assertThat(snapshot.durationMinutes())
                .isEqualTo(75);

        assertThat(snapshot.price())
                .isEqualByComparingTo("220.00");

        assertThat(snapshot.bufferBeforeMinutes())
                .isEqualTo(10);

        assertThat(snapshot.bufferAfterMinutes())
                .isEqualTo(15);

        assertThat(totalOccupiedMinutes(snapshot))
                .isEqualTo(100);
    }

    @Test
    void shouldUseDefaultPriceWhenOnlyDurationIsCustomized() {

        Fixture fixture = createFixture();

        configureBuffers(fixture, 10, 15);

        configureProfessionalService(
                fixture,
                null,
                90
        );

        ServiceSnapshot snapshot = findSnapshot(fixture);

        assertThat(snapshot.durationMinutes())
                .isEqualTo(90);

        assertThat(snapshot.price())
                .isEqualByComparingTo("150.00");

        assertThat(snapshot.bufferBeforeMinutes())
                .isEqualTo(10);

        assertThat(snapshot.bufferAfterMinutes())
                .isEqualTo(15);

        assertThat(totalOccupiedMinutes(snapshot))
                .isEqualTo(115);
    }

    @Test
    void shouldUseDefaultDurationWhenOnlyPriceIsCustomized() {

        Fixture fixture = createFixture();

        configureBuffers(fixture, 10, 15);

        configureProfessionalService(
                fixture,
                new BigDecimal("220.00"),
                null
        );

        ServiceSnapshot snapshot = findSnapshot(fixture);

        assertThat(snapshot.durationMinutes())
                .isEqualTo(60);

        assertThat(snapshot.price())
                .isEqualByComparingTo("220.00");

        assertThat(snapshot.bufferBeforeMinutes())
                .isEqualTo(10);

        assertThat(snapshot.bufferAfterMinutes())
                .isEqualTo(15);

        assertThat(totalOccupiedMinutes(snapshot))
                .isEqualTo(85);
    }

    @Test
    void shouldPreserveExplicitZeroCustomPrice() {

        Fixture fixture = createFixture();

        configureBuffers(fixture, 10, 15);

        configureProfessionalService(
                fixture,
                new BigDecimal("0.00"),
                null
        );

        ServiceSnapshot snapshot = findSnapshot(fixture);

        assertThat(snapshot.price())
                .isEqualByComparingTo("0.00");

        assertThat(snapshot.durationMinutes())
                .isEqualTo(60);

        assertThat(snapshot.bufferBeforeMinutes())
                .isEqualTo(10);

        assertThat(snapshot.bufferAfterMinutes())
                .isEqualTo(15);
    }

    // =========================================================
    // ALTERAÇÕES NO CATÁLOGO
    // =========================================================

    @Test
    void shouldRestoreLatestCatalogBuffersForNewSnapshot() {

        Fixture fixture = createFixture();

        configureBuffers(fixture, 10, 15);

        ServiceSnapshot original = findSnapshot(fixture);

        configureBuffers(fixture, 20, 30);

        ServiceSnapshot updated = findSnapshot(fixture);

        assertThat(original.bufferBeforeMinutes())
                .isEqualTo(10);

        assertThat(original.bufferAfterMinutes())
                .isEqualTo(15);

        assertThat(updated.bufferBeforeMinutes())
                .isEqualTo(20);

        assertThat(updated.bufferAfterMinutes())
                .isEqualTo(30);

        assertThat(totalOccupiedMinutes(updated))
                .isEqualTo(110);
    }

    // =========================================================
    // ISOLAMENTO MULTI-TENANT
    // =========================================================

    @Test
    void shouldNotRestoreSnapshotFromAnotherTenant() {

        Fixture tenantA = createFixture();
        Fixture tenantB = createFixture();

        configureBuffers(tenantA, 10, 15);

        assertThat(bookings.findServiceSnapshot(
                tenantB.tenantId(),
                tenantA.professionalId(),
                tenantA.serviceId()
        )).isEmpty();

        assertThat(bookings.findServiceSnapshot(
                tenantA.tenantId(),
                tenantB.professionalId(),
                tenantA.serviceId()
        )).isEmpty();

        assertThat(bookings.findServiceSnapshot(
                tenantA.tenantId(),
                tenantA.professionalId(),
                tenantB.serviceId()
        )).isEmpty();

        assertThat(bookings.findServiceSnapshot(
                tenantA.tenantId(),
                tenantA.professionalId(),
                tenantA.serviceId()
        )).isPresent();
    }

    // =========================================================
    // STATUS E ASSOCIAÇÕES
    // =========================================================

    @Test
    void shouldNotRestoreSnapshotForInactiveService() {

        Fixture fixture = createFixture();

        configureBuffers(fixture, 10, 15);

        assertThat(findSnapshot(fixture))
                .isNotNull();

        catalog.changeStatus(
                fixture.tenantId(),
                fixture.serviceId(),
                ServiceStatus.INACTIVE
        );

        assertThat(bookings.findServiceSnapshot(
                fixture.tenantId(),
                fixture.professionalId(),
                fixture.serviceId()
        )).isEmpty();
    }

    @Test
    void shouldNotRestoreSnapshotForInactiveProfessional() {

        Fixture fixture = createFixture();

        configureBuffers(fixture, 10, 15);

        assertThat(findSnapshot(fixture))
                .isNotNull();

        professionals.changeStatus(
                fixture.tenantId(),
                fixture.professionalId(),
                ProfessionalStatus.INACTIVE
        );

        assertThat(bookings.findServiceSnapshot(
                fixture.tenantId(),
                fixture.professionalId(),
                fixture.serviceId()
        )).isEmpty();
    }

    @Test
    void shouldNotRestoreSnapshotWithoutAssociation() {

        Fixture fixture = createFixture();

        configureBuffers(fixture, 10, 15);

        assertThat(findSnapshot(fixture))
                .isNotNull();

        professionals.removeService(
                fixture.tenantId(),
                fixture.professionalId(),
                fixture.serviceId()
        );

        assertThat(bookings.findServiceSnapshot(
                fixture.tenantId(),
                fixture.professionalId(),
                fixture.serviceId()
        )).isEmpty();
    }

    @Test
    void shouldNotRestoreNonexistentService() {

        Fixture fixture = createFixture();

        assertThat(bookings.findServiceSnapshot(
                fixture.tenantId(),
                fixture.professionalId(),
                UUID.randomUUID()
        )).isEmpty();
    }

    // =========================================================
    // MÉTODOS AUXILIARES
    // =========================================================

    private ServiceSnapshot findSnapshot(
            Fixture fixture
    ) {

        return bookings.findServiceSnapshot(
                fixture.tenantId(),
                fixture.professionalId(),
                fixture.serviceId()
        ).orElseThrow();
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

    private void configureProfessionalService(
            Fixture fixture,
            BigDecimal customPrice,
            Integer customDuration
    ) {

        // A fixture já cria uma associação padrão.
        // Removemos antes de cadastrar a personalização.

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

    private int totalOccupiedMinutes(
            ServiceSnapshot snapshot
    ) {

        return snapshot.durationMinutes()
                + snapshot.bufferBeforeMinutes()
                + snapshot.bufferAfterMinutes();
    }
}
