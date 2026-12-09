package com.spaflow.report.integration;

import com.spaflow.dashboard.support.DashboardIntegrationTestSupport;
import com.spaflow.financial.application.port.in.FinancialUseCase;
import com.spaflow.financial.domain.model.Money;
import com.spaflow.financial.domain.model.PaymentMethod;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ReportIntegrationTest
        extends DashboardIntegrationTestSupport {

    private static final String BOOKINGS =
            "/api/v1/reports/bookings";

    private static final String BOOKINGS_EXPORT =
            BOOKINGS + "/export";

    private static final String FINANCIAL =
            "/api/v1/reports/financial";

    private static final String FINANCIAL_EXPORT =
            FINANCIAL + "/export";

    private static final String OPERATIONAL_PERMISSION =
            "tenant.reports.operational.read";

    private static final String FINANCIAL_PERMISSION =
            "tenant.reports.financial.read";

    @Autowired
    private FinancialUseCase financial;

    @Test
    void shouldRejectUnauthenticatedRequests()
            throws Exception {

        for (String endpoint : List.of(
                BOOKINGS,
                BOOKINGS_EXPORT,
                FINANCIAL,
                FINANCIAL_EXPORT
        )) {

            mvc.perform(dashboardRequest(endpoint))
                    .andExpect(status().isUnauthorized());
        }
    }

    @Test
    void shouldRejectRequestsWithoutReportPermission()
            throws Exception {

        for (String endpoint : List.of(
                BOOKINGS,
                BOOKINGS_EXPORT,
                FINANCIAL,
                FINANCIAL_EXPORT
        )) {

            requestAsTenantA(endpoint)
                    .andExpect(status().isForbidden());
        }
    }

    @Test
    void shouldSeparateOperationalAndFinancialPermissions()
            throws Exception {

        grantOperational();

        requestAsTenantA(BOOKINGS)
                .andExpect(status().isOk());

        requestAsTenantA(BOOKINGS_EXPORT)
                .andExpect(status().isOk());

        requestAsTenantA(FINANCIAL)
                .andExpect(status().isForbidden());

        requestAsTenantA(FINANCIAL_EXPORT)
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldNotGrantOperationalAccessWithFinancialPermission()
            throws Exception {

        grantFinancial();

        requestAsTenantA(FINANCIAL)
                .andExpect(status().isOk());

        requestAsTenantA(FINANCIAL_EXPORT)
                .andExpect(status().isOk());

        requestAsTenantA(BOOKINGS)
                .andExpect(status().isForbidden());

        requestAsTenantA(BOOKINGS_EXPORT)
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldReturnEmptyBookingPage()
            throws Exception {

        grantOperational();

        requestAsTenantA(BOOKINGS)
                .andExpect(status().isOk())
                .andExpect(header().string(
                        "Cache-Control",
                        "no-store"
                ))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(50))
                .andExpect(jsonPath("$.totalElements").value(0))
                .andExpect(jsonPath("$.totalPages").value(0))
                .andExpect(jsonPath("$.hasNext").value(false))
                .andExpect(jsonPath("$.items.length()").value(0));
    }

    @Test
    void shouldReturnPersistedBooking()
            throws Exception {

        grantOperational();

        UUID bookingId = createPendingBooking(tenantA);

        requestAsTenantA(BOOKINGS)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.totalPages").value(1))
                .andExpect(jsonPath("$.items[0].bookingId")
                        .value(bookingId.toString()))
                .andExpect(jsonPath("$.items[0].status")
                        .value("PENDING_CONFIRMATION"))
                .andExpect(jsonPath("$.items[0].durationMinutes")
                        .value(60));
    }

    @Test
    void shouldExcludeFinancialDataFromOperationalReport()
            throws Exception {

        grantOperational();

        createPendingBooking(tenantA);

        requestAsTenantA(BOOKINGS)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].price")
                        .doesNotHaveJsonPath())
                .andExpect(jsonPath("$.items[0].amount")
                        .doesNotHaveJsonPath())
                .andExpect(jsonPath("$.items[0].email")
                        .doesNotHaveJsonPath())
                .andExpect(jsonPath("$.items[0].phone")
                        .doesNotHaveJsonPath());
    }

    @Test
    void shouldFilterBookingsByStatus()
            throws Exception {

        grantOperational();

        createPendingBooking(tenantA);

        mvc.perform(
                        dashboardRequest(BOOKINGS)
                                .param("status", "CONFIRMED")
                                .with(readerAIdentity())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    void shouldFilterBookingsByService()
            throws Exception {

        grantOperational();

        createPendingBooking(tenantA);

        mvc.perform(
                        dashboardRequest(BOOKINGS)
                                .param(
                                        "serviceId",
                                        tenantA.serviceId().toString()
                                )
                                .with(readerAIdentity())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1));
    }

    @Test
    void shouldExcludeForeignProfessionalFilter()
            throws Exception {

        grantOperational();

        createPendingBooking(tenantA);

        mvc.perform(
                        dashboardRequest(BOOKINGS)
                                .param(
                                        "professionalId",
                                        tenantB.professionalId()
                                                .toString()
                                )
                                .with(readerAIdentity())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    void shouldIsolateBookingReportsBetweenTenants()
            throws Exception {

        grantOperational();

        createPendingBooking(tenantB);

        requestAsTenantA(BOOKINGS)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));

        requestAsTenantB(BOOKINGS)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1));
    }

    @Test
    void shouldReturnEmptyPageBeyondLastPage()
            throws Exception {

        grantOperational();

        createPendingBooking(tenantA);

        mvc.perform(
                        dashboardRequest(BOOKINGS)
                                .param("page", "1")
                                .param("size", "1")
                                .with(readerAIdentity())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items.length()").value(0))
                .andExpect(jsonPath("$.hasNext").value(false));
    }

    @Test
    void shouldRejectExcessivePageSize()
            throws Exception {

        grantOperational();

        mvc.perform(
                        dashboardRequest(BOOKINGS)
                                .param("size", "201")
                                .with(readerAIdentity())
                )
                .andExpect(status().isBadRequest());
    }

    @Test
    void shouldRejectInvertedPeriod()
            throws Exception {

        grantOperational();

        from = to.plusDays(1);

        requestAsTenantA(BOOKINGS)
                .andExpect(status().isBadRequest());

        requestAsTenantA(BOOKINGS_EXPORT)
                .andExpect(status().isBadRequest());
    }

    @Test
    void shouldExportBookingsAsCsv()
            throws Exception {

        grantOperational();

        UUID bookingId = createPendingBooking(tenantA);

        var result = requestAsTenantA(BOOKINGS_EXPORT)
                .andExpect(status().isOk())
                .andExpect(header().string(
                        "Cache-Control",
                        "no-store"
                ))
                .andExpect(header().string(
                        "Content-Disposition",
                        "attachment; filename=\"bookings-report.csv\""
                ))
                .andExpect(content().contentTypeCompatibleWith(
                        "text/csv"
                ))
                .andReturn();

        String csv = result.getResponse().getContentAsString(
                java.nio.charset.StandardCharsets.UTF_8
        );

        assertThat(csv)
                .startsWith("\uFEFFbooking_id;")
                .contains(bookingId.toString())
                .contains("PENDING_CONFIRMATION");
    }

    @Test
    void shouldNotExportForeignBookings()
            throws Exception {

        grantOperational();

        UUID foreignBooking = createPendingBooking(tenantB);

        var result = requestAsTenantA(BOOKINGS_EXPORT)
                .andExpect(status().isOk())
                .andReturn();

        String csv = result.getResponse().getContentAsString(
                java.nio.charset.StandardCharsets.UTF_8
        );

        assertThat(csv)
                .doesNotContain(foreignBooking.toString());
    }

    @Test
    void shouldReturnFinancialPaymentAndRefund()
            throws Exception {

        grantFinancial();

        createFinancialScenario(tenantA, managerA);

        requestAsTenantA(FINANCIAL)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.items.length()").value(2));
    }

    @Test
    void shouldFilterCustomerPayments()
            throws Exception {

        grantFinancial();

        createFinancialScenario(tenantA, managerA);

        mvc.perform(
                        dashboardRequest(FINANCIAL)
                                .param(
                                        "movementType",
                                        "CUSTOMER_PAYMENT"
                                )
                                .with(readerAIdentity())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].amount")
                        .value(100.0))
                .andExpect(jsonPath("$.items[0].signedAmount")
                        .value(100.0));
    }

    @Test
    void shouldReturnNegativeSignedRefund()
            throws Exception {

        grantFinancial();

        createFinancialScenario(tenantA, managerA);

        mvc.perform(
                        dashboardRequest(FINANCIAL)
                                .param(
                                        "movementType",
                                        "CUSTOMER_REFUND"
                                )
                                .with(readerAIdentity())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].amount")
                        .value(25.0))
                .andExpect(jsonPath("$.items[0].signedAmount")
                        .value(-25.0));
    }

    @Test
    void shouldFilterFinancialMovementsByPaymentMethod()
            throws Exception {

        grantFinancial();

        createFinancialScenario(tenantA, managerA);

        mvc.perform(
                        dashboardRequest(FINANCIAL)
                                .param("paymentMethod", "PIX")
                                .with(readerAIdentity())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2));
    }

    @Test
    void shouldIsolateFinancialReportsBetweenTenants()
            throws Exception {

        grantFinancial();

        createFinancialScenario(tenantB, managerB);

        requestAsTenantA(FINANCIAL)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));

        requestAsTenantB(FINANCIAL)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2));
    }

    @Test
    void shouldExportFinancialMovementsAsCsv()
            throws Exception {

        grantFinancial();

        createFinancialScenario(tenantA, managerA);

        var result = requestAsTenantA(FINANCIAL_EXPORT)
                .andExpect(status().isOk())
                .andExpect(header().string(
                        "Content-Disposition",
                        "attachment; filename=\"financial-report.csv\""
                ))
                .andExpect(content().contentTypeCompatibleWith(
                        "text/csv"
                ))
                .andReturn();

        String csv = result.getResponse().getContentAsString(
                java.nio.charset.StandardCharsets.UTF_8
        );

        assertThat(csv)
                .startsWith("\uFEFFmovement_id;")
                .contains("CUSTOMER_PAYMENT")
                .contains("CUSTOMER_REFUND")
                .contains("100,00")
                .contains("-25,00");
    }

    @Test
    void shouldRejectInvalidFinancialMovementType()
            throws Exception {

        grantFinancial();

        mvc.perform(
                        dashboardRequest(FINANCIAL)
                                .param("movementType", "INVALID")
                                .with(readerAIdentity())
                )
                .andExpect(status().isBadRequest());
    }

    @Test
    void shouldRejectInvalidPaymentMethodSyntax()
            throws Exception {

        grantFinancial();

        mvc.perform(
                        dashboardRequest(FINANCIAL)
                                .param("paymentMethod", "' OR 1=1")
                                .with(readerAIdentity())
                )
                .andExpect(status().isBadRequest());
    }

    private void grantOperational() {

        grantNotificationPermission(
                readerA,
                tenantA.tenantId(),
                OPERATIONAL_PERMISSION
        );

        grantNotificationPermission(
                readerB,
                tenantB.tenantId(),
                OPERATIONAL_PERMISSION
        );
    }

    private void grantFinancial() {

        grantNotificationPermission(
                readerA,
                tenantA.tenantId(),
                FINANCIAL_PERMISSION
        );

        grantNotificationPermission(
                readerB,
                tenantB.tenantId(),
                FINANCIAL_PERMISSION
        );
    }

    private void createFinancialScenario(
            Fixture fixture,
            UUID actorId
    ) throws Exception {

        UUID bookingId = createPendingBooking(fixture);

        int updated = jdbc.update("""
                        UPDATE appointments
                        SET status = 'CONFIRMED',
                            updated_at = NOW()
                        WHERE tenant_id = ?
                          AND id = ?
                          AND status = 'PENDING_CONFIRMATION'
                        """,
                fixture.tenantId(),
                bookingId
        );

        assertThat(updated).isEqualTo(1);

        UUID receivableId = financial.createReceivable(
                fixture.tenantId(),
                bookingId
        ).value().id();

        Instant movementTime = Instant.now();

        from = movementTime.atZone(DASHBOARD_ZONE)
                .toLocalDate();

        to = from;

        UUID paymentId = financial.registerPayment(
                new FinancialUseCase.PaymentCommand(
                        fixture.tenantId(),
                        receivableId,
                        actorId,
                        Money.of(new BigDecimal("100.00")),
                        PaymentMethod.PIX,
                        "Report integration payment",
                        movementTime,
                        UUID.randomUUID().toString()
                )
        ).value().id();

        financial.registerRefund(
                new FinancialUseCase.RefundCommand(
                        fixture.tenantId(),
                        paymentId,
                        actorId,
                        Money.of(new BigDecimal("25.00")),
                        "Report integration refund",
                        movementTime,
                        UUID.randomUUID().toString()
                )
        );
    }
}
