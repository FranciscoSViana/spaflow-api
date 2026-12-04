package com.spaflow.booking.adapter.in.web;

import com.spaflow.availability.application.port.out.BookingOccupancyPort;
import com.spaflow.availability.application.usecase.FindAvailableSlotsUseCase;
import com.spaflow.booking.application.port.out.BookingRepositoryPort;
import com.spaflow.booking.application.usecase.ExpirePendingBookingsUseCase;
import com.spaflow.service.application.port.in.ManageServiceCatalogUseCase;
import com.spaflow.shared.support.CatalogVisibilityHttpIntegrationTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Time;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class BookingVisibilityPreservationIntegrationTest extends CatalogVisibilityHttpIntegrationTestSupport {

    private static final ZoneId OCCUPANCY_ZONE = ZoneId.of("America/Sao_Paulo");

    private static final String ORIGINAL_SERVICE_NAME = "Massagem Original";

    private static final String UPDATED_SERVICE_NAME = "Massagem Atualizada";

    private static final BigDecimal ORIGINAL_PRICE = new BigDecimal("150.00");

    private static final BigDecimal UPDATED_PRICE = new BigDecimal("250.00");

    private static final int ORIGINAL_DURATION = 60;

    private static final int ORIGINAL_BUFFER_BEFORE = 15;

    private static final int ORIGINAL_BUFFER_AFTER = 30;

    private static final int UPDATED_DURATION = 90;

    private static final int UPDATED_BUFFER_BEFORE = 5;

    private static final int UPDATED_BUFFER_AFTER = 10;

    @Autowired
    private BookingOccupancyPort occupancy;

    @Autowired
    private FindAvailableSlotsUseCase findAvailableSlots;

    @Autowired
    private BookingRepositoryPort bookings;

    @Autowired
    private ManageServiceCatalogUseCase catalog;

    @Autowired
    private ExpirePendingBookingsUseCase expirePendingBookings;

    private enum ExpirationCatalogMutation {

        SERVICE_UNPUBLICATION,

        PROFESSIONAL_UNPUBLICATION,

        BOTH_UNPUBLICATION,

        SERVICE_DEACTIVATION,

        PROFESSIONAL_DEACTIVATION,

        ASSOCIATION_REMOVAL
    }

    private enum IsolatedReleaseOperation {

        CANCEL_PENDING,

        CANCEL_CONFIRMED,

        EXPIRE_PENDING
    }

    private enum OperationalMutation {

        SERVICE_DEACTIVATION,

        PROFESSIONAL_DEACTIVATION,

        ASSOCIATION_REMOVAL
    }

    @BeforeEach
    void grantBookingPermissions() {

        // =====================================================
        // TENANT A — ADMINISTRADOR PRINCIPAL
        // =====================================================

        grantPermission(
                managerA,
                tenantA.tenantId(),
                "tenant.bookings.manage"
        );

        grantPermission(
                managerA,
                tenantA.tenantId(),
                "tenant.bookings.read"
        );

        grantPermission(
                managerA,
                tenantA.tenantId(),
                "tenant.bookings.create"
        );

        // =====================================================
        // TENANT B — ADMINISTRADOR DE CONTROLE
        // =====================================================

        grantPermission(
                managerB,
                tenantB.tenantId(),
                "tenant.bookings.manage"
        );
    }

    // INT-01
    @Test
    void unpublishedServiceMustPreservePendingBooking()
            throws Exception {

        assertBookingPreserved(false, true, false);
    }

    // INT-02
    @Test
    void unpublishedProfessionalMustPreservePendingBooking()
            throws Exception {

        assertBookingPreserved(false, false, true);
    }

    // INT-03
    @Test
    void unpublishedCatalogMustPreservePendingBooking()
            throws Exception {

        assertBookingPreserved(false, true, true);
    }

    // INT-04
    @Test
    void unpublishedServiceMustPreserveConfirmedBooking()
            throws Exception {

        assertBookingPreserved(true, true, false);
    }

    // INT-05
    @Test
    void unpublishedProfessionalMustPreserveConfirmedBooking()
            throws Exception {

        assertBookingPreserved(true, false, true);
    }

    // INT-06
    @Test
    void unpublishedCatalogMustPreserveConfirmedBooking()
            throws Exception {

        assertBookingPreserved(true, true, true);
    }

    // INT-07
    @Test
    void unpublicationMustPreserveCommercialSnapshots()
            throws Exception {

        UUID bookingId = createBooking(false);

        Map<String, Object> before = snapshot(bookingId);

        unpublishBoth();

        Map<String, Object> after = snapshot(bookingId);

        assertThat(after).isEqualTo(before);
    }

    // INT-08
    @Test
    void unpublicationMustPreserveBookingHistory()
            throws Exception {

        UUID bookingId = createBooking(true);

        List<Map<String, Object>> before =
                history(bookingId);

        assertThat(before).isNotEmpty();

        unpublishBoth();

        assertThat(history(bookingId))
                .isEqualTo(before);
    }

    // INT-09
    @Test
    void unpublicationMustNotChangeScheduleRevision()
            throws Exception {

        UUID bookingId = createBooking(true);

        Long before = scheduleRevision(bookingId);

        unpublishBoth();

        assertThat(scheduleRevision(bookingId))
                .isEqualTo(before);
    }

    // INT-10
    @Test
    void unpublicationMustPreservePhysicalOccupancy()
            throws Exception {

        UUID bookingId = createBooking(true);

        Map<String, Object> before =
                occupiedInterval(bookingId);

        unpublishBoth();

        assertThat(occupiedInterval(bookingId))
                .isEqualTo(before);

        assertThat(physicalOccupancyCount(bookingId))
                .isEqualTo(1L);
    }

    // INT-11
    @Test
    void unpublicationMustPreserveHoursAndAssociations()
            throws Exception {

        createBooking(true);

        List<Map<String, Object>> hoursBefore =
                weeklyHours();

        List<Map<String, Object>> associationsBefore =
                associations();

        assertThat(hoursBefore).isNotEmpty();
        assertThat(associationsBefore).isNotEmpty();

        unpublishBoth();

        assertThat(weeklyHours())
                .isEqualTo(hoursBefore);

        assertThat(associations())
                .isEqualTo(associationsBefore);
    }

    // INT-12
    @Test
    void unpublicationMustNotAffectAnotherTenant()
            throws Exception {

        UUID bookingA = createBooking(true);

        UUID bookingB = createPublicBooking(tenantB)
                .bookingId();

        Map<String, Object> beforeA =
                bookingRow(tenantA, bookingA);

        Map<String, Object> beforeB =
                bookingRow(tenantB, bookingB);

        unpublishBoth();

        assertThat(bookingRow(tenantA, bookingA))
                .isEqualTo(beforeA);

        assertThat(bookingRow(tenantB, bookingB))
                .isEqualTo(beforeB);

        assertThat(serviceVisible(tenantA)).isFalse();
        assertThat(professionalVisible(tenantA)).isFalse();

        assertThat(serviceVisible(tenantB)).isTrue();
        assertThat(professionalVisible(tenantB)).isTrue();
    }

    // OCU-01 a OCU-06
    @ParameterizedTest(
            name = "confirmed={0}, hideService={1}, hideProfessional={2}"
    )
    @CsvSource({
            "false, true, false",
            "false, false, true",
            "false, true, true",
            "true, true, false",
            "true, false, true",
            "true, true, true"
    })
    void catalogUnpublicationMustPreserveLogicalAndPhysicalOccupancy(
            boolean confirmed,
            boolean hideService,
            boolean hideProfessional
    ) throws Exception {

        UUID bookingId = createBooking(confirmed);

        Map<String, Object> bookingBefore =
                bookingRow(tenantA, bookingId);

        List<Map<String, Object>> historyBefore =
                history(bookingId);

        Instant from = tenantA.start()
                .minusSeconds(3600);

        Instant to = tenantA.start()
                .plusSeconds(7200);

        // =====================================================
        // 1. ESTADO ANTERIOR À DESPUBLICAÇÃO
        // =====================================================

        var logicalBefore =
                occupancy.findOccupiedIntervals(
                        tenantA.tenantId(),
                        tenantA.professionalId(),
                        from,
                        to
                );

        var physicalBefore =
                occupancy.findPhysicalOccupiedIntervals(
                        tenantA.tenantId(),
                        tenantA.professionalId(),
                        from,
                        to,
                        null
                );

        var slotsBefore =
                findAvailableSlots.execute(
                        tenantA.tenantId(),
                        tenantA.professionalId(),
                        tenantA.start()
                                .atZone(OCCUPANCY_ZONE)
                                .toLocalDate(),
                        60,
                        0,
                        0,
                        15
                );

        assertThat(logicalBefore).hasSize(1);

        assertThat(physicalBefore).hasSize(1);

        assertThat(slotsBefore).isNotEmpty();

        assertThat(slotsBefore)
                .noneMatch(slot ->
                        slot.start()
                                .toInstant()
                                .equals(tenantA.start())
                );

        // =====================================================
        // 2. DESPUBLICAÇÃO DO CATÁLOGO
        // =====================================================

        if (hideService) {
            unpublishService();
        }

        if (hideProfessional) {
            unpublishProfessional();
        }

        assertThat(serviceVisible(tenantA))
                .isEqualTo(!hideService);

        assertThat(professionalVisible(tenantA))
                .isEqualTo(!hideProfessional);

        // =====================================================
        // 3. OCUPAÇÃO LÓGICA
        // =====================================================

        var logicalAfter =
                occupancy.findOccupiedIntervals(
                        tenantA.tenantId(),
                        tenantA.professionalId(),
                        from,
                        to
                );

        assertThat(logicalAfter)
                .usingRecursiveComparison()
                .isEqualTo(logicalBefore);

        // =====================================================
        // 4. OCUPAÇÃO FÍSICA
        // =====================================================

        var physicalAfter =
                occupancy.findPhysicalOccupiedIntervals(
                        tenantA.tenantId(),
                        tenantA.professionalId(),
                        from,
                        to,
                        null
                );

        assertThat(physicalAfter)
                .usingRecursiveComparison()
                .isEqualTo(physicalBefore);

        // =====================================================
        // 5. DISPONIBILIDADE INTERNA
        // =====================================================

        var slotsAfter =
                findAvailableSlots.execute(
                        tenantA.tenantId(),
                        tenantA.professionalId(),
                        tenantA.start()
                                .atZone(OCCUPANCY_ZONE)
                                .toLocalDate(),
                        60,
                        0,
                        0,
                        15
                );

        assertThat(slotsAfter)
                .usingRecursiveComparison()
                .isEqualTo(slotsBefore);

        assertThat(slotsAfter)
                .noneMatch(slot ->
                        slot.start()
                                .toInstant()
                                .equals(tenantA.start())
                );

        // =====================================================
        // 6. PRESERVAÇÃO DOS DADOS PERSISTIDOS
        // =====================================================

        assertThat(bookingRow(tenantA, bookingId))
                .isEqualTo(bookingBefore);

        assertThat(history(bookingId))
                .isEqualTo(historyBefore);

        assertThat(physicalOccupancyCount(bookingId))
                .isEqualTo(1L);
    }

    // OCU-07 a OCU-12
    @ParameterizedTest(
            name = "confirmed={0}, mutation={1}"
    )
    @CsvSource({
            "false, SERVICE_DEACTIVATION",
            "false, PROFESSIONAL_DEACTIVATION",
            "false, ASSOCIATION_REMOVAL",
            "true, SERVICE_DEACTIVATION",
            "true, PROFESSIONAL_DEACTIVATION",
            "true, ASSOCIATION_REMOVAL"
    })
    void operationalEligibilityLossMustPreserveOccupancy(
            boolean confirmed,
            OperationalMutation mutation
    ) throws Exception {

        // =====================================================
        // 1. CRIAÇÃO DO AGENDAMENTO
        // =====================================================

        UUID bookingId = createBooking(confirmed);

        Map<String, Object> bookingBefore =
                bookingRow(tenantA, bookingId);

        var historyBefore = history(bookingId);

        var hoursBefore = weeklyHours();

        var associationsBefore = associations();

        boolean serviceVisibilityBefore =
                serviceVisible(tenantA);

        boolean professionalVisibilityBefore =
                professionalVisible(tenantA);

        assertThat(bookingBefore.get("status"))
                .isEqualTo(
                        confirmed
                                ? "CONFIRMED"
                                : "PENDING_CONFIRMATION"
                );

        assertThat(
                bookings.isOperationallyEligible(
                        tenantA.tenantId(),
                        tenantA.professionalId(),
                        tenantA.serviceId()
                )
        ).isTrue();

        assertThat(hoursBefore).isNotEmpty();

        assertThat(associationsBefore).isNotEmpty();

        // =====================================================
        // 2. CAPTURA DA OCUPAÇÃO ORIGINAL
        // =====================================================

        Instant from = tenantA.start()
                .minusSeconds(3600);

        Instant to = tenantA.start()
                .plusSeconds(7200);

        var date = tenantA.start()
                .atZone(OCCUPANCY_ZONE)
                .toLocalDate();

        var logicalBefore =
                occupancy.findOccupiedIntervals(
                        tenantA.tenantId(),
                        tenantA.professionalId(),
                        from,
                        to
                );

        var physicalBefore =
                occupancy.findPhysicalOccupiedIntervals(
                        tenantA.tenantId(),
                        tenantA.professionalId(),
                        from,
                        to,
                        null
                );

        var slotsBefore =
                findAvailableSlots.execute(
                        tenantA.tenantId(),
                        tenantA.professionalId(),
                        date,
                        60,
                        0,
                        0,
                        15
                );

        assertThat(logicalBefore).hasSize(1);

        assertThat(physicalBefore).hasSize(1);

        assertThat(slotsBefore).isNotEmpty();

        assertThat(slotsBefore)
                .noneMatch(slot ->
                        slot.start()
                                .toInstant()
                                .equals(tenantA.start())
                );

        // =====================================================
        // 3. ALTERAÇÃO OPERACIONAL
        // =====================================================

        applyOperationalMutation(mutation);

        assertThat(
                bookings.isOperationallyEligible(
                        tenantA.tenantId(),
                        tenantA.professionalId(),
                        tenantA.serviceId()
                )
        ).isFalse();

        // =====================================================
        // 4. PRESERVAÇÃO DA OCUPAÇÃO LÓGICA
        // =====================================================

        var logicalAfter =
                occupancy.findOccupiedIntervals(
                        tenantA.tenantId(),
                        tenantA.professionalId(),
                        from,
                        to
                );

        assertThat(logicalAfter)
                .hasSize(1)
                .usingRecursiveComparison()
                .isEqualTo(logicalBefore);

        // =====================================================
        // 5. PRESERVAÇÃO DA OCUPAÇÃO FÍSICA
        // =====================================================

        var physicalAfter =
                occupancy.findPhysicalOccupiedIntervals(
                        tenantA.tenantId(),
                        tenantA.professionalId(),
                        from,
                        to,
                        null
                );

        assertThat(physicalAfter)
                .hasSize(1)
                .usingRecursiveComparison()
                .isEqualTo(physicalBefore);

        // =====================================================
        // 6. PRESERVAÇÃO DA DISPONIBILIDADE INTERNA
        // =====================================================

        var slotsAfter =
                findAvailableSlots.execute(
                        tenantA.tenantId(),
                        tenantA.professionalId(),
                        date,
                        60,
                        0,
                        0,
                        15
                );

        assertThat(slotsAfter)
                .usingRecursiveComparison()
                .isEqualTo(slotsBefore);

        assertThat(slotsAfter)
                .noneMatch(slot ->
                        slot.start()
                                .toInstant()
                                .equals(tenantA.start())
                );

        // =====================================================
        // 7. PRESERVAÇÃO DO AGENDAMENTO
        // =====================================================

        assertThat(bookingRow(tenantA, bookingId))
                .isEqualTo(bookingBefore);

        assertThat(history(bookingId))
                .isEqualTo(historyBefore);

        assertThat(physicalOccupancyCount(bookingId))
                .isEqualTo(1L);

        // =====================================================
        // 8. PRESERVAÇÃO DO EXPEDIENTE
        // =====================================================

        assertThat(weeklyHours())
                .isEqualTo(hoursBefore);

        // =====================================================
        // 9. PRESERVAÇÃO DA VISIBILIDADE CONFIGURADA
        // =====================================================

        assertThat(serviceVisible(tenantA))
                .isEqualTo(serviceVisibilityBefore);

        assertThat(professionalVisible(tenantA))
                .isEqualTo(professionalVisibilityBefore);

        // =====================================================
        // 10. VALIDAÇÃO DAS ASSOCIAÇÕES
        // =====================================================

        if (mutation == OperationalMutation.ASSOCIATION_REMOVAL) {

            var expectedAssociations =
                    associationsBefore.stream()
                            .filter(association ->
                                    !(
                                            tenantA.professionalId()
                                                    .equals(
                                                            association.get(
                                                                    "professional_id"
                                                            )
                                                    )
                                                    &&
                                                    tenantA.serviceId()
                                                            .equals(
                                                                    association.get(
                                                                            "service_id"
                                                                    )
                                                            )
                                    )
                            )
                            .toList();

            assertThat(associations())
                    .isEqualTo(expectedAssociations);

        } else {

            assertThat(associations())
                    .isEqualTo(associationsBefore);
        }
    }

    @ParameterizedTest(
            name = "confirmed={0}, republishService={1}, republishProfessional={2}"
    )
    @CsvSource({
            "false, true, false",
            "false, false, true",
            "false, true, true",
            "true, true, false",
            "true, false, true",
            "true, true, true"
    })
    void republicationMustRestoreAvailabilityWithoutReleasingOccupancy(
            boolean confirmed,
            boolean changeService,
            boolean changeProfessional
    ) throws Exception {

        // 1. Criação da reserva

        UUID bookingId = createBooking(confirmed);

        var bookingBefore =
                bookingRow(tenantA, bookingId);

        var historyBefore =
                history(bookingId);

        var hoursBefore =
                weeklyHours();

        var associationsBefore =
                associations();

        String availabilityBefore =
                readPublicAvailability();

        Instant from = tenantA.start()
                .minusSeconds(3600);

        Instant to = tenantA.start()
                .plusSeconds(7200);

        var logicalBefore =
                occupancy.findOccupiedIntervals(
                        tenantA.tenantId(),
                        tenantA.professionalId(),
                        from,
                        to
                );

        var physicalBefore =
                occupancy.findPhysicalOccupiedIntervals(
                        tenantA.tenantId(),
                        tenantA.professionalId(),
                        from,
                        to,
                        null
                );

        assertThat(logicalBefore).hasSize(1);
        assertThat(physicalBefore).hasSize(1);

        // 2. Despublicação

        if (changeService) {
            unpublishService();
        }

        if (changeProfessional) {
            unpublishProfessional();
        }

        assertPublicAvailabilityUnavailable();

        assertThat(bookingRow(tenantA, bookingId))
                .isEqualTo(bookingBefore);

        assertThat(physicalOccupancyCount(bookingId))
                .isEqualTo(1L);

        // 3. Republicação

        if (changeService) {
            republishService();
        }

        if (changeProfessional) {
            republishProfessional();
        }

        // 4. Disponibilidade pública restaurada

        assertAvailabilityRestored(
                bookingId,
                availabilityBefore,
                bookingBefore,
                historyBefore
        );

        // 5. Ocupação lógica preservada

        var logicalAfter =
                occupancy.findOccupiedIntervals(
                        tenantA.tenantId(),
                        tenantA.professionalId(),
                        from,
                        to
                );

        assertThat(logicalAfter)
                .usingRecursiveComparison()
                .isEqualTo(logicalBefore);

        // 6. Ocupação física preservada

        var physicalAfter =
                occupancy.findPhysicalOccupiedIntervals(
                        tenantA.tenantId(),
                        tenantA.professionalId(),
                        from,
                        to,
                        null
                );

        assertThat(physicalAfter)
                .usingRecursiveComparison()
                .isEqualTo(physicalBefore);

        // 7. Expediente e associações preservados

        assertThat(weeklyHours())
                .isEqualTo(hoursBefore);

        assertThat(associations())
                .isEqualTo(associationsBefore);
    }

    @Test
    void republicationMustNotMakeInactiveServiceAvailable()
            throws Exception {

        UUID bookingId = createBooking(true);

        var bookingBefore =
                bookingRow(tenantA, bookingId);

        var historyBefore =
                history(bookingId);

        readPublicAvailability();

        unpublishService();

        deactivateService();

        republishService();

        assertThat(serviceVisible(tenantA))
                .isTrue();

        assertThat(
                bookings.isOperationallyEligible(
                        tenantA.tenantId(),
                        tenantA.professionalId(),
                        tenantA.serviceId()
                )
        ).isFalse();

        assertPublicAvailabilityUnavailable();

        assertThat(bookingRow(tenantA, bookingId))
                .isEqualTo(bookingBefore);

        assertThat(history(bookingId))
                .isEqualTo(historyBefore);

        assertThat(physicalOccupancyCount(bookingId))
                .isEqualTo(1L);
    }

    @Test
    void republicationMustNotMakeInactiveProfessionalAvailable()
            throws Exception {

        UUID bookingId = createBooking(true);

        var bookingBefore =
                bookingRow(tenantA, bookingId);

        var historyBefore =
                history(bookingId);

        readPublicAvailability();

        unpublishProfessional();

        deactivateProfessional();

        republishProfessional();

        assertThat(professionalVisible(tenantA))
                .isTrue();

        assertThat(
                bookings.isOperationallyEligible(
                        tenantA.tenantId(),
                        tenantA.professionalId(),
                        tenantA.serviceId()
                )
        ).isFalse();

        assertPublicAvailabilityUnavailable();

        assertThat(bookingRow(tenantA, bookingId))
                .isEqualTo(bookingBefore);

        assertThat(history(bookingId))
                .isEqualTo(historyBefore);

        assertThat(physicalOccupancyCount(bookingId))
                .isEqualTo(1L);
    }

    @Test
    void republicationMustNotMakeUnassociatedCatalogAvailable()
            throws Exception {

        UUID bookingId = createBooking(true);

        var bookingBefore =
                bookingRow(tenantA, bookingId);

        var historyBefore =
                history(bookingId);

        readPublicAvailability();

        unpublishService();

        unpublishProfessional();

        removeAssociation();

        republishService();

        republishProfessional();

        assertThat(serviceVisible(tenantA))
                .isTrue();

        assertThat(professionalVisible(tenantA))
                .isTrue();

        assertThat(
                bookings.isOperationallyEligible(
                        tenantA.tenantId(),
                        tenantA.professionalId(),
                        tenantA.serviceId()
                )
        ).isFalse();

        assertPublicAvailabilityUnavailable();

        assertThat(bookingRow(tenantA, bookingId))
                .isEqualTo(bookingBefore);

        assertThat(history(bookingId))
                .isEqualTo(historyBefore);

        assertThat(physicalOccupancyCount(bookingId))
                .isEqualTo(1L);
    }

    @Test
    void serviceReactivationMustRestoreAvailabilityWithoutReleasingOccupancy()
            throws Exception {

        UUID bookingId = createBooking(true);

        var bookingBefore =
                bookingRow(tenantA, bookingId);

        var historyBefore =
                history(bookingId);

        String availabilityBefore =
                readPublicAvailability();

        deactivateService();

        assertThat(serviceVisible(tenantA))
                .isTrue();

        assertThat(
                bookings.isOperationallyEligible(
                        tenantA.tenantId(),
                        tenantA.professionalId(),
                        tenantA.serviceId()
                )
        ).isFalse();

        assertPublicAvailabilityUnavailable();

        reactivateService();

        assertAvailabilityRestored(
                bookingId,
                availabilityBefore,
                bookingBefore,
                historyBefore
        );
    }

    @Test
    void professionalReactivationMustRestoreAvailabilityWithoutReleasingOccupancy()
            throws Exception {

        UUID bookingId = createBooking(true);

        var bookingBefore =
                bookingRow(tenantA, bookingId);

        var historyBefore =
                history(bookingId);

        String availabilityBefore =
                readPublicAvailability();

        deactivateProfessional();

        assertThat(professionalVisible(tenantA))
                .isTrue();

        assertThat(
                bookings.isOperationallyEligible(
                        tenantA.tenantId(),
                        tenantA.professionalId(),
                        tenantA.serviceId()
                )
        ).isFalse();

        assertPublicAvailabilityUnavailable();

        reactivateProfessional();

        assertAvailabilityRestored(
                bookingId,
                availabilityBefore,
                bookingBefore,
                historyBefore
        );
    }

    @Test
    void associationRestorationMustRestoreAvailabilityWithoutReleasingOccupancy()
            throws Exception {

        UUID bookingId = createBooking(true);

        var bookingBefore =
                bookingRow(tenantA, bookingId);

        var historyBefore =
                history(bookingId);

        var hoursBefore =
                weeklyHours();

        String availabilityBefore =
                readPublicAvailability();

        removeAssociation();

        assertThat(
                bookings.isOperationallyEligible(
                        tenantA.tenantId(),
                        tenantA.professionalId(),
                        tenantA.serviceId()
                )
        ).isFalse();

        assertPublicAvailabilityUnavailable();

        restoreAssociation();

        assertAvailabilityRestored(
                bookingId,
                availabilityBefore,
                bookingBefore,
                historyBefore
        );

        assertThat(weeklyHours())
                .isEqualTo(hoursBefore);
    }

    @ParameterizedTest(name = "Buffers preservados: confirmed={0}")
    @CsvSource({
            "false",
            "true"
    })
    void publicationChangesMustPreserveBookingWithBuffers(
            boolean confirmed
    ) throws Exception {

        configureOriginalCommercialConditions();

        UUID bookingId = createBooking(confirmed);

        assertOriginalCommercialSnapshot(bookingId);

        Map<String, Object> before =
                bookingRow(tenantA, bookingId);

        List<Map<String, Object>> historyBefore =
                history(bookingId);

        String availabilityBefore =
                readBufferedPublicAvailability();

        assertOriginalBufferedInterval(bookingId);

        assertAvailabilityRespectsOriginalOccupancy(
                availabilityBefore,
                ORIGINAL_DURATION,
                ORIGINAL_BUFFER_BEFORE,
                ORIGINAL_BUFFER_AFTER
        );

        // Despublicar serviço e profissional.
        unpublishBoth();

        assertThat(serviceVisible(tenantA))
                .isFalse();

        assertThat(professionalVisible(tenantA))
                .isFalse();

        assertPublicAvailabilityUnavailable();

        assertThat(bookingRow(tenantA, bookingId))
                .isEqualTo(before);

        assertThat(history(bookingId))
                .isEqualTo(historyBefore);

        assertOriginalBufferedInterval(bookingId);

        // Republicar serviço e profissional.
        republishService();

        republishProfessional();

        assertThat(serviceVisible(tenantA))
                .isTrue();

        assertThat(professionalVisible(tenantA))
                .isTrue();

        String availabilityAfter =
                readBufferedPublicAvailability();

        assertThat(mapper.readTree(availabilityAfter))
                .isEqualTo(
                        mapper.readTree(availabilityBefore)
                );

        assertThat(bookingRow(tenantA, bookingId))
                .isEqualTo(before);

        assertThat(history(bookingId))
                .isEqualTo(historyBefore);

        assertOriginalCommercialSnapshot(bookingId);

        assertOriginalBufferedInterval(bookingId);

        assertThat(physicalOccupancyCount(bookingId))
                .isEqualTo(1L);
    }

    @ParameterizedTest(name = "Snapshot preservado: confirmed={0}")
    @CsvSource({
            "false",
            "true"
    })
    void commercialUpdateMustPreserveExistingBufferedBooking(
            boolean confirmed
    ) throws Exception {

        configureOriginalCommercialConditions();

        UUID bookingId = createBooking(confirmed);

        assertOriginalCommercialSnapshot(bookingId);

        assertOriginalBufferedInterval(bookingId);

        Map<String, Object> before =
                bookingRow(tenantA, bookingId);

        List<Map<String, Object>> historyBefore =
                history(bookingId);

        unpublishBoth();

        configureUpdatedCommercialConditions();

        // A atualização comercial não deve republicar
        // automaticamente o serviço.
        assertThat(serviceVisible(tenantA))
                .isFalse();

        assertThat(professionalVisible(tenantA))
                .isFalse();

        var currentService = catalog.getService(
                tenantA.tenantId(),
                tenantA.serviceId()
        );

        assertThat(currentService.name())
                .isEqualTo(UPDATED_SERVICE_NAME);

        assertThat(currentService.durationMinutes())
                .isEqualTo(UPDATED_DURATION);

        assertThat(currentService.bufferBeforeMinutes())
                .isEqualTo(UPDATED_BUFFER_BEFORE);

        assertThat(currentService.bufferAfterMinutes())
                .isEqualTo(UPDATED_BUFFER_AFTER);

        assertThat(currentService.price())
                .isEqualByComparingTo(UPDATED_PRICE);

        // A reserva original deve permanecer intacta.
        assertThat(bookingRow(tenantA, bookingId))
                .isEqualTo(before);

        assertThat(history(bookingId))
                .isEqualTo(historyBefore);

        assertOriginalCommercialSnapshot(bookingId);

        assertOriginalBufferedInterval(bookingId);

        republishService();

        republishProfessional();

        assertThat(bookingRow(tenantA, bookingId))
                .isEqualTo(before);

        assertThat(history(bookingId))
                .isEqualTo(historyBefore);

        assertOriginalCommercialSnapshot(bookingId);

        assertOriginalBufferedInterval(bookingId);

        assertThat(physicalOccupancyCount(bookingId))
                .isEqualTo(1L);
    }

    @Test
    void republicationMustUseCurrentCommercialConditionsWithoutReleasingOriginalBuffers()
            throws Exception {

        configureOriginalCommercialConditions();

        UUID bookingId = createBooking(true);

        Map<String, Object> before =
                bookingRow(tenantA, bookingId);

        List<Map<String, Object>> historyBefore =
                history(bookingId);

        String originalAvailability =
                readBufferedPublicAvailability();

        assertAvailabilityRespectsOriginalOccupancy(
                originalAvailability,
                ORIGINAL_DURATION,
                ORIGINAL_BUFFER_BEFORE,
                ORIGINAL_BUFFER_AFTER
        );

        unpublishBoth();

        configureUpdatedCommercialConditions();

        republishService();

        republishProfessional();

        String updatedAvailability =
                readBufferedPublicAvailability();

        assertThat(mapper.readTree(updatedAvailability))
                .isNotEqualTo(
                        mapper.readTree(originalAvailability)
                );

        assertAvailabilityRespectsOriginalOccupancy(
                updatedAvailability,
                UPDATED_DURATION,
                UPDATED_BUFFER_BEFORE,
                UPDATED_BUFFER_AFTER
        );

        List<Instant> availableStarts =
                extractBufferedSlotStarts(updatedAvailability);

        Instant originalStart = tenantA.start();

        // 13h00: novo atendimento e buffer posterior
        // invadiriam a ocupação original.
        assertThat(availableStarts)
                .doesNotContain(
                        originalStart.minus(
                                60,
                                ChronoUnit.MINUTES
                        )
                );

        // 15h30: buffer anterior começaria às 15h25,
        // ainda dentro da ocupação original.
        assertThat(availableStarts)
                .doesNotContain(
                        originalStart.plus(
                                90,
                                ChronoUnit.MINUTES
                        )
                );

        // 15h45: preparação começa às 15h40.
        assertThat(availableStarts)
                .contains(
                        originalStart.plus(
                                105,
                                ChronoUnit.MINUTES
                        )
                );

        // 16h00: intervalo integralmente disponível.
        assertThat(availableStarts)
                .contains(
                        originalStart.plus(
                                120,
                                ChronoUnit.MINUTES
                        )
                );

        assertThat(bookingRow(tenantA, bookingId))
                .isEqualTo(before);

        assertThat(history(bookingId))
                .isEqualTo(historyBefore);

        assertOriginalCommercialSnapshot(bookingId);

        assertOriginalBufferedInterval(bookingId);
    }

    @Test
    void newBookingAfterRepublicationMustUseUpdatedCommercialSnapshot()
            throws Exception {

        configureOriginalCommercialConditions();

        UUID originalBookingId = createBooking(true);

        Map<String, Object> originalBefore =
                bookingRow(tenantA, originalBookingId);

        List<Map<String, Object>> originalHistory =
                history(originalBookingId);

        unpublishBoth();

        configureUpdatedCommercialConditions();

        republishService();

        republishProfessional();

        Instant newStart = tenantA.start()
                .plus(2, ChronoUnit.HOURS);

        assertThat(
                extractBufferedSlotStarts(
                        readBufferedPublicAvailability()
                )
        ).contains(newStart);

        // Reutiliza o tenant, serviço e profissional,
        // alterando somente o horário solicitado.
        Fixture newBookingFixture = new Fixture(
                tenantA.tenantId(),
                tenantA.slug(),
                tenantA.serviceId(),
                tenantA.professionalId(),
                newStart
        );

        UUID newBookingId =
                createPublicBooking(newBookingFixture)
                        .bookingId();

        assertThat(newBookingId)
                .isNotEqualTo(originalBookingId);

        var newBooking = bookings.findById(
                tenantA.tenantId(),
                newBookingId
        ).orElseThrow();

        assertThat(newBooking.status().name())
                .isEqualTo("PENDING_CONFIRMATION");

        assertThat(newBooking.serviceNameSnapshot())
                .isEqualTo(UPDATED_SERVICE_NAME);

        assertThat(newBooking.durationMinutesSnapshot())
                .isEqualTo(UPDATED_DURATION);

        assertThat(newBooking.bufferBeforeMinutesSnapshot())
                .isEqualTo(UPDATED_BUFFER_BEFORE);

        assertThat(newBooking.bufferAfterMinutesSnapshot())
                .isEqualTo(UPDATED_BUFFER_AFTER);

        assertThat(newBooking.priceSnapshot())
                .isEqualByComparingTo(UPDATED_PRICE);

        assertThat(newBooking.start())
                .isEqualTo(newStart);

        assertThat(newBooking.end())
                .isEqualTo(
                        newStart.plus(
                                UPDATED_DURATION,
                                ChronoUnit.MINUTES
                        )
                );

        assertThat(newBooking.occupiedStart())
                .isEqualTo(
                        newStart.minus(
                                UPDATED_BUFFER_BEFORE,
                                ChronoUnit.MINUTES
                        )
                );

        assertThat(newBooking.occupiedEnd())
                .isEqualTo(
                        newStart.plus(
                                UPDATED_DURATION
                                        + UPDATED_BUFFER_AFTER,
                                ChronoUnit.MINUTES
                        )
                );

        assertThat(newBooking.scheduleRevision())
                .isZero();

        // O agendamento original não pode sofrer alterações.
        assertThat(bookingRow(tenantA, originalBookingId))
                .isEqualTo(originalBefore);

        assertThat(history(originalBookingId))
                .isEqualTo(originalHistory);

        assertOriginalCommercialSnapshot(originalBookingId);

        assertOriginalBufferedInterval(originalBookingId);

        assertThat(physicalOccupancyCount(originalBookingId))
                .isEqualTo(1L);

        assertThat(physicalOccupancyCount(newBookingId))
                .isEqualTo(1L);

        assertThat(
                occupancy.findPhysicalOccupiedIntervals(
                        tenantA.tenantId(),
                        tenantA.professionalId(),
                        tenantA.start().minus(
                                2,
                                ChronoUnit.HOURS
                        ),
                        newStart.plus(
                                3,
                                ChronoUnit.HOURS
                        ),
                        null
                )
        ).hasSize(2);
    }

    // EXP-LIB-01 a EXP-LIB-06
    @ParameterizedTest(name = "expiration after {0}")
    @EnumSource(ExpirationCatalogMutation.class)
    void expirationMustReleaseOccupancyAfterCatalogMutation(
            ExpirationCatalogMutation mutation
    ) throws Exception {

        // 1. Criar agendamento pendente com buffers.

        configureOriginalCommercialConditions();

        UUID bookingId = createBooking(false);

        assertOriginalCommercialSnapshot(bookingId);

        assertOriginalBufferedInterval(bookingId);

        Map<String, Object> original =
                bookingRow(tenantA, bookingId);

        var originalHistory = history(bookingId);

        Instant from = tenantA.start()
                .minusSeconds(7200);

        Instant to = tenantA.start()
                .plusSeconds(10800);

        var originalLogicalOccupancy =
                occupancy.findOccupiedIntervals(
                        tenantA.tenantId(),
                        tenantA.professionalId(),
                        from,
                        to
                );

        var originalPhysicalOccupancy =
                occupancy.findPhysicalOccupiedIntervals(
                        tenantA.tenantId(),
                        tenantA.professionalId(),
                        from,
                        to,
                        null
                );

        assertThat(original.get("status"))
                .isEqualTo("PENDING_CONFIRMATION");

        assertThat(originalLogicalOccupancy)
                .hasSize(1);

        assertThat(originalPhysicalOccupancy)
                .hasSize(1);

        // 2. Alterar o catálogo.

        applyExpirationCatalogMutation(mutation);

        assertPublicAvailabilityUnavailable();

        // A alteração comercial não pode expirar
        // ou modificar automaticamente o agendamento.

        assertThat(bookingRow(tenantA, bookingId))
                .isEqualTo(original);

        assertThat(history(bookingId))
                .isEqualTo(originalHistory);

        assertThat(
                occupancy.findOccupiedIntervals(
                        tenantA.tenantId(),
                        tenantA.professionalId(),
                        from,
                        to
                )
        ).isEqualTo(originalLogicalOccupancy);

        assertThat(
                occupancy.findPhysicalOccupiedIntervals(
                        tenantA.tenantId(),
                        tenantA.professionalId(),
                        from,
                        to,
                        null
                )
        ).isEqualTo(originalPhysicalOccupancy);

        // 3. Simular o vencimento da reserva.
        // Somente no banco descartável de integração.

        makePendingBookingDueForExpiration(bookingId);

        Map<String, Object> beforeExpiration =
                bookingRow(tenantA, bookingId);

        var historyBeforeExpiration =
                history(bookingId);

        assertThat(beforeExpiration.get("status"))
                .isEqualTo("PENDING_CONFIRMATION");

        // A ocupação lógica já deve estar liberada.

        assertThat(
                occupancy.findOccupiedIntervals(
                        tenantA.tenantId(),
                        tenantA.professionalId(),
                        from,
                        to
                )
        ).isEmpty();

        // A ocupação física continua protegida
        // até a transição efetiva para EXPIRED.

        assertThat(
                occupancy.findPhysicalOccupiedIntervals(
                        tenantA.tenantId(),
                        tenantA.professionalId(),
                        from,
                        to,
                        null
                )
        ).isEqualTo(originalPhysicalOccupancy);

        // 4. Executar o caso de uso real de expiração.

        expirePendingBookings.execute(100);

        Map<String, Object> afterExpiration =
                bookingRow(tenantA, bookingId);

        assertThat(afterExpiration.get("status"))
                .isEqualTo("EXPIRED");

        // 5. Validar preservação dos dados.

        Map<String, Object> preservedBefore =
                new HashMap<>(beforeExpiration);

        Map<String, Object> preservedAfter =
                new HashMap<>(afterExpiration);

        preservedBefore.remove("status");
        preservedBefore.remove("updated_at");

        preservedAfter.remove("status");
        preservedAfter.remove("updated_at");

        assertThat(preservedAfter)
                .isEqualTo(preservedBefore);

        assertOriginalCommercialSnapshot(bookingId);

        // 6. Validar liberação integral da ocupação.

        assertThat(
                occupancy.findOccupiedIntervals(
                        tenantA.tenantId(),
                        tenantA.professionalId(),
                        from,
                        to
                )
        ).isEmpty();

        assertThat(
                occupancy.findPhysicalOccupiedIntervals(
                        tenantA.tenantId(),
                        tenantA.professionalId(),
                        from,
                        to,
                        null
                )
        ).isEmpty();

        assertThat(physicalOccupancyCount(bookingId))
                .isZero();

        // 7. Validar histórico e ator SYSTEM.

        assertThat(history(bookingId))
                .hasSize(historyBeforeExpiration.size() + 1);

        assertExpirationHistory(bookingId);

        // 8. O catálogo continua indisponível.

        assertPublicAvailabilityUnavailable();

        // 9. Reexecutar o processamento.
        // Não pode gerar uma segunda expiração.

        var historyAfterExpiration = history(bookingId);

        expirePendingBookings.execute(100);

        assertThat(bookingRow(tenantA, bookingId))
                .isEqualTo(afterExpiration);

        assertThat(history(bookingId))
                .isEqualTo(historyAfterExpiration);
    }

    // BUF-LIB-01 e BUF-LIB-02
    @ParameterizedTest(
            name = "buffer release after cancellation: confirmed={0}"
    )
    @CsvSource({
            "false",
            "true"
    })
    void cancellationMustReleaseOriginalBuffersAfterCommercialUpdate(
            boolean confirmed
    ) throws Exception {

        // =====================================================
        // 1. CONFIGURAR CONDIÇÕES COMERCIAIS ORIGINAIS
        // =====================================================

        configureOriginalCommercialConditions();

        String availabilityWithoutBooking =
                readBufferedPublicAvailability();

        assertThat(
                extractBufferedSlotStarts(
                        availabilityWithoutBooking
                )
        ).contains(tenantA.start());

        // =====================================================
        // 2. CRIAR AGENDAMENTO COM BUFFERS
        // =====================================================

        UUID bookingId = createBooking(confirmed);

        assertOriginalCommercialSnapshot(bookingId);

        assertOriginalBufferedInterval(bookingId);

        Map<String, Object> before =
                bookingRow(tenantA, bookingId);

        var historyBefore = history(bookingId);

        var originalBooking = bookings.findById(
                tenantA.tenantId(),
                bookingId
        ).orElseThrow();

        Instant occupiedStart =
                originalBooking.occupiedStart();

        Instant occupiedEnd =
                originalBooking.occupiedEnd();

        assertThat(
                java.time.Duration.between(
                        occupiedStart,
                        occupiedEnd
                ).toMinutes()
        ).isEqualTo(105L);

        assertThat(
                extractBufferedSlotStarts(
                        readBufferedPublicAvailability()
                )
        ).doesNotContain(tenantA.start());

        // =====================================================
        // 3. ALTERAR CATÁLOGO
        // =====================================================

        unpublishBoth();

        configureUpdatedCommercialConditions();

        assertThat(serviceVisible(tenantA))
                .isFalse();

        assertThat(professionalVisible(tenantA))
                .isFalse();

        assertPublicAvailabilityUnavailable();

        var updatedService = catalog.getService(
                tenantA.tenantId(),
                tenantA.serviceId()
        );

        assertThat(updatedService.durationMinutes())
                .isEqualTo(UPDATED_DURATION);

        assertThat(updatedService.bufferBeforeMinutes())
                .isEqualTo(UPDATED_BUFFER_BEFORE);

        assertThat(updatedService.bufferAfterMinutes())
                .isEqualTo(UPDATED_BUFFER_AFTER);

        assertThat(updatedService.price())
                .isEqualByComparingTo(UPDATED_PRICE);

        // A alteração comercial não modifica a reserva.

        assertThat(bookingRow(tenantA, bookingId))
                .isEqualTo(before);

        assertThat(history(bookingId))
                .isEqualTo(historyBefore);

        assertOriginalCommercialSnapshot(bookingId);

        assertOriginalBufferedInterval(bookingId);

        // =====================================================
        // 4. VALIDAR OCUPAÇÃO DOS TRÊS SEGMENTOS
        // =====================================================

        assertBookingSegmentOccupancy(
                originalBooking.occupiedStart(),
                originalBooking.start(),
                true
        );

        assertBookingSegmentOccupancy(
                originalBooking.start(),
                originalBooking.end(),
                true
        );

        assertBookingSegmentOccupancy(
                originalBooking.end(),
                originalBooking.occupiedEnd(),
                true
        );

        // =====================================================
        // 5. CANCELAR AGENDAMENTO
        // =====================================================

        mvc.perform(
                        patch(
                                "/api/v1/bookings/{id}/cancel",
                                bookingId
                        )
                                .with(managerIdentity())
                )
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.status")
                                .value("CANCELLED")
                );

        // =====================================================
        // 6. VALIDAR LIBERAÇÃO DOS TRÊS SEGMENTOS
        // =====================================================

        assertBookingSegmentOccupancy(
                originalBooking.occupiedStart(),
                originalBooking.start(),
                false
        );

        assertBookingSegmentOccupancy(
                originalBooking.start(),
                originalBooking.end(),
                false
        );

        assertBookingSegmentOccupancy(
                originalBooking.end(),
                originalBooking.occupiedEnd(),
                false
        );

        assertThat(
                occupancy.findOccupiedIntervals(
                        tenantA.tenantId(),
                        tenantA.professionalId(),
                        occupiedStart,
                        occupiedEnd
                )
        ).isEmpty();

        assertThat(
                occupancy.findPhysicalOccupiedIntervals(
                        tenantA.tenantId(),
                        tenantA.professionalId(),
                        occupiedStart,
                        occupiedEnd,
                        null
                )
        ).isEmpty();

        assertThat(physicalOccupancyCount(bookingId))
                .isZero();

        // =====================================================
        // 7. VALIDAR PRESERVAÇÃO DO AGENDAMENTO
        // =====================================================

        Map<String, Object> after =
                bookingRow(tenantA, bookingId);

        assertThat(after.get("status"))
                .isEqualTo("CANCELLED");

        Map<String, Object> preservedBefore =
                new HashMap<>(before);

        Map<String, Object> preservedAfter =
                new HashMap<>(after);

        preservedBefore.remove("status");
        preservedBefore.remove("updated_at");

        preservedAfter.remove("status");
        preservedAfter.remove("updated_at");

        assertThat(preservedAfter)
                .isEqualTo(preservedBefore);

        assertOriginalCommercialSnapshot(bookingId);

        var cancelledBooking = bookings.findById(
                tenantA.tenantId(),
                bookingId
        ).orElseThrow();

        assertThat(cancelledBooking.occupiedStart())
                .isEqualTo(occupiedStart);

        assertThat(cancelledBooking.occupiedEnd())
                .isEqualTo(occupiedEnd);

        assertThat(cancelledBooking.scheduleRevision())
                .isEqualTo(
                        originalBooking.scheduleRevision()
                );

        assertThat(history(bookingId))
                .hasSize(historyBefore.size() + 1);

        // =====================================================
        // 8. CATÁLOGO CONTINUA DESPUBLICADO
        // =====================================================

        assertThat(serviceVisible(tenantA))
                .isFalse();

        assertThat(professionalVisible(tenantA))
                .isFalse();

        assertPublicAvailabilityUnavailable();

        // =====================================================
        // 9. REPUBLICAR CATÁLOGO
        // =====================================================

        republishService();

        republishProfessional();

        String restoredAvailability =
                readBufferedPublicAvailability();

        var availableStarts =
                extractBufferedSlotStarts(
                        restoredAvailability
                );

        // Horários anteriormente bloqueados pelos buffers
        // originais devem estar disponíveis novamente.

        assertThat(availableStarts)
                .contains(
                        tenantA.start().minus(
                                60,
                                ChronoUnit.MINUTES
                        ),
                        tenantA.start(),
                        tenantA.start().plus(
                                90,
                                ChronoUnit.MINUTES
                        )
                );

        // =====================================================
        // 10. COMPROVAR REUTILIZAÇÃO FÍSICA DO HORÁRIO
        // =====================================================

        UUID replacementBookingId =
                createBooking(false);

        assertThat(replacementBookingId)
                .isNotEqualTo(bookingId);

        var replacementBooking = bookings.findById(
                tenantA.tenantId(),
                replacementBookingId
        ).orElseThrow();

        assertThat(replacementBooking.start())
                .isEqualTo(tenantA.start());

        assertThat(replacementBooking.durationMinutesSnapshot())
                .isEqualTo(UPDATED_DURATION);

        assertThat(replacementBooking.bufferBeforeMinutesSnapshot())
                .isEqualTo(UPDATED_BUFFER_BEFORE);

        assertThat(replacementBooking.bufferAfterMinutesSnapshot())
                .isEqualTo(UPDATED_BUFFER_AFTER);

        assertThat(replacementBooking.priceSnapshot())
                .isEqualByComparingTo(UPDATED_PRICE);

        assertThat(physicalOccupancyCount(replacementBookingId))
                .isEqualTo(1L);

        assertThat(physicalOccupancyCount(bookingId))
                .isZero();

        assertThat(bookingRow(tenantA, bookingId))
                .isEqualTo(after);

        assertThat(history(bookingId))
                .hasSize(historyBefore.size() + 1);
    }

    // ISO-LIB-01 a ISO-LIB-03
    @ParameterizedTest(
            name = "isolated occupancy release: {0}"
    )
    @EnumSource(IsolatedReleaseOperation.class)
    void bookingReleaseMustPreserveOtherProfessionalsAndTenants(
            IsolatedReleaseOperation operation
    ) throws Exception {

        // =====================================================
        // 1. CONFIGURAR CATÁLOGO ORIGINAL
        // =====================================================

        configureOriginalCommercialConditions();

        Fixture secondProfessional =
                createIsolationProfessional(tenantA);

        assertThat(secondProfessional.tenantId())
                .isEqualTo(tenantA.tenantId());

        assertThat(secondProfessional.professionalId())
                .isNotEqualTo(tenantA.professionalId());

        assertThat(tenantB.tenantId())
                .isNotEqualTo(tenantA.tenantId());

        assertThat(secondProfessional.start())
                .isEqualTo(tenantA.start());

        assertThat(tenantB.start())
                .isEqualTo(tenantA.start());

        // =====================================================
        // 2. CRIAR TRÊS AGENDAMENTOS SIMULTÂNEOS
        // =====================================================

        boolean confirmed =
                operation == IsolatedReleaseOperation.CANCEL_CONFIRMED;

        UUID targetBookingId =
                createBooking(confirmed);

        UUID secondProfessionalBookingId =
                createPublicBooking(secondProfessional)
                        .bookingId();

        UUID otherTenantBookingId =
                createPublicBooking(tenantB)
                        .bookingId();

        // Confirmar as reservas de controle.
        // Elas não podem expirar durante o cenário.

        confirmIsolationBooking(
                secondProfessional,
                secondProfessionalBookingId,
                managerA
        );

        confirmIsolationBooking(
                tenantB,
                otherTenantBookingId,
                managerB
        );

        assertOriginalCommercialSnapshot(targetBookingId);

        assertOriginalBufferedInterval(targetBookingId);

        // =====================================================
        // 3. CAPTURAR ESTADO DOS AGENDAMENTOS
        // =====================================================

        Map<String, Object> targetBefore =
                bookingRow(tenantA, targetBookingId);

        Map<String, Object> secondBefore =
                bookingRow(
                        secondProfessional,
                        secondProfessionalBookingId
                );

        Map<String, Object> otherTenantBefore =
                bookingRow(
                        tenantB,
                        otherTenantBookingId
                );

        var targetHistoryBefore =
                history(targetBookingId);

        var secondHistoryBefore =
                history(secondProfessionalBookingId);

        var otherTenantHistoryBefore =
                history(otherTenantBookingId);

        Instant from = tenantA.start()
                .minus(2, ChronoUnit.HOURS);

        Instant to = tenantA.start()
                .plus(3, ChronoUnit.HOURS);

        var secondLogicalBefore =
                occupancy.findOccupiedIntervals(
                        secondProfessional.tenantId(),
                        secondProfessional.professionalId(),
                        from,
                        to
                );

        var secondPhysicalBefore =
                occupancy.findPhysicalOccupiedIntervals(
                        secondProfessional.tenantId(),
                        secondProfessional.professionalId(),
                        from,
                        to,
                        null
                );

        var otherTenantLogicalBefore =
                occupancy.findOccupiedIntervals(
                        tenantB.tenantId(),
                        tenantB.professionalId(),
                        from,
                        to
                );

        var otherTenantPhysicalBefore =
                occupancy.findPhysicalOccupiedIntervals(
                        tenantB.tenantId(),
                        tenantB.professionalId(),
                        from,
                        to,
                        null
                );

        assertThat(secondLogicalBefore)
                .hasSize(1);

        assertThat(secondPhysicalBefore)
                .hasSize(1);

        assertThat(otherTenantLogicalBefore)
                .hasSize(1);

        assertThat(otherTenantPhysicalBefore)
                .hasSize(1);

        assertThat(
                occupancy.findOccupiedIntervals(
                        tenantA.tenantId(),
                        tenantA.professionalId(),
                        from,
                        to
                )
        ).hasSize(1);

        assertThat(
                occupancy.findPhysicalOccupiedIntervals(
                        tenantA.tenantId(),
                        tenantA.professionalId(),
                        from,
                        to,
                        null
                )
        ).hasSize(1);

        // =====================================================
        // 4. DESPUBLICAR SOMENTE A PROFISSIONAL ALVO
        // =====================================================

        unpublishProfessional();

        assertPublicAvailabilityUnavailable();

        assertThat(professionalVisible(tenantA))
                .isFalse();

        assertThat(professionalVisible(secondProfessional))
                .isTrue();

        assertThat(professionalVisible(tenantB))
                .isTrue();

        assertThat(serviceVisible(tenantA))
                .isTrue();

        assertThat(serviceVisible(tenantB))
                .isTrue();

        assertThat(bookingRow(tenantA, targetBookingId))
                .isEqualTo(targetBefore);

        assertThat(history(targetBookingId))
                .isEqualTo(targetHistoryBefore);

        // =====================================================
        // 5. CANCELAR OU EXPIRAR SOMENTE A RESERVA ALVO
        // =====================================================

        String expectedStatus;

        if (operation == IsolatedReleaseOperation.EXPIRE_PENDING) {

            makePendingBookingDueForExpiration(
                    targetBookingId
            );

            // Capturar novamente porque a preparação temporal
            // modifica created_at, updated_at e expires_at.

            targetBefore =
                    bookingRow(tenantA, targetBookingId);

            expirePendingBookings.execute(100);

            expectedStatus = "EXPIRED";

            assertExpirationHistory(targetBookingId);

        } else {

            mvc.perform(
                            patch(
                                    "/api/v1/bookings/{id}/cancel",
                                    targetBookingId
                            )
                                    .with(managerIdentity())
                    )
                    .andExpect(status().isOk())
                    .andExpect(
                            jsonPath("$.status")
                                    .value("CANCELLED")
                    );

            expectedStatus = "CANCELLED";
        }

        // =====================================================
        // 6. VALIDAR LIBERAÇÃO EXCLUSIVA DA RESERVA ALVO
        // =====================================================

        Map<String, Object> targetAfter =
                bookingRow(tenantA, targetBookingId);

        assertThat(targetAfter.get("status"))
                .isEqualTo(expectedStatus);

        assertThat(
                occupancy.findOccupiedIntervals(
                        tenantA.tenantId(),
                        tenantA.professionalId(),
                        from,
                        to
                )
        ).isEmpty();

        assertThat(
                occupancy.findPhysicalOccupiedIntervals(
                        tenantA.tenantId(),
                        tenantA.professionalId(),
                        from,
                        to,
                        null
                )
        ).isEmpty();

        assertThat(physicalOccupancyCount(targetBookingId))
                .isZero();

        assertThat(history(targetBookingId))
                .hasSize(targetHistoryBefore.size() + 1);

        assertOriginalCommercialSnapshot(targetBookingId);

        // Somente status e updated_at podem mudar
        // durante a transição efetiva.

        Map<String, Object> preservedBefore =
                new HashMap<>(targetBefore);

        Map<String, Object> preservedAfter =
                new HashMap<>(targetAfter);

        preservedBefore.remove("status");
        preservedBefore.remove("updated_at");

        preservedAfter.remove("status");
        preservedAfter.remove("updated_at");

        assertThat(preservedAfter)
                .isEqualTo(preservedBefore);

        // =====================================================
        // 7. PRESERVAR SEGUNDA PROFISSIONAL DO MESMO TENANT
        // =====================================================

        assertThat(
                bookingRow(
                        secondProfessional,
                        secondProfessionalBookingId
                )
        ).isEqualTo(secondBefore);

        assertThat(history(secondProfessionalBookingId))
                .isEqualTo(secondHistoryBefore);

        assertThat(
                occupancy.findOccupiedIntervals(
                        secondProfessional.tenantId(),
                        secondProfessional.professionalId(),
                        from,
                        to
                )
        ).isEqualTo(secondLogicalBefore);

        assertThat(
                occupancy.findPhysicalOccupiedIntervals(
                        secondProfessional.tenantId(),
                        secondProfessional.professionalId(),
                        from,
                        to,
                        null
                )
        ).isEqualTo(secondPhysicalBefore);

        // =====================================================
        // 8. PRESERVAR AGENDAMENTO DE OUTRO TENANT
        // =====================================================

        assertThat(
                bookingRow(
                        tenantB,
                        otherTenantBookingId
                )
        ).isEqualTo(otherTenantBefore);

        assertThat(history(otherTenantBookingId))
                .isEqualTo(otherTenantHistoryBefore);

        assertThat(
                occupancy.findOccupiedIntervals(
                        tenantB.tenantId(),
                        tenantB.professionalId(),
                        from,
                        to
                )
        ).isEqualTo(otherTenantLogicalBefore);

        assertThat(
                occupancy.findPhysicalOccupiedIntervals(
                        tenantB.tenantId(),
                        tenantB.professionalId(),
                        from,
                        to,
                        null
                )
        ).isEqualTo(otherTenantPhysicalBefore);

        // =====================================================
        // 9. REPUBLICAR SOMENTE A PROFISSIONAL ALVO
        // =====================================================

        republishProfessional();

        assertThat(
                extractBufferedSlotStarts(
                        readBufferedPublicAvailability()
                )
        ).contains(tenantA.start());

        assertThat(
                isolationAvailableStarts(secondProfessional)
        ).doesNotContain(secondProfessional.start());

        assertThat(
                isolationAvailableStarts(tenantB)
        ).doesNotContain(tenantB.start());

        // =====================================================
        // 10. REUTILIZAR EXCLUSIVAMENTE O HORÁRIO LIBERADO
        // =====================================================

        UUID replacementBookingId =
                createBooking(false);

        assertThat(replacementBookingId)
                .isNotEqualTo(targetBookingId);

        assertThat(physicalOccupancyCount(replacementBookingId))
                .isEqualTo(1L);

        assertThat(physicalOccupancyCount(targetBookingId))
                .isZero();

        assertThat(bookingRow(tenantA, targetBookingId))
                .isEqualTo(targetAfter);

        assertThat(
                bookingRow(
                        secondProfessional,
                        secondProfessionalBookingId
                )
        ).isEqualTo(secondBefore);

        assertThat(
                bookingRow(
                        tenantB,
                        otherTenantBookingId
                )
        ).isEqualTo(otherTenantBefore);

        assertThat(history(secondProfessionalBookingId))
                .isEqualTo(secondHistoryBefore);

        assertThat(history(otherTenantBookingId))
                .isEqualTo(otherTenantHistoryBefore);
    }

    private void assertBookingPreserved(
            boolean confirmed,
            boolean hideService,
            boolean hideProfessional
    ) throws Exception {

        UUID bookingId = createBooking(confirmed);

        Map<String, Object> before =
                bookingRow(tenantA, bookingId);

        List<Map<String, Object>> historyBefore =
                history(bookingId);

        assertThat(before.get("status"))
                .isEqualTo(
                        confirmed
                                ? "CONFIRMED"
                                : "PENDING_CONFIRMATION"
                );

        if (hideService) {
            unpublishService();
        }

        if (hideProfessional) {
            unpublishProfessional();
        }

        assertThat(bookingRow(tenantA, bookingId))
                .isEqualTo(before);

        assertThat(history(bookingId))
                .isEqualTo(historyBefore);

        assertThat(serviceVisible(tenantA))
                .isEqualTo(!hideService);

        assertThat(professionalVisible(tenantA))
                .isEqualTo(!hideProfessional);

        assertThat(physicalOccupancyCount(bookingId))
                .isEqualTo(1L);
    }

    private UUID createBooking(
            boolean confirmed
    ) throws Exception {

        UUID bookingId = createPublicBooking(tenantA)
                .bookingId();

        if (confirmed) {

            mvc.perform(
                            patch(
                                    "/api/v1/bookings/{id}/confirm",
                                    bookingId
                            )
                                    .with(managerIdentity())
                    )
                    .andExpect(status().isOk())
                    .andExpect(
                            jsonPath("$.status")
                                    .value("CONFIRMED")
                    );
        }

        return bookingId;
    }

    private void unpublishService() throws Exception {

        mvc.perform(
                        patch(
                                "/api/v1/services/{id}/visibility",
                                tenantA.serviceId()
                        )
                                .with(managerIdentity())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content("""
                                        {
                                            "publicVisible": false
                                        }
                                        """)
                )
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.publicVisible")
                                .value(false)
                );

        assertThat(serviceVisible(tenantA)).isFalse();
    }

    private void unpublishProfessional()
            throws Exception {

        mvc.perform(
                        patch(
                                "/api/v1/professionals/{id}/visibility",
                                tenantA.professionalId()
                        )
                                .with(managerIdentity())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content("""
                                        {
                                            "publicVisible": false
                                        }
                                        """)
                )
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.publicVisible")
                                .value(false)
                );

        assertThat(professionalVisible(tenantA))
                .isFalse();
    }

    private void unpublishBoth() throws Exception {

        unpublishService();
        unpublishProfessional();
    }

    private Map<String, Object> bookingRow(
            Fixture fixture,
            UUID bookingId
    ) {

        return jdbc.queryForMap("""
                        SELECT *
                        FROM appointments
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                fixture.tenantId(),
                bookingId
        );
    }

    private Map<String, Object> snapshot(
            UUID bookingId
    ) {

        return jdbc.queryForMap("""
                        SELECT
                            service_id,
                            professional_id,
                            service_name_snapshot,
                            duration_minutes_snapshot,
                            buffer_before_minutes_snapshot,
                            buffer_after_minutes_snapshot,
                            price_snapshot
                        FROM appointments
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                tenantA.tenantId(),
                bookingId
        );
    }

    private List<Map<String, Object>> history(
            UUID bookingId
    ) {

        return jdbc.queryForList("""
                        SELECT *
                        FROM appointment_status_history
                        WHERE tenant_id = ?
                          AND appointment_id = ?
                        ORDER BY changed_at, id
                        """,
                tenantA.tenantId(),
                bookingId
        );
    }

    private Long scheduleRevision(
            UUID bookingId
    ) {

        return jdbc.queryForObject("""
                        SELECT schedule_revision
                        FROM appointments
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                Long.class,
                tenantA.tenantId(),
                bookingId
        );
    }

    private Map<String, Object> occupiedInterval(
            UUID bookingId
    ) {

        return jdbc.queryForMap("""
                        SELECT
                            start_at,
                            end_at,
                            occupied_start_at,
                            occupied_end_at,
                            status
                        FROM appointments
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                tenantA.tenantId(),
                bookingId
        );
    }

    private Long physicalOccupancyCount(
            UUID bookingId
    ) {

        return jdbc.queryForObject("""
                        SELECT COUNT(*)
                        FROM appointments
                        WHERE tenant_id = ?
                          AND id = ?
                          AND status IN (
                              'PENDING_CONFIRMATION',
                              'CONFIRMED',
                              'COMPLETED'
                          )
                        """,
                Long.class,
                tenantA.tenantId(),
                bookingId
        );
    }

    private List<Map<String, Object>> weeklyHours() {

        return jdbc.queryForList("""
                        SELECT *
                        FROM availability_weekly_hours
                        WHERE tenant_id = ?
                        ORDER BY id
                        """,
                tenantA.tenantId()
        );
    }

    private List<Map<String, Object>> associations() {

        return jdbc.queryForList("""
                        SELECT *
                        FROM professional_services
                        WHERE tenant_id = ?
                        ORDER BY professional_id, service_id
                        """,
                tenantA.tenantId()
        );
    }

    private void deactivateService() throws Exception {

        mvc.perform(
                        patch(
                                "/api/v1/services/{id}/status",
                                tenantA.serviceId()
                        )
                                .with(managerIdentity())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content("""
                                        {
                                            "status": "INACTIVE"
                                        }
                                        """)
                )
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.status")
                                .value("INACTIVE")
                );

        String persistedStatus = jdbc.queryForObject("""
                        SELECT status
                        FROM spa_services
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                String.class,
                tenantA.tenantId(),
                tenantA.serviceId()
        );

        assertThat(persistedStatus)
                .isEqualTo("INACTIVE");
    }

    private void deactivateProfessional() throws Exception {

        mvc.perform(
                        patch(
                                "/api/v1/professionals/{id}/status",
                                tenantA.professionalId()
                        )
                                .with(managerIdentity())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content("""
                                        {
                                            "status": "INACTIVE"
                                        }
                                        """)
                )
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.status")
                                .value("INACTIVE")
                );

        String persistedStatus = jdbc.queryForObject("""
                        SELECT status
                        FROM professionals
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                String.class,
                tenantA.tenantId(),
                tenantA.professionalId()
        );

        assertThat(persistedStatus)
                .isEqualTo("INACTIVE");
    }

    private void removeAssociation() throws Exception {

        mvc.perform(
                        delete(
                                "/api/v1/professionals/{professionalId}/services/{serviceId}",
                                tenantA.professionalId(),
                                tenantA.serviceId()
                        )
                                .with(managerIdentity())
                )
                .andExpect(status().isNoContent());

        Long count = jdbc.queryForObject("""
                        SELECT COUNT(*)
                        FROM professional_services
                        WHERE tenant_id = ?
                          AND professional_id = ?
                          AND service_id = ?
                        """,
                Long.class,
                tenantA.tenantId(),
                tenantA.professionalId(),
                tenantA.serviceId()
        );

        assertThat(count).isZero();
    }

    private void applyOperationalMutation(
            OperationalMutation mutation
    ) throws Exception {

        switch (mutation) {

            case SERVICE_DEACTIVATION -> deactivateService();

            case PROFESSIONAL_DEACTIVATION -> deactivateProfessional();

            case ASSOCIATION_REMOVAL -> removeAssociation();
        }
    }

    private void republishService() throws Exception {

        mvc.perform(
                        patch(
                                "/api/v1/services/{id}/visibility",
                                tenantA.serviceId()
                        )
                                .with(managerIdentity())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content("""
                                        {
                                            "publicVisible": true
                                        }
                                        """)
                )
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.publicVisible")
                                .value(true)
                );

        assertThat(serviceVisible(tenantA))
                .isTrue();
    }

    private void republishProfessional() throws Exception {

        mvc.perform(
                        patch(
                                "/api/v1/professionals/{id}/visibility",
                                tenantA.professionalId()
                        )
                                .with(managerIdentity())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content("""
                                        {
                                            "publicVisible": true
                                        }
                                        """)
                )
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.publicVisible")
                                .value(true)
                );

        assertThat(professionalVisible(tenantA))
                .isTrue();
    }

    private void reactivateService() throws Exception {

        mvc.perform(
                        patch(
                                "/api/v1/services/{id}/status",
                                tenantA.serviceId()
                        )
                                .with(managerIdentity())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content("""
                                        {
                                            "status": "ACTIVE"
                                        }
                                        """)
                )
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.status")
                                .value("ACTIVE")
                );
    }

    private void reactivateProfessional() throws Exception {

        mvc.perform(
                        patch(
                                "/api/v1/professionals/{id}/status",
                                tenantA.professionalId()
                        )
                                .with(managerIdentity())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content("""
                                        {
                                            "status": "ACTIVE"
                                        }
                                        """)
                )
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.status")
                                .value("ACTIVE")
                );
    }

    private void restoreAssociation() {

        int inserted = jdbc.update("""
                        INSERT INTO professional_services (
                            tenant_id,
                            professional_id,
                            service_id,
                            created_at
                        )
                        VALUES (?, ?, ?, CURRENT_TIMESTAMP)
                        """,
                tenantA.tenantId(),
                tenantA.professionalId(),
                tenantA.serviceId()
        );

        assertThat(inserted)
                .isEqualTo(1);

        assertThat(
                bookings.isOperationallyEligible(
                        tenantA.tenantId(),
                        tenantA.professionalId(),
                        tenantA.serviceId()
                )
        ).isTrue();
    }

    private String readPublicAvailability() throws Exception {

        LocalDate date = tenantA.start()
                .atZone(OCCUPANCY_ZONE)
                .toLocalDate();

        String response = mvc.perform(
                        get(
                                "/api/v1/public/{slug}/availability",
                                tenantA.slug()
                        )
                                .param(
                                        "serviceId",
                                        tenantA.serviceId().toString()
                                )
                                .param(
                                        "professionalId",
                                        tenantA.professionalId().toString()
                                )
                                .param(
                                        "date",
                                        date.toString()
                                )
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray())
                .andExpect(jsonPath("$").isNotEmpty())
                .andReturn()
                .getResponse()
                .getContentAsString(StandardCharsets.UTF_8);

        var slots = mapper.readTree(response);

        Instant occupiedStart = tenantA.start();

        Instant occupiedEnd = occupiedStart
                .plusSeconds(3600);

        for (var slot : slots) {

            Instant slotStart = OffsetDateTime.parse(
                    slot.get("start").stringValue()
            ).toInstant();

            Instant slotEnd = OffsetDateTime.parse(
                    slot.get("end").stringValue()
            ).toInstant();

            boolean overlaps =
                    slotStart.isBefore(occupiedEnd)
                            &&
                            slotEnd.isAfter(occupiedStart);

            assertThat(overlaps)
                    .as(
                            "Slot %s - %s não pode sobrepor a reserva %s - %s",
                            slotStart,
                            slotEnd,
                            occupiedStart,
                            occupiedEnd
                    )
                    .isFalse();
        }

        return response;
    }

    private void assertPublicAvailabilityUnavailable()
            throws Exception {

        LocalDate date = tenantA.start()
                .atZone(OCCUPANCY_ZONE)
                .toLocalDate();

        mvc.perform(
                        get(
                                "/api/v1/public/{slug}/availability",
                                tenantA.slug()
                        )
                                .param(
                                        "serviceId",
                                        tenantA.serviceId().toString()
                                )
                                .param(
                                        "professionalId",
                                        tenantA.professionalId().toString()
                                )
                                .param(
                                        "date",
                                        date.toString()
                                )
                )
                .andExpect(status().isBadRequest());
    }

    private void assertAvailabilityRestored(
            UUID bookingId,
            String availabilityBefore,
            Map<String, Object> bookingBefore,
            List<Map<String, Object>> historyBefore
    ) throws Exception {

        assertThat(
                bookings.isOperationallyEligible(
                        tenantA.tenantId(),
                        tenantA.professionalId(),
                        tenantA.serviceId()
                )
        ).isTrue();

        assertThat(serviceVisible(tenantA))
                .isTrue();

        assertThat(professionalVisible(tenantA))
                .isTrue();

        String availabilityAfter =
                readPublicAvailability();

        assertThat(mapper.readTree(availabilityAfter))
                .isEqualTo(
                        mapper.readTree(availabilityBefore)
                );

        assertThat(bookingRow(tenantA, bookingId))
                .isEqualTo(bookingBefore);

        assertThat(history(bookingId))
                .isEqualTo(historyBefore);

        assertThat(physicalOccupancyCount(bookingId))
                .isEqualTo(1L);
    }

    private void configureOriginalCommercialConditions() {

        var current = catalog.getService(
                tenantA.tenantId(),
                tenantA.serviceId()
        );

        catalog.updateService(
                tenantA.tenantId(),
                tenantA.serviceId(),
                current.categoryId(),
                ORIGINAL_SERVICE_NAME,
                current.description(),
                ORIGINAL_DURATION,
                ORIGINAL_BUFFER_BEFORE,
                ORIGINAL_BUFFER_AFTER,
                ORIGINAL_PRICE
        );
    }

    private void configureUpdatedCommercialConditions() {

        var current = catalog.getService(
                tenantA.tenantId(),
                tenantA.serviceId()
        );

        catalog.updateService(
                tenantA.tenantId(),
                tenantA.serviceId(),
                current.categoryId(),
                UPDATED_SERVICE_NAME,
                current.description(),
                UPDATED_DURATION,
                UPDATED_BUFFER_BEFORE,
                UPDATED_BUFFER_AFTER,
                UPDATED_PRICE
        );
    }

    private void assertOriginalCommercialSnapshot(
            UUID bookingId
    ) {

        var booking = bookings.findById(
                tenantA.tenantId(),
                bookingId
        ).orElseThrow();

        assertThat(booking.serviceNameSnapshot())
                .isEqualTo(ORIGINAL_SERVICE_NAME);

        assertThat(booking.durationMinutesSnapshot())
                .isEqualTo(ORIGINAL_DURATION);

        assertThat(booking.bufferBeforeMinutesSnapshot())
                .isEqualTo(ORIGINAL_BUFFER_BEFORE);

        assertThat(booking.bufferAfterMinutesSnapshot())
                .isEqualTo(ORIGINAL_BUFFER_AFTER);

        assertThat(booking.priceSnapshot())
                .isEqualByComparingTo(ORIGINAL_PRICE);
    }

    private void assertOriginalBufferedInterval(
            UUID bookingId
    ) {

        var booking = bookings.findById(
                tenantA.tenantId(),
                bookingId
        ).orElseThrow();

        Instant originalStart = tenantA.start();

        Instant originalEnd = originalStart.plus(
                ORIGINAL_DURATION,
                ChronoUnit.MINUTES
        );

        Instant expectedOccupiedStart =
                originalStart.minus(
                        ORIGINAL_BUFFER_BEFORE,
                        ChronoUnit.MINUTES
                );

        Instant expectedOccupiedEnd =
                originalEnd.plus(
                        ORIGINAL_BUFFER_AFTER,
                        ChronoUnit.MINUTES
                );

        assertThat(booking.start())
                .isEqualTo(originalStart);

        assertThat(booking.end())
                .isEqualTo(originalEnd);

        assertThat(booking.occupiedStart())
                .isEqualTo(expectedOccupiedStart);

        assertThat(booking.occupiedEnd())
                .isEqualTo(expectedOccupiedEnd);

        assertThat(booking.scheduleRevision())
                .isZero();

        var physicalIntervals =
                occupancy.findPhysicalOccupiedIntervals(
                        tenantA.tenantId(),
                        tenantA.professionalId(),
                        expectedOccupiedStart,
                        expectedOccupiedEnd,
                        null
                );

        assertThat(physicalIntervals)
                .hasSize(1);

        assertThat(physicalIntervals.getFirst().start())
                .isEqualTo(expectedOccupiedStart);

        assertThat(physicalIntervals.getFirst().end())
                .isEqualTo(expectedOccupiedEnd);

        var logicalIntervals =
                occupancy.findOccupiedIntervals(
                        tenantA.tenantId(),
                        tenantA.professionalId(),
                        expectedOccupiedStart,
                        expectedOccupiedEnd
                );

        assertThat(logicalIntervals)
                .isEqualTo(physicalIntervals);
    }

    private String readBufferedPublicAvailability()
            throws Exception {

        LocalDate date = tenantA.start()
                .atZone(OCCUPANCY_ZONE)
                .toLocalDate();

        return mvc.perform(
                        get(
                                "/api/v1/public/{slug}/availability",
                                tenantA.slug()
                        )
                                .param(
                                        "serviceId",
                                        tenantA.serviceId().toString()
                                )
                                .param(
                                        "professionalId",
                                        tenantA.professionalId().toString()
                                )
                                .param(
                                        "date",
                                        date.toString()
                                )
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray())
                .andExpect(jsonPath("$").isNotEmpty())
                .andReturn()
                .getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
    }

    private List<Instant> extractBufferedSlotStarts(
            String availability
    ) throws Exception {

        var slots = mapper.readTree(availability);

        List<Instant> starts = new ArrayList<>();

        for (var slot : slots) {

            Instant start = OffsetDateTime.parse(
                    slot.get("start").stringValue()
            ).toInstant();

            starts.add(start);
        }

        assertThat(starts)
                .isNotEmpty()
                .doesNotHaveDuplicates()
                .isSorted();

        return List.copyOf(starts);
    }

    private void assertAvailabilityRespectsOriginalOccupancy(
            String availability,
            int expectedDuration,
            int candidateBufferBefore,
            int candidateBufferAfter
    ) throws Exception {

        Instant originalOccupiedStart =
                tenantA.start().minus(
                        ORIGINAL_BUFFER_BEFORE,
                        ChronoUnit.MINUTES
                );

        Instant originalOccupiedEnd =
                tenantA.start().plus(
                        ORIGINAL_DURATION
                                + ORIGINAL_BUFFER_AFTER,
                        ChronoUnit.MINUTES
                );

        var slots = mapper.readTree(availability);

        assertThat(slots.isArray())
                .isTrue();

        assertThat(slots.size())
                .isPositive();

        LocalDate date = tenantA.start()
                .atZone(OCCUPANCY_ZONE)
                .toLocalDate();

        Instant opening = date.atTime(8, 0)
                .atZone(OCCUPANCY_ZONE)
                .toInstant();

        Instant closing = date.atTime(20, 0)
                .atZone(OCCUPANCY_ZONE)
                .toInstant();

        for (var slot : slots) {

            Instant start = OffsetDateTime.parse(
                    slot.get("start").stringValue()
            ).toInstant();

            Instant end = OffsetDateTime.parse(
                    slot.get("end").stringValue()
            ).toInstant();

            assertThat(end)
                    .as("Duração do atendimento em %s", start)
                    .isEqualTo(
                            start.plus(
                                    expectedDuration,
                                    ChronoUnit.MINUTES
                            )
                    );

            Instant candidateOccupiedStart =
                    start.minus(
                            candidateBufferBefore,
                            ChronoUnit.MINUTES
                    );

            Instant candidateOccupiedEnd =
                    end.plus(
                            candidateBufferAfter,
                            ChronoUnit.MINUTES
                    );

            boolean overlaps =
                    candidateOccupiedStart.isBefore(
                            originalOccupiedEnd
                    )
                            && candidateOccupiedEnd.isAfter(
                            originalOccupiedStart
                    );

            assertThat(overlaps)
                    .as(
                            "Sobreposição: candidato [%s, %s), "
                                    + "reserva original [%s, %s)",
                            candidateOccupiedStart,
                            candidateOccupiedEnd,
                            originalOccupiedStart,
                            originalOccupiedEnd
                    )
                    .isFalse();

            assertThat(candidateOccupiedStart)
                    .isAfterOrEqualTo(opening);

            assertThat(candidateOccupiedEnd)
                    .isBeforeOrEqualTo(closing);
        }
    }

    private void applyExpirationCatalogMutation(
            ExpirationCatalogMutation mutation
    ) throws Exception {

        switch (mutation) {

            case SERVICE_UNPUBLICATION -> unpublishService();

            case PROFESSIONAL_UNPUBLICATION -> unpublishProfessional();

            case BOTH_UNPUBLICATION -> {

                unpublishService();

                unpublishProfessional();
            }

            case SERVICE_DEACTIVATION -> deactivateService();

            case PROFESSIONAL_DEACTIVATION -> deactivateProfessional();

            case ASSOCIATION_REMOVAL -> removeAssociation();
        }
    }

    private void makePendingBookingDueForExpiration(
            UUID bookingId
    ) {

        int updated = jdbc.update(
                """
                        UPDATE appointments
                        SET created_at =
                                clock_timestamp() - INTERVAL '10 minutes',
                            updated_at =
                                clock_timestamp() - INTERVAL '10 minutes',
                            expires_at =
                                clock_timestamp() - INTERVAL '5 minutes'
                        WHERE tenant_id = ?
                          AND id = ?
                          AND status = 'PENDING_CONFIRMATION'
                        """,
                tenantA.tenantId(),
                bookingId
        );

        assertThat(updated)
                .isEqualTo(1);

        Boolean due = jdbc.queryForObject(
                """
                        SELECT expires_at <= clock_timestamp()
                        FROM appointments
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                Boolean.class,
                tenantA.tenantId(),
                bookingId
        );

        assertThat(due)
                .isTrue();
    }

    private void assertExpirationHistory(
            UUID bookingId
    ) {

        var records = jdbc.queryForList(
                """
                        SELECT
                            h.previous_status,
                            h.new_status,
                            h.actor_type,
                            h.changed_by,
                            h.actor_customer_id,
                            h.reason,
                            h.changed_at = a.updated_at
                                AS same_transition_time,
                            h.changed_at >= a.expires_at
                                AS expiration_time_valid
                        FROM appointment_status_history h
                        JOIN appointments a
                          ON a.tenant_id = h.tenant_id
                         AND a.id = h.appointment_id
                        WHERE h.tenant_id = ?
                          AND h.appointment_id = ?
                          AND h.new_status = 'EXPIRED'
                        """,
                tenantA.tenantId(),
                bookingId
        );

        assertThat(records)
                .hasSize(1);

        Map<String, Object> record =
                records.getFirst();

        assertThat(record.get("previous_status"))
                .isEqualTo("PENDING_CONFIRMATION");

        assertThat(record.get("new_status"))
                .isEqualTo("EXPIRED");

        assertThat(record.get("actor_type"))
                .isEqualTo("SYSTEM");

        assertThat(record.get("changed_by"))
                .isNull();

        assertThat(record.get("actor_customer_id"))
                .isNull();

        assertThat(record.get("reason"))
                .isEqualTo(
                        "Prazo de confirmação expirado automaticamente."
                );

        assertThat(record.get("same_transition_time"))
                .isEqualTo(true);

        assertThat(record.get("expiration_time_valid"))
                .isEqualTo(true);
    }

    private void assertBookingSegmentOccupancy(
            Instant from,
            Instant to,
            boolean expectedOccupied
    ) {

        var logicalIntervals =
                occupancy.findOccupiedIntervals(
                        tenantA.tenantId(),
                        tenantA.professionalId(),
                        from,
                        to
                );

        var physicalIntervals =
                occupancy.findPhysicalOccupiedIntervals(
                        tenantA.tenantId(),
                        tenantA.professionalId(),
                        from,
                        to,
                        null
                );

        if (expectedOccupied) {

            assertThat(logicalIntervals)
                    .hasSize(1);

            assertThat(physicalIntervals)
                    .hasSize(1);

        } else {

            assertThat(logicalIntervals)
                    .isEmpty();

            assertThat(physicalIntervals)
                    .isEmpty();
        }
    }

    private Fixture createIsolationProfessional(
            Fixture source
    ) {

        UUID professionalId =
                UUID.randomUUID();

        Timestamp now =
                Timestamp.from(Instant.now());

        int professionalInserted = jdbc.update(
                """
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
                source.tenantId(),
                "Profissional Isolamento " + professionalId,
                now,
                now
        );

        assertThat(professionalInserted)
                .isEqualTo(1);

        int associationInserted = jdbc.update(
                """
                        INSERT INTO professional_services (
                            tenant_id,
                            professional_id,
                            service_id,
                            created_at
                        )
                        VALUES (?, ?, ?, ?)
                        """,
                source.tenantId(),
                professionalId,
                source.serviceId(),
                now
        );

        assertThat(associationInserted)
                .isEqualTo(1);

        int weeklyHoursInserted = jdbc.update(
                """
                        INSERT INTO availability_weekly_hours (
                            id,
                            tenant_id,
                            professional_id,
                            day_of_week,
                            start_time,
                            end_time
                        )
                        VALUES (?, ?, ?, ?, ?, ?)
                        """,
                UUID.randomUUID(),
                source.tenantId(),
                professionalId,
                source.start()
                        .atZone(OCCUPANCY_ZONE)
                        .getDayOfWeek()
                        .getValue(),
                Time.valueOf("08:00:00"),
                Time.valueOf("20:00:00")
        );

        assertThat(weeklyHoursInserted)
                .isEqualTo(1);

        return new Fixture(
                source.tenantId(),
                source.slug(),
                source.serviceId(),
                professionalId,
                source.start()
        );
    }

    private void confirmIsolationBooking(
            Fixture fixture,
            UUID bookingId,
            UUID managerId
    ) throws Exception {

        mvc.perform(
                        patch(
                                "/api/v1/bookings/{id}/confirm",
                                bookingId
                        )
                                .with(
                                        identity(
                                                managerId,
                                                fixture.tenantId()
                                        )
                                )
                )
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.status")
                                .value("CONFIRMED")
                );

        assertThat(
                bookingRow(fixture, bookingId)
                        .get("status")
        ).isEqualTo("CONFIRMED");
    }

    private List<Instant> isolationAvailableStarts(
            Fixture fixture
    ) throws Exception {

        String response = mvc.perform(
                        get(
                                "/api/v1/public/{slug}/availability",
                                fixture.slug()
                        )
                                .param(
                                        "serviceId",
                                        fixture.serviceId().toString()
                                )
                                .param(
                                        "professionalId",
                                        fixture.professionalId().toString()
                                )
                                .param(
                                        "date",
                                        fixture.start()
                                                .atZone(OCCUPANCY_ZONE)
                                                .toLocalDate()
                                                .toString()
                                )
                )
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();

        return extractBufferedSlotStarts(response);
    }
}
