package com.spaflow.booking.application.usecase;

import com.spaflow.booking.support.OrderedScheduleConcurrencyTestSupport;
import com.spaflow.booking.support.PublicBookingIntegrationTestSupport;
import com.spaflow.professional.application.port.in.ManageProfessionalsUseCase;
import com.spaflow.professional.domain.model.Professional;
import com.spaflow.professional.domain.model.ProfessionalStatus;
import com.spaflow.service.application.port.in.ManageServiceCatalogUseCase;
import com.spaflow.service.domain.model.ServiceStatus;
import com.spaflow.service.domain.model.SpaService;
import com.spaflow.shared.application.port.out.ScheduleLockPort;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.util.concurrent.Callable;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;

class CatalogVisibilityConcurrencyIntegrationTest
        extends PublicBookingIntegrationTestSupport {

    @Autowired
    private ManageProfessionalsUseCase professionals;

    @Autowired
    private ManageServiceCatalogUseCase catalog;

    @Autowired
    private ScheduleLockPort scheduleLock;

    // =========================================================
    // CON-01
    // DESPUBLICAÇÃO ANTES DA ATUALIZAÇÃO CADASTRAL
    // =========================================================

    @Test
    void professionalUnpublicationBeforeProfileUpdateMustBePreserved()
            throws Exception {

        Fixture fixture = createFixture();

        Professional original = professionals.get(
                fixture.tenantId(),
                fixture.professionalId()
        );

        assertTrue(original.publicVisible());

        var result = executeOrdered(
                fixture,

                () -> professionals.changeVisibility(
                        fixture.tenantId(),
                        fixture.professionalId(),
                        false
                ),

                () -> updateProfessional(fixture, original)
        );

        assertFalse(result.first().publicVisible());
        assertFalse(result.second().publicVisible());

        assertUpdatedProfessional(fixture);
    }

    // =========================================================
    // CON-02
    // ATUALIZAÇÃO CADASTRAL ANTES DA DESPUBLICAÇÃO
    // =========================================================

    @Test
    void professionalProfileUpdateBeforeUnpublicationMustBePreserved()
            throws Exception {

        Fixture fixture = createFixture();

        Professional original = professionals.get(
                fixture.tenantId(),
                fixture.professionalId()
        );

        assertTrue(original.publicVisible());

        var result = executeOrdered(
                fixture,

                () -> updateProfessional(fixture, original),

                () -> professionals.changeVisibility(
                        fixture.tenantId(),
                        fixture.professionalId(),
                        false
                )
        );

        assertTrue(result.first().publicVisible());

        assertFalse(result.second().publicVisible());

        assertEquals(
                "Profissional Atualizada",
                result.second().fullName()
        );

        assertUpdatedProfessional(fixture);
    }

    // =========================================================
    // CON-03
    // DESPUBLICAÇÃO DO SERVIÇO ANTES DA ATUALIZAÇÃO
    // =========================================================

    @Test
    void serviceUnpublicationBeforeCommercialUpdateMustBePreserved()
            throws Exception {

        Fixture fixture = createFixture();

        SpaService original = catalog.getService(
                fixture.tenantId(),
                fixture.serviceId()
        );

        assertTrue(original.publicVisible());

        var result = executeOrdered(
                fixture,

                () -> catalog.changeVisibility(
                        fixture.tenantId(),
                        fixture.serviceId(),
                        false
                ),

                () -> updateService(fixture, original)
        );

        assertFalse(result.first().publicVisible());

        assertFalse(result.second().publicVisible());

        assertUpdatedService(fixture);
    }

    // =========================================================
    // CON-04
    // ATUALIZAÇÃO DO SERVIÇO ANTES DA DESPUBLICAÇÃO
    // =========================================================

    @Test
    void serviceCommercialUpdateBeforeUnpublicationMustBePreserved()
            throws Exception {

        Fixture fixture = createFixture();

        SpaService original = catalog.getService(
                fixture.tenantId(),
                fixture.serviceId()
        );

        assertTrue(original.publicVisible());

        var result = executeOrdered(
                fixture,

                () -> updateService(fixture, original),

                () -> catalog.changeVisibility(
                        fixture.tenantId(),
                        fixture.serviceId(),
                        false
                )
        );

        assertTrue(result.first().publicVisible());

        assertFalse(result.second().publicVisible());

        assertEquals(
                "Massagem Atualizada",
                result.second().name()
        );

        assertUpdatedService(fixture);
    }

    // =========================================================
    // CON-05
    // DESPUBLICAÇÃO E DESATIVAÇÃO DA PROFISSIONAL
    // =========================================================

    @Test
    void professionalUnpublicationAndDeactivationMustBothBePreserved()
            throws Exception {

        Fixture fixture = createFixture();

        var result = executeOrdered(
                fixture,

                () -> professionals.changeVisibility(
                        fixture.tenantId(),
                        fixture.professionalId(),
                        false
                ),

                () -> professionals.changeStatus(
                        fixture.tenantId(),
                        fixture.professionalId(),
                        ProfessionalStatus.INACTIVE
                )
        );

        assertFalse(result.first().publicVisible());

        assertEquals(
                ProfessionalStatus.INACTIVE,
                result.second().status()
        );

        Professional persisted = professionals.get(
                fixture.tenantId(),
                fixture.professionalId()
        );

        assertAll(
                () -> assertFalse(
                        persisted.publicVisible()
                ),
                () -> assertFalse(
                        persisted.isPubliclyAvailable()
                ),
                () -> assertFalse(
                        persisted.canReceiveAppointments()
                ),
                () -> assertEquals(
                        ProfessionalStatus.INACTIVE,
                        persisted.status()
                )
        );

        assertFalse(readProfessionalVisibility(fixture));
    }

    // =========================================================
    // CON-06
    // DESPUBLICAÇÃO E DESATIVAÇÃO DO SERVIÇO
    // =========================================================

    @Test
    void serviceUnpublicationAndDeactivationMustBothBePreserved()
            throws Exception {

        Fixture fixture = createFixture();

        var result = executeOrdered(
                fixture,

                () -> catalog.changeVisibility(
                        fixture.tenantId(),
                        fixture.serviceId(),
                        false
                ),

                () -> catalog.changeStatus(
                        fixture.tenantId(),
                        fixture.serviceId(),
                        ServiceStatus.INACTIVE
                )
        );

        assertFalse(result.first().publicVisible());

        assertEquals(
                ServiceStatus.INACTIVE,
                result.second().status()
        );

        SpaService persisted = catalog.getService(
                fixture.tenantId(),
                fixture.serviceId()
        );

        assertAll(
                () -> assertFalse(
                        persisted.publicVisible()
                ),
                () -> assertFalse(
                        persisted.isPubliclyAvailable()
                ),
                () -> assertEquals(
                        ServiceStatus.INACTIVE,
                        persisted.status()
                )
        );

        assertFalse(readServiceVisibility(fixture));
    }

    // =========================================================
    // EXECUÇÃO CONCORRENTE ORDENADA
    // =========================================================

    private <A, B>
    OrderedScheduleConcurrencyTestSupport.ConcurrentResult<A, B>
    executeOrdered(
            Fixture fixture,
            Supplier<A> firstOperation,
            Callable<B> secondOperation
    ) throws Exception {

        return OrderedScheduleConcurrencyTestSupport.execute(
                fixture.tenantId(),
                scheduleLock,
                transactionManager,
                jdbc,
                firstOperation,
                secondOperation
        );
    }

    // =========================================================
    // ATUALIZAÇÕES CADASTRAIS
    // =========================================================

    private Professional updateProfessional(
            Fixture fixture,
            Professional original
    ) {

        return professionals.update(
                fixture.tenantId(),
                fixture.professionalId(),
                "Profissional Atualizada",
                original.email(),
                original.phone(),
                "Biografia atualizada"
        );
    }

    private SpaService updateService(
            Fixture fixture,
            SpaService original
    ) {

        return catalog.updateService(
                fixture.tenantId(),
                fixture.serviceId(),
                original.categoryId(),
                "Massagem Atualizada",
                "Descrição atualizada",
                90,
                15,
                20,
                new BigDecimal("250.00")
        );
    }

    // =========================================================
    // VALIDAÇÕES DO ESTADO FINAL
    // =========================================================

    private void assertUpdatedProfessional(
            Fixture fixture
    ) {

        Professional persisted = professionals.get(
                fixture.tenantId(),
                fixture.professionalId()
        );

        assertAll(
                () -> assertEquals(
                        fixture.professionalId(),
                        persisted.id()
                ),
                () -> assertEquals(
                        fixture.tenantId(),
                        persisted.tenantId()
                ),
                () -> assertEquals(
                        "Profissional Atualizada",
                        persisted.fullName()
                ),
                () -> assertEquals(
                        "Biografia atualizada",
                        persisted.biography()
                ),
                () -> assertEquals(
                        ProfessionalStatus.ACTIVE,
                        persisted.status()
                ),
                () -> assertFalse(
                        persisted.publicVisible()
                ),
                () -> assertFalse(
                        persisted.isPubliclyAvailable()
                ),
                () -> assertTrue(
                        persisted.canReceiveAppointments()
                )
        );

        assertFalse(readProfessionalVisibility(fixture));
    }

    private void assertUpdatedService(
            Fixture fixture
    ) {

        SpaService persisted = catalog.getService(
                fixture.tenantId(),
                fixture.serviceId()
        );

        assertAll(
                () -> assertEquals(
                        fixture.serviceId(),
                        persisted.id()
                ),
                () -> assertEquals(
                        fixture.tenantId(),
                        persisted.tenantId()
                ),
                () -> assertEquals(
                        "Massagem Atualizada",
                        persisted.name()
                ),
                () -> assertEquals(
                        "Descrição atualizada",
                        persisted.description()
                ),
                () -> assertEquals(
                        90,
                        persisted.durationMinutes()
                ),
                () -> assertEquals(
                        15,
                        persisted.bufferBeforeMinutes()
                ),
                () -> assertEquals(
                        20,
                        persisted.bufferAfterMinutes()
                ),
                () -> assertEquals(
                        125,
                        persisted.totalOccupiedMinutes()
                ),
                () -> assertEquals(
                        new BigDecimal("250.00"),
                        persisted.price()
                ),
                () -> assertEquals(
                        ServiceStatus.ACTIVE,
                        persisted.status()
                ),
                () -> assertFalse(
                        persisted.publicVisible()
                ),
                () -> assertFalse(
                        persisted.isPubliclyAvailable()
                )
        );

        assertFalse(readServiceVisibility(fixture));
    }

    // =========================================================
    // VERIFICAÇÃO DIRETA NO POSTGRESQL
    // =========================================================

    private boolean readProfessionalVisibility(
            Fixture fixture
    ) {

        Boolean visible = jdbc.queryForObject(
                """
                        SELECT public_visible
                        FROM professionals
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                Boolean.class,
                fixture.tenantId(),
                fixture.professionalId()
        );

        assertNotNull(visible);

        return visible;
    }

    private boolean readServiceVisibility(
            Fixture fixture
    ) {

        Boolean visible = jdbc.queryForObject(
                """
                        SELECT public_visible
                        FROM spa_services
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                Boolean.class,
                fixture.tenantId(),
                fixture.serviceId()
        );

        assertNotNull(visible);

        return visible;
    }
}
