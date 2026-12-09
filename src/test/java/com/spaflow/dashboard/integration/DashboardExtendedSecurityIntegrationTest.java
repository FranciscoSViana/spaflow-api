package com.spaflow.dashboard.integration;

import com.spaflow.dashboard.support.DashboardIntegrationTestSupport;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class DashboardExtendedSecurityIntegrationTest
        extends DashboardIntegrationTestSupport {

    private static final String FINANCIAL_PERMISSION =
            "tenant.dashboard.financial.read";

    private static final String PERFORMANCE_PERMISSION =
            "tenant.dashboard.performance.read";

    private static final List<String> FINANCIAL_ENDPOINTS =
            List.of(
                    "/api/v1/dashboard/financial",
                    "/api/v1/dashboard/financial/trend",
                    "/api/v1/dashboard/financial/receivables",
                    "/api/v1/dashboard/financial/payment-methods"
            );

    private static final List<String> PERFORMANCE_ENDPOINTS =
            List.of(
                    "/api/v1/dashboard/services/performance",
                    "/api/v1/dashboard/professionals/performance",
                    "/api/v1/dashboard/customers/summary",
                    "/api/v1/dashboard/bookings/demand"
            );

    @Test
    void shouldAllowFinancialEndpointsWithExplicitPermission()
            throws Exception {

        grantNotificationPermission(
                readerA,
                tenantA.tenantId(),
                FINANCIAL_PERMISSION
        );

        for (String endpoint : FINANCIAL_ENDPOINTS) {

            requestAsTenantA(endpoint)

                    .andExpect(status().isOk())

                    .andExpect(
                            header().string(
                                    "Cache-Control",
                                    "no-store"
                            )
                    );
        }
    }

    @Test
    void shouldAllowPerformanceEndpointsWithExplicitPermission()
            throws Exception {

        grantNotificationPermission(
                readerA,
                tenantA.tenantId(),
                PERFORMANCE_PERMISSION
        );

        for (String endpoint : PERFORMANCE_ENDPOINTS) {

            requestAsTenantA(endpoint)

                    .andExpect(status().isOk())

                    .andExpect(
                            header().string(
                                    "Cache-Control",
                                    "no-store"
                            )
                    );
        }
    }

    @Test
    void shouldRejectFinancialEndpointsWithoutPermission()
            throws Exception {

        for (String endpoint : FINANCIAL_ENDPOINTS) {

            requestAsTenantA(endpoint)

                    .andExpect(status().isForbidden());
        }
    }

    @Test
    void shouldRejectPerformanceEndpointsWithoutPermission()
            throws Exception {

        for (String endpoint : PERFORMANCE_ENDPOINTS) {

            requestAsTenantA(endpoint)

                    .andExpect(status().isForbidden());
        }
    }

    @Test
    void shouldNotExposeFinancialDataWithPerformancePermission()
            throws Exception {

        grantNotificationPermission(
                readerA,
                tenantA.tenantId(),
                PERFORMANCE_PERMISSION
        );

        for (String endpoint : FINANCIAL_ENDPOINTS) {

            requestAsTenantA(endpoint)

                    .andExpect(status().isForbidden());
        }
    }

    @Test
    void shouldNotGrantPerformanceAccessWithFinancialPermission()
            throws Exception {

        grantNotificationPermission(
                readerA,
                tenantA.tenantId(),
                FINANCIAL_PERMISSION
        );

        for (String endpoint : PERFORMANCE_ENDPOINTS) {

            requestAsTenantA(endpoint)

                    .andExpect(status().isForbidden());
        }
    }

    @Test
    void shouldNotPropagateFinancialPermissionToAnotherTenant()
            throws Exception {

        grantNotificationPermission(
                readerA,
                tenantA.tenantId(),
                FINANCIAL_PERMISSION
        );

        for (String endpoint : FINANCIAL_ENDPOINTS) {

            requestAsTenantB(endpoint)

                    .andExpect(status().isForbidden());
        }
    }

    @Test
    void shouldNotPropagatePerformancePermissionToAnotherTenant()
            throws Exception {

        grantNotificationPermission(
                readerA,
                tenantA.tenantId(),
                PERFORMANCE_PERMISSION
        );

        for (String endpoint : PERFORMANCE_ENDPOINTS) {

            requestAsTenantB(endpoint)

                    .andExpect(status().isForbidden());
        }
    }

    @Test
    void shouldRejectUnauthenticatedFinancialRequests()
            throws Exception {

        for (String endpoint : FINANCIAL_ENDPOINTS) {

            mvc.perform(dashboardRequest(endpoint))

                    .andExpect(status().isUnauthorized());
        }
    }

    @Test
    void shouldRejectUnauthenticatedPerformanceRequests()
            throws Exception {

        for (String endpoint : PERFORMANCE_ENDPOINTS) {

            mvc.perform(dashboardRequest(endpoint))

                    .andExpect(status().isUnauthorized());
        }
    }
}
