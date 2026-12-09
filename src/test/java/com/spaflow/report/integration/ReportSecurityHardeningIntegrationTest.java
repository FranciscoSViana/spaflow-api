package com.spaflow.report.integration;

import com.spaflow.dashboard.support.DashboardIntegrationTestSupport;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ReportSecurityHardeningIntegrationTest
        extends DashboardIntegrationTestSupport {

    private static final String BOOKINGS =
            "/api/v1/reports/bookings";

    private static final String BOOKINGS_EXPORT =
            BOOKINGS + "/export";

    private static final String FINANCIAL =
            "/api/v1/reports/financial";

    private static final String FINANCIAL_EXPORT =
            FINANCIAL + "/export";

    @Test
    void shouldNotAuthorizeReportsWithDashboardPermission()
            throws Exception {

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

        requestAsTenantA(BOOKINGS)
                .andExpect(status().isForbidden());

        requestAsTenantA(BOOKINGS_EXPORT)
                .andExpect(status().isForbidden());

        requestAsTenantA(FINANCIAL)
                .andExpect(status().isForbidden());

        requestAsTenantA(FINANCIAL_EXPORT)
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldNeutralizePersistedServiceFormulaInCsv()
            throws Exception {

        grantOperational();

        UUID bookingId = createPendingBooking(tenantA);

        String formula = "=1+1";

        int affected = jdbc.update("""
                        UPDATE spa_services
                        SET name = ?
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                formula,
                tenantA.tenantId(),
                tenantA.serviceId()
        );

        assertThat(affected).isEqualTo(1);

        var response = requestAsTenantA(BOOKINGS_EXPORT)
                .andExpect(status().isOk())
                .andReturn()
                .getResponse();

        String csv = response.getContentAsString(
                StandardCharsets.UTF_8
        );

        assertThat(csv)
                .contains(bookingId.toString())
                .contains("\"'=1+1\"")
                .doesNotContain(";\"=1+1\";");
    }

    @Test
    void shouldEscapePersistedServiceQuotesInCsv()
            throws Exception {

        grantOperational();

        createPendingBooking(tenantA);

        int affected = jdbc.update("""
                        UPDATE spa_services
                        SET name = ?
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                "Spa \"Premium\";Relaxante",
                tenantA.tenantId(),
                tenantA.serviceId()
        );

        assertThat(affected).isEqualTo(1);

        var response = requestAsTenantA(BOOKINGS_EXPORT)
                .andExpect(status().isOk())
                .andReturn()
                .getResponse();

        String csv = response.getContentAsString(
                StandardCharsets.UTF_8
        );

        assertThat(csv)
                .contains("\"Spa \"\"Premium\"\";Relaxante\"");

        assertThat(csv.lines().count()).isEqualTo(2);
    }

    @Test
    void shouldRejectExcessiveOffset()
            throws Exception {

        grantOperational();

        mvc.perform(
                        dashboardRequest(BOOKINGS)
                                .param("page", "1000")
                                .param("size", "200")
                                .with(readerAIdentity())
                )
                .andExpect(status().isBadRequest());
    }

    @Test
    void shouldRejectNegativePage()
            throws Exception {

        grantOperational();

        mvc.perform(
                        dashboardRequest(BOOKINGS)
                                .param("page", "-1")
                                .with(readerAIdentity())
                )
                .andExpect(status().isBadRequest());
    }

    @Test
    void shouldRejectInvalidBookingStatus()
            throws Exception {

        grantOperational();

        mvc.perform(
                        dashboardRequest(BOOKINGS)
                                .param("status", "INVALID")
                                .with(readerAIdentity())
                )
                .andExpect(status().isBadRequest());
    }

    @Test
    void shouldExcludeForeignCustomerFromReport()
            throws Exception {

        grantOperational();

        createPendingBooking(tenantA);

        UUID foreignBooking = createPendingBooking(tenantB);

        UUID foreignCustomer = jdbc.queryForObject("""
                        SELECT customer_id
                        FROM appointments
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                UUID.class,
                tenantB.tenantId(),
                foreignBooking
        );

        assertThat(foreignCustomer).isNotNull();

        mvc.perform(
                        dashboardRequest(BOOKINGS)
                                .param(
                                        "customerId",
                                        foreignCustomer.toString()
                                )
                                .with(readerAIdentity())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements")
                        .value(0));
    }

    @Test
    void shouldPreserveNoStoreForFinancialExport()
            throws Exception {

        grantNotificationPermission(
                readerA,
                tenantA.tenantId(),
                "tenant.reports.financial.read"
        );

        requestAsTenantA(FINANCIAL_EXPORT)
                .andExpect(status().isOk())
                .andExpect(header().string(
                        "Cache-Control",
                        "no-store"
                ));
    }

    private void grantOperational() {

        grantNotificationPermission(
                readerA,
                tenantA.tenantId(),
                "tenant.reports.operational.read"
        );
    }
}
