package com.spaflow.dashboard.integration;

import com.spaflow.dashboard.support.DashboardIntegrationTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.UUID;

import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class OccupancyDashboardIntegrationTest
        extends DashboardIntegrationTestSupport {

    @BeforeEach
    void configureSingleDayPeriod() {

        from = bookingDate(tenantA);

        to = from;
    }

    @Test
    void shouldCalculateAvailableCapacity()
            throws Exception {

        requestAsTenantA(OCCUPANCY_ENDPOINT)

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.capacityBasis")
                        .value("CURRENT_SCHEDULE_PROJECTION"))

                .andExpect(jsonPath("$.professionalCount")
                        .value(1))

                .andExpect(jsonPath("$.totals.grossCapacityMinutes")
                        .value(720.0))

                .andExpect(jsonPath("$.totals.blockedMinutes")
                        .value(0.0))

                .andExpect(jsonPath("$.totals.netCapacityMinutes")
                        .value(720.0))

                .andExpect(jsonPath("$.totals.occupiedMinutes")
                        .value(0.0))

                .andExpect(jsonPath("$.totals.freeMinutes")
                        .value(720.0))

                .andExpect(jsonPath("$.totals.occupancyRate")
                        .value(0.0))

                .andExpect(jsonPath("$.professionals[0].professionalId")
                        .value(tenantA.professionalId().toString()));
    }

    @Test
    void shouldCountValidPendingBookingAsReservation()
            throws Exception {

        createPendingBooking(tenantA);

        requestAsTenantA(OCCUPANCY_ENDPOINT)

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.totals.grossCapacityMinutes")
                        .value(720.0))

                .andExpect(jsonPath("$.totals.reservedMinutes")
                        .value(60.0))

                .andExpect(jsonPath("$.totals.completedMinutes")
                        .value(0.0))

                .andExpect(jsonPath("$.totals.occupiedMinutes")
                        .value(60.0))

                .andExpect(jsonPath("$.totals.freeMinutes")
                        .value(660.0))

                .andExpect(jsonPath("$.totals.occupancyRate")
                        .value(8.33));
    }

    @Test
    void shouldSubtractEstablishmentBlock()
            throws Exception {

        insertBlock(

                tenantA,

                null,

                localInstant(from, 12, 0),

                localInstant(from, 13, 0)
        );

        requestAsTenantA(OCCUPANCY_ENDPOINT)

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.totals.grossCapacityMinutes")
                        .value(720.0))

                .andExpect(jsonPath("$.totals.blockedMinutes")
                        .value(60.0))

                .andExpect(jsonPath("$.totals.netCapacityMinutes")
                        .value(660.0))

                .andExpect(jsonPath("$.totals.freeMinutes")
                        .value(660.0));
    }

    @Test
    void shouldSubtractProfessionalBlock()
            throws Exception {

        insertBlock(

                tenantA,

                tenantA.professionalId(),

                localInstant(from, 10, 0),

                localInstant(from, 11, 0)
        );

        requestAsTenantA(OCCUPANCY_ENDPOINT)

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.totals.blockedMinutes")
                        .value(60.0))

                .andExpect(jsonPath("$.totals.netCapacityMinutes")
                        .value(660.0));
    }

    @Test
    void shouldNotDoubleCountOverlappingBlocks()
            throws Exception {

        insertBlock(

                tenantA,

                null,

                localInstant(from, 10, 0),

                localInstant(from, 12, 0)
        );

        insertBlock(

                tenantA,

                tenantA.professionalId(),

                localInstant(from, 11, 0),

                localInstant(from, 13, 0)
        );

        requestAsTenantA(OCCUPANCY_ENDPOINT)

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.totals.blockedMinutes")
                        .value(180.0))

                .andExpect(jsonPath("$.totals.netCapacityMinutes")
                        .value(540.0))

                .andExpect(jsonPath("$.totals.freeMinutes")
                        .value(540.0));
    }

    @Test
    void shouldIgnoreBlocksOutsideWorkingHours()
            throws Exception {

        insertBlock(

                tenantA,

                null,

                localInstant(from, 6, 0),

                localInstant(from, 7, 0)
        );

        requestAsTenantA(OCCUPANCY_ENDPOINT)

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.totals.blockedMinutes")
                        .value(0.0))

                .andExpect(jsonPath("$.totals.netCapacityMinutes")
                        .value(720.0));
    }

    @Test
    void shouldCalculateOccupancyUsingNetCapacity()
            throws Exception {

        insertBlock(

                tenantA,

                null,

                localInstant(from, 12, 0),

                localInstant(from, 13, 0)
        );

        createPendingBooking(tenantA);

        requestAsTenantA(OCCUPANCY_ENDPOINT)

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.totals.grossCapacityMinutes")
                        .value(720.0))

                .andExpect(jsonPath("$.totals.blockedMinutes")
                        .value(60.0))

                .andExpect(jsonPath("$.totals.netCapacityMinutes")
                        .value(660.0))

                .andExpect(jsonPath("$.totals.reservedMinutes")
                        .value(60.0))

                .andExpect(jsonPath("$.totals.occupiedMinutes")
                        .value(60.0))

                .andExpect(jsonPath("$.totals.freeMinutes")
                        .value(600.0))

                .andExpect(jsonPath("$.totals.occupancyRate")
                        .value(9.09));
    }

    @Test
    void shouldIsolateOccupancyBetweenTenants()
            throws Exception {

        createPendingBooking(tenantB);

        LocalDate dateB = bookingDate(tenantB);

        insertBlock(

                tenantB,

                null,

                localInstant(dateB, 10, 0),

                localInstant(dateB, 11, 0)
        );

        requestAsTenantA(OCCUPANCY_ENDPOINT)

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.professionalCount")
                        .value(1))

                .andExpect(jsonPath("$.totals.blockedMinutes")
                        .value(0.0))

                .andExpect(jsonPath("$.totals.reservedMinutes")
                        .value(0.0))

                .andExpect(jsonPath("$.totals.freeMinutes")
                        .value(720.0));

        from = dateB;

        to = dateB;

        requestAsTenantB(OCCUPANCY_ENDPOINT)

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.totals.blockedMinutes")
                        .value(60.0))

                .andExpect(jsonPath("$.totals.reservedMinutes")
                        .value(60.0))

                .andExpect(jsonPath("$.totals.freeMinutes")
                        .value(600.0));
    }

    @Test
    void shouldFilterOccupancyByProfessional()
            throws Exception {

        mvc.perform(

                        dashboardRequest(OCCUPANCY_ENDPOINT)

                                .with(readerAIdentity())

                                .param(
                                        "professionalId",
                                        tenantA.professionalId().toString()
                                )

                ).andExpect(status().isOk())

                .andExpect(jsonPath("$.professionalCount")
                        .value(1))

                .andExpect(jsonPath("$.totals.grossCapacityMinutes")
                        .value(720.0));
    }

    @Test
    void shouldNotExposeForeignProfessionalOccupancy()
            throws Exception {

        createPendingBooking(tenantB);

        mvc.perform(

                        dashboardRequest(OCCUPANCY_ENDPOINT)

                                .with(readerAIdentity())

                                .param(
                                        "professionalId",
                                        tenantB.professionalId().toString()
                                )

                ).andExpect(status().isOk())

                .andExpect(jsonPath("$.professionalCount")
                        .value(0))

                .andExpect(jsonPath("$.professionals.length()")
                        .value(0))

                .andExpect(jsonPath("$.totals.grossCapacityMinutes")
                        .value(0.0))

                .andExpect(jsonPath("$.totals.occupiedMinutes")
                        .value(0.0));
    }

    @Test
    void shouldReturnEmptyForUnknownProfessional()
            throws Exception {

        mvc.perform(

                        dashboardRequest(OCCUPANCY_ENDPOINT)

                                .with(readerAIdentity())

                                .param(
                                        "professionalId",
                                        UUID.randomUUID().toString()
                                )

                ).andExpect(status().isOk())

                .andExpect(jsonPath("$.professionalCount")
                        .value(0))

                .andExpect(jsonPath("$.totals.netCapacityMinutes")
                        .value(0.0));
    }

    @Test
    void shouldReturnZeroCapacityWithoutWorkingHours()
            throws Exception {

        from = from.plusDays(1);

        to = from;

        requestAsTenantA(OCCUPANCY_ENDPOINT)

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.professionalCount")
                        .value(1))

                .andExpect(jsonPath("$.totals.grossCapacityMinutes")
                        .value(0.0))

                .andExpect(jsonPath("$.totals.blockedMinutes")
                        .value(0.0))

                .andExpect(jsonPath("$.totals.netCapacityMinutes")
                        .value(0.0))

                .andExpect(jsonPath("$.totals.reservedMinutes")
                        .value(0.0))

                .andExpect(jsonPath("$.totals.completedMinutes")
                        .value(0.0))

                .andExpect(jsonPath("$.totals.occupiedMinutes")
                        .value(0.0))

                .andExpect(jsonPath("$.totals.freeMinutes")
                        .value(0.0))

                .andExpect(jsonPath("$.totals.occupancyRate")
                        .hasJsonPath())

                .andExpect(jsonPath("$.totals.occupancyRate")
                        .value(nullValue()));
    }

    @Test
    void shouldRejectHistoricalCapacityProjection()
            throws Exception {

        from = LocalDate.now(DASHBOARD_ZONE)
                .minusDays(1);

        to = from;

        requestAsTenantA(OCCUPANCY_ENDPOINT)

                .andExpect(status().isBadRequest());
    }

    @Test
    void shouldRejectProjectionAboveNinetyDays()
            throws Exception {

        from = LocalDate.now(DASHBOARD_ZONE)
                .plusDays(91);

        to = from;

        requestAsTenantA(OCCUPANCY_ENDPOINT)

                .andExpect(status().isBadRequest());
    }
}
