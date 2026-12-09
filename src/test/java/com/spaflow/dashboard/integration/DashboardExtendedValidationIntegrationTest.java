package com.spaflow.dashboard.integration;

import com.spaflow.dashboard.support.DashboardIntegrationTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class DashboardExtendedValidationIntegrationTest
        extends DashboardIntegrationTestSupport {

    private static final List<String> PERIOD_ENDPOINTS =
            List.of(
                    "/api/v1/dashboard/financial",
                    "/api/v1/dashboard/financial/trend",
                    "/api/v1/dashboard/financial/payment-methods",
                    "/api/v1/dashboard/services/performance",
                    "/api/v1/dashboard/professionals/performance",
                    "/api/v1/dashboard/customers/summary",
                    "/api/v1/dashboard/bookings/demand"
            );

    private static final List<String> FILTER_ENDPOINTS =
            List.of(
                    "/api/v1/dashboard/services/performance",
                    "/api/v1/dashboard/professionals/performance",
                    "/api/v1/dashboard/bookings/demand"
            );

    @BeforeEach
    void grantDashboardPermissions() {

        grantNotificationPermission(
                readerA,
                tenantA.tenantId(),
                "tenant.dashboard.financial.read"
        );

        grantNotificationPermission(
                readerA,
                tenantA.tenantId(),
                "tenant.dashboard.performance.read"
        );
    }

    @Test
    void shouldRejectMissingFromDate()
            throws Exception {

        for (String endpoint : PERIOD_ENDPOINTS) {

            mvc.perform(

                    get(endpoint)

                            .param("to", to.toString())

                            .with(readerAIdentity())

            ).andExpect(status().isBadRequest());
        }
    }

    @Test
    void shouldRejectMissingToDate()
            throws Exception {

        for (String endpoint : PERIOD_ENDPOINTS) {

            mvc.perform(

                    get(endpoint)

                            .param("from", from.toString())

                            .with(readerAIdentity())

            ).andExpect(status().isBadRequest());
        }
    }

    @Test
    void shouldRejectInvertedPeriods()
            throws Exception {

        for (String endpoint : PERIOD_ENDPOINTS) {

            mvc.perform(

                    get(endpoint)

                            .param("from", to.toString())

                            .param("to", from.toString())

                            .with(readerAIdentity())

            ).andExpect(status().isBadRequest());
        }
    }

    @Test
    void shouldRejectPeriodsLongerThanMaximum()
            throws Exception {

        for (String endpoint : PERIOD_ENDPOINTS) {

            mvc.perform(

                    get(endpoint)

                            .param("from", from.toString())

                            .param(
                                    "to",
                                    from.plusDays(366)
                                            .toString()
                            )

                            .with(readerAIdentity())

            ).andExpect(status().isBadRequest());
        }
    }

    @Test
    void shouldRejectInvalidDateFormat()
            throws Exception {

        for (String endpoint : PERIOD_ENDPOINTS) {

            mvc.perform(

                    get(endpoint)

                            .param("from", "invalid-date")

                            .param("to", to.toString())

                            .with(readerAIdentity())

            ).andExpect(status().isBadRequest());
        }
    }

    @Test
    void shouldRejectInvalidProfessionalIdentifier()
            throws Exception {

        for (String endpoint : FILTER_ENDPOINTS) {

            mvc.perform(

                    dashboardRequest(endpoint)

                            .param(
                                    "professionalId",
                                    "invalid-uuid"
                            )

                            .with(readerAIdentity())

            ).andExpect(status().isBadRequest());
        }
    }

    @Test
    void shouldRejectInvalidServiceIdentifier()
            throws Exception {

        for (String endpoint : FILTER_ENDPOINTS) {

            mvc.perform(

                    dashboardRequest(endpoint)

                            .param(
                                    "serviceId",
                                    "invalid-uuid"
                            )

                            .with(readerAIdentity())

            ).andExpect(status().isBadRequest());
        }
    }

    @Test
    void shouldRejectUnsupportedFinancialGranularity()
            throws Exception {

        mvc.perform(

                dashboardRequest(
                        "/api/v1/dashboard/financial/trend"
                )

                        .param("granularity", "INVALID")

                        .with(readerAIdentity())

        ).andExpect(status().isBadRequest());
    }

    @Test
    void shouldAcceptSingleDayPeriods()
            throws Exception {

        for (String endpoint : PERIOD_ENDPOINTS) {

            mvc.perform(

                    get(endpoint)

                            .param("from", from.toString())

                            .param("to", from.toString())

                            .with(readerAIdentity())

            ).andExpect(status().isOk());
        }
    }

    @Test
    void shouldAllowReceivablesWithoutPeriod()
            throws Exception {

        mvc.perform(

                get("/api/v1/dashboard/financial/receivables")

                        .with(readerAIdentity())

        ).andExpect(status().isOk());
    }
}
