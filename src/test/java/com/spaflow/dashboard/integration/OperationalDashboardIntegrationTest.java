package com.spaflow.dashboard.integration;

import com.spaflow.dashboard.support.DashboardIntegrationTestSupport;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class OperationalDashboardIntegrationTest
        extends DashboardIntegrationTestSupport {

    @Test
    void shouldReturnEmptyDashboard() throws Exception {

        requestAsTenantA(OPERATIONAL_ENDPOINT)

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.timezone")
                        .value(DASHBOARD_ZONE.getId()))

                .andExpect(jsonPath("$.generatedAt")
                        .isNotEmpty())

                .andExpect(jsonPath("$.bookings.total")
                        .value(0))

                .andExpect(jsonPath("$.bookings.pendingConfirmation")
                        .value(0))

                .andExpect(jsonPath("$.bookings.confirmed")
                        .value(0))

                .andExpect(jsonPath("$.bookings.completed")
                        .value(0))

                .andExpect(jsonPath("$.bookings.cancelled")
                        .value(0))

                .andExpect(jsonPath("$.bookings.noShow")
                        .value(0))

                .andExpect(jsonPath("$.bookings.expired")
                        .value(0))

                .andExpect(jsonPath("$.bookings.upcoming")
                        .value(0))

                .andExpect(jsonPath("$.bookings.completionRate")
                        .value(0.0));
    }

    @Test
    void shouldCountPendingBooking() throws Exception {

        createPendingBooking(tenantA);

        requestAsTenantA(OPERATIONAL_ENDPOINT)

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.bookings.total")
                        .value(1))

                .andExpect(jsonPath("$.bookings.pendingConfirmation")
                        .value(1))

                .andExpect(jsonPath("$.bookings.confirmed")
                        .value(0))

                .andExpect(jsonPath("$.bookings.upcoming")
                        .value(0));
    }

    @Test
    void shouldIsolateBookingsBetweenTenants()
            throws Exception {

        createPendingBooking(tenantB);

        requestAsTenantA(OPERATIONAL_ENDPOINT)

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.bookings.total")
                        .value(0));

        requestAsTenantB(OPERATIONAL_ENDPOINT)

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.bookings.total")
                        .value(1))

                .andExpect(jsonPath("$.bookings.pendingConfirmation")
                        .value(1));
    }

    @Test
    void shouldFilterByProfessional() throws Exception {

        createPendingBooking(tenantA);

        mvc.perform(

                        dashboardRequest(OPERATIONAL_ENDPOINT)

                                .with(readerAIdentity())

                                .param(
                                        "professionalId",
                                        tenantA.professionalId().toString()
                                )

                ).andExpect(status().isOk())

                .andExpect(jsonPath("$.professionalId")
                        .value(tenantA.professionalId().toString()))

                .andExpect(jsonPath("$.bookings.total")
                        .value(1));
    }

    @Test
    void shouldFilterByService() throws Exception {

        createPendingBooking(tenantA);

        mvc.perform(

                        dashboardRequest(OPERATIONAL_ENDPOINT)

                                .with(readerAIdentity())

                                .param(
                                        "serviceId",
                                        tenantA.serviceId().toString()
                                )

                ).andExpect(status().isOk())

                .andExpect(jsonPath("$.serviceId")
                        .value(tenantA.serviceId().toString()))

                .andExpect(jsonPath("$.bookings.total")
                        .value(1));
    }

    @Test
    void shouldCombineProfessionalAndServiceFilters()
            throws Exception {

        createPendingBooking(tenantA);

        mvc.perform(

                        dashboardRequest(OPERATIONAL_ENDPOINT)

                                .with(readerAIdentity())

                                .param(
                                        "professionalId",
                                        tenantA.professionalId().toString()
                                )

                                .param(
                                        "serviceId",
                                        tenantA.serviceId().toString()
                                )

                ).andExpect(status().isOk())

                .andExpect(jsonPath("$.bookings.total")
                        .value(1));
    }

    @Test
    void shouldNotExposeForeignProfessionalBookings()
            throws Exception {

        createPendingBooking(tenantA);

        createPendingBooking(tenantB);

        mvc.perform(

                        dashboardRequest(OPERATIONAL_ENDPOINT)

                                .with(readerAIdentity())

                                .param(
                                        "professionalId",
                                        tenantB.professionalId().toString()
                                )

                ).andExpect(status().isOk())

                .andExpect(jsonPath("$.bookings.total")
                        .value(0));
    }

    @Test
    void shouldNotExposeForeignServiceBookings()
            throws Exception {

        createPendingBooking(tenantA);

        createPendingBooking(tenantB);

        mvc.perform(

                        dashboardRequest(OPERATIONAL_ENDPOINT)

                                .with(readerAIdentity())

                                .param(
                                        "serviceId",
                                        tenantB.serviceId().toString()
                                )

                ).andExpect(status().isOk())

                .andExpect(jsonPath("$.bookings.total")
                        .value(0));
    }

    @Test
    void shouldReturnZeroForUnknownProfessional()
            throws Exception {

        createPendingBooking(tenantA);

        mvc.perform(

                        dashboardRequest(OPERATIONAL_ENDPOINT)

                                .with(readerAIdentity())

                                .param(
                                        "professionalId",
                                        UUID.randomUUID().toString()
                                )

                ).andExpect(status().isOk())

                .andExpect(jsonPath("$.bookings.total")
                        .value(0));
    }

    @Test
    void shouldExcludeBookingsOutsidePeriod()
            throws Exception {

        createPendingBooking(tenantA);

        from = bookingDate(tenantA).plusDays(1);

        to = from.plusDays(2);

        requestAsTenantA(OPERATIONAL_ENDPOINT)

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.bookings.total")
                        .value(0));
    }

    @Test
    void shouldRejectPeriodAboveMaximum()
            throws Exception {

        to = from.plusDays(366);

        requestAsTenantA(OPERATIONAL_ENDPOINT)

                .andExpect(status().isBadRequest());
    }

    @Test
    void shouldRejectInvalidProfessionalIdentifier()
            throws Exception {

        mvc.perform(

                dashboardRequest(OPERATIONAL_ENDPOINT)

                        .with(readerAIdentity())

                        .param(
                                "professionalId",
                                "invalid-uuid"
                        )

        ).andExpect(status().isBadRequest());
    }
}
