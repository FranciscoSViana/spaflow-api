package com.spaflow.dashboard.integration;

import com.spaflow.dashboard.support.DashboardIntegrationTestSupport;
import org.junit.jupiter.api.Test;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class BookingTrendIntegrationTest
        extends DashboardIntegrationTestSupport {

    @Test
    void shouldReturnDailyEmptyBuckets()
            throws Exception {

        requestAsTenantA(TREND_ENDPOINT)

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.granularity")
                        .value("DAY"))

                .andExpect(jsonPath("$.timezone")
                        .value(DASHBOARD_ZONE.getId()))

                .andExpect(jsonPath("$.points.length()")
                        .value(3))

                .andExpect(jsonPath("$.points[0].from")
                        .value(from.toString()))

                .andExpect(jsonPath("$.points[0].total")
                        .value(0))

                .andExpect(jsonPath("$.points[1].total")
                        .value(0))

                .andExpect(jsonPath("$.points[2].total")
                        .value(0));
    }

    @Test
    void shouldGroupBookingsByLocalDate()
            throws Exception {

        createPendingBooking(tenantA);

        LocalDate bookingDate = bookingDate(tenantA);

        from = bookingDate.minusDays(1);

        to = bookingDate.plusDays(1);

        requestAsTenantA(TREND_ENDPOINT)

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.points.length()")
                        .value(3))

                .andExpect(jsonPath("$.points[0].total")
                        .value(0))

                .andExpect(jsonPath("$.points[1].from")
                        .value(bookingDate.toString()))

                .andExpect(jsonPath("$.points[1].total")
                        .value(1))

                .andExpect(jsonPath("$.points[1].pendingConfirmation")
                        .value(1))

                .andExpect(jsonPath("$.points[2].total")
                        .value(0));
    }

    @Test
    void shouldGroupBookingsByWeek()
            throws Exception {

        createPendingBooking(tenantA);

        LocalDate bookingDate = bookingDate(tenantA);

        from = bookingDate.with(

                TemporalAdjusters.previousOrSame(
                        DayOfWeek.MONDAY
                )
        );

        to = from.plusDays(13);

        mvc.perform(

                        dashboardRequest(TREND_ENDPOINT)

                                .with(readerAIdentity())

                                .param("granularity", "WEEK")

                ).andExpect(status().isOk())

                .andExpect(jsonPath("$.granularity")
                        .value("WEEK"))

                .andExpect(jsonPath("$.points.length()")
                        .value(2))

                .andExpect(jsonPath("$.points[0].from")
                        .value(from.toString()))

                .andExpect(jsonPath("$.points[0].to")
                        .value(from.plusDays(6).toString()))

                .andExpect(jsonPath("$.points[0].total")
                        .value(1))

                .andExpect(jsonPath("$.points[1].total")
                        .value(0));
    }

    @Test
    void shouldGroupBookingsByMonth()
            throws Exception {

        createPendingBooking(tenantA);

        from = bookingDate(tenantA)
                .withDayOfMonth(1);

        to = from.plusMonths(2)
                .minusDays(1);

        mvc.perform(

                        dashboardRequest(TREND_ENDPOINT)

                                .with(readerAIdentity())

                                .param("granularity", "MONTH")

                ).andExpect(status().isOk())

                .andExpect(jsonPath("$.granularity")
                        .value("MONTH"))

                .andExpect(jsonPath("$.points.length()")
                        .value(2))

                .andExpect(jsonPath("$.points[0].from")
                        .value(from.toString()))

                .andExpect(jsonPath("$.points[0].to")
                        .value(
                                from.plusMonths(1)
                                        .minusDays(1)
                                        .toString()
                        ))

                .andExpect(jsonPath("$.points[0].total")
                        .value(1))

                .andExpect(jsonPath("$.points[1].total")
                        .value(0));
    }

    @Test
    void shouldIsolateTenantTrend()
            throws Exception {

        createPendingBooking(tenantB);

        requestAsTenantA(TREND_ENDPOINT)

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.points[0].total")
                        .value(0))

                .andExpect(jsonPath("$.points[1].total")
                        .value(0))

                .andExpect(jsonPath("$.points[2].total")
                        .value(0));

        from = bookingDate(tenantB);

        to = from;

        requestAsTenantB(TREND_ENDPOINT)

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.points[0].total")
                        .value(1));
    }

    @Test
    void shouldFilterTrendByProfessional()
            throws Exception {

        createPendingBooking(tenantA);

        mvc.perform(

                        dashboardRequest(TREND_ENDPOINT)

                                .with(readerAIdentity())

                                .param(
                                        "professionalId",
                                        tenantA.professionalId().toString()
                                )

                ).andExpect(status().isOk())

                .andExpect(jsonPath("$.points[0].total")
                        .value(1));
    }

    @Test
    void shouldFilterTrendByService()
            throws Exception {

        createPendingBooking(tenantA);

        mvc.perform(

                        dashboardRequest(TREND_ENDPOINT)

                                .with(readerAIdentity())

                                .param(
                                        "serviceId",
                                        tenantA.serviceId().toString()
                                )

                ).andExpect(status().isOk())

                .andExpect(jsonPath("$.points[0].total")
                        .value(1));
    }

    @Test
    void shouldNotExposeForeignProfessionalTrend()
            throws Exception {

        createPendingBooking(tenantA);

        createPendingBooking(tenantB);

        mvc.perform(

                        dashboardRequest(TREND_ENDPOINT)

                                .with(readerAIdentity())

                                .param(
                                        "professionalId",
                                        tenantB.professionalId().toString()
                                )

                ).andExpect(status().isOk())

                .andExpect(jsonPath("$.points[0].total")
                        .value(0))

                .andExpect(jsonPath("$.points[1].total")
                        .value(0))

                .andExpect(jsonPath("$.points[2].total")
                        .value(0));
    }

    @Test
    void shouldNotExposeForeignServiceTrend()
            throws Exception {

        createPendingBooking(tenantA);

        createPendingBooking(tenantB);

        mvc.perform(

                        dashboardRequest(TREND_ENDPOINT)

                                .with(readerAIdentity())

                                .param(
                                        "serviceId",
                                        tenantB.serviceId().toString()
                                )

                ).andExpect(status().isOk())

                .andExpect(jsonPath("$.points[0].total")
                        .value(0))

                .andExpect(jsonPath("$.points[1].total")
                        .value(0))

                .andExpect(jsonPath("$.points[2].total")
                        .value(0));
    }

    @Test
    void shouldRejectInvalidGranularity()
            throws Exception {

        mvc.perform(

                dashboardRequest(TREND_ENDPOINT)

                        .with(readerAIdentity())

                        .param("granularity", "YEAR")

        ).andExpect(status().isBadRequest());
    }

    @Test
    void shouldRejectPeriodAboveMaximum()
            throws Exception {

        to = from.plusDays(366);

        requestAsTenantA(TREND_ENDPOINT)

                .andExpect(status().isBadRequest());
    }
}
