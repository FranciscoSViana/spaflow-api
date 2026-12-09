package com.spaflow.dashboard.integration;

import com.spaflow.dashboard.support.DashboardIntegrationTestSupport;
import com.spaflow.financial.application.port.in.FinancialUseCase;
import com.spaflow.financial.domain.model.Money;
import com.spaflow.financial.domain.model.PaymentMethod;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class RevenuePerformanceIntegrationTest
        extends DashboardIntegrationTestSupport {

    private static final String SERVICES =
            "/api/v1/dashboard/financial/services";

    private static final String PROFESSIONALS =
            "/api/v1/dashboard/financial/professionals";

    private static final String FINANCIAL_PERMISSION =
            "tenant.dashboard.financial.read";

    private static final String PERFORMANCE_PERMISSION =
            "tenant.dashboard.performance.read";

    @Autowired
    private FinancialUseCase financial;

    private Instant movementTime;

    @BeforeEach
    void initializeRevenuePerformance() {

        movementTime = Instant.now();

        from = movementTime

                .atZone(DASHBOARD_ZONE)

                .toLocalDate();

        to = from;
    }

    @Test
    void shouldRejectUnauthenticatedRequests()
            throws Exception {

        mvc.perform(dashboardRequest(SERVICES))

                .andExpect(status().isUnauthorized());

        mvc.perform(dashboardRequest(PROFESSIONALS))

                .andExpect(status().isUnauthorized());
    }

    @Test
    void shouldRejectRequestsWithoutFinancialPermission()
            throws Exception {

        requestAsTenantA(SERVICES)

                .andExpect(status().isForbidden());

        requestAsTenantA(PROFESSIONALS)

                .andExpect(status().isForbidden());
    }

    @Test
    void shouldNotExposeRevenueWithPerformancePermission()
            throws Exception {

        grantNotificationPermission(

                readerA,

                tenantA.tenantId(),

                PERFORMANCE_PERMISSION
        );

        requestAsTenantA(SERVICES)

                .andExpect(status().isForbidden());

        requestAsTenantA(PROFESSIONALS)

                .andExpect(status().isForbidden());
    }

    @Test
    void shouldReturnEmptyServiceRevenue()
            throws Exception {

        grantFinancialPermissions();

        requestAsTenantA(SERVICES)

                .andExpect(status().isOk())

                .andExpect(header().string(
                        "Cache-Control",
                        "no-store"
                ))

                .andExpect(jsonPath("$.itemCount")
                        .value(0))

                .andExpect(jsonPath("$.dimension")
                        .value("SERVICE"))

                .andExpect(jsonPath("$.totals.grossReceipts")
                        .value(0.0))

                .andExpect(jsonPath("$.totals.netReceipts")
                        .value(0.0))

                .andExpect(jsonPath(
                        "$.totals.averageReceivedTicket"
                ).hasJsonPath())

                .andExpect(jsonPath(
                        "$.totals.averageReceivedTicket"
                ).value(nullValue()));
    }

    @Test
    void shouldReturnEmptyProfessionalRevenue()
            throws Exception {

        grantFinancialPermissions();

        requestAsTenantA(PROFESSIONALS)

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.dimension")
                        .value("PROFESSIONAL"))

                .andExpect(jsonPath("$.itemCount")
                        .value(0));
    }

    @Test
    void shouldSummarizeRevenueByService()
            throws Exception {

        grantFinancialPermissions();

        createScenario(tenantA, managerA);

        requestAsTenantA(SERVICES)

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.currency")
                        .value("BRL"))

                .andExpect(jsonPath("$.accountingBasis")
                        .value("CASH"))

                .andExpect(jsonPath("$.itemCount")
                        .value(1))

                .andExpect(jsonPath("$.items[0].id")
                        .value(tenantA.serviceId().toString()))

                .andExpect(jsonPath(
                        "$.items[0].metrics.grossReceipts"
                ).value(150.0))

                .andExpect(jsonPath(
                        "$.items[0].metrics.refunds"
                ).value(25.0))

                .andExpect(jsonPath(
                        "$.items[0].metrics.netReceipts"
                ).value(125.0));
    }

    @Test
    void shouldSummarizeRevenueByProfessional()
            throws Exception {

        grantFinancialPermissions();

        createScenario(tenantA, managerA);

        requestAsTenantA(PROFESSIONALS)

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.itemCount")
                        .value(1))

                .andExpect(jsonPath("$.items[0].id")
                        .value(
                                tenantA.professionalId()
                                        .toString()
                        ))

                .andExpect(jsonPath("$.totals.grossReceipts")
                        .value(150.0))

                .andExpect(jsonPath("$.totals.refunds")
                        .value(25.0))

                .andExpect(jsonPath("$.totals.netReceipts")
                        .value(125.0));
    }

    @Test
    void shouldCountMultiplePaymentsAsOnePaidAppointment()
            throws Exception {

        grantFinancialPermissions();

        createScenario(tenantA, managerA);

        requestAsTenantA(SERVICES)

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.totals.paymentCount")
                        .value(2))

                .andExpect(jsonPath("$.totals.refundCount")
                        .value(2))

                .andExpect(jsonPath("$.totals.paidAppointments")
                        .value(1))

                .andExpect(jsonPath(
                        "$.totals.averageReceivedTicket"
                ).value(150.0));
    }

    @Test
    void shouldNotMultiplyPaymentsWhenRefundsExist()
            throws Exception {

        grantFinancialPermissions();

        createScenario(tenantA, managerA);

        requestAsTenantA(SERVICES)

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.totals.grossReceipts")
                        .value(150.0))

                .andExpect(jsonPath("$.totals.refunds")
                        .value(25.0))

                .andExpect(jsonPath("$.totals.netReceipts")
                        .value(125.0));
    }

    @Test
    void shouldIsolateRevenueBetweenTenants()
            throws Exception {

        grantFinancialPermissions();

        createScenario(tenantB, managerB);

        requestAsTenantA(SERVICES)

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.itemCount")
                        .value(0));

        requestAsTenantB(SERVICES)

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.totals.netReceipts")
                        .value(125.0));

        requestAsTenantA(PROFESSIONALS)

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.itemCount")
                        .value(0));
    }

    @Test
    void shouldExcludeForeignServiceFilter()
            throws Exception {

        grantFinancialPermissions();

        createScenario(tenantA, managerA);

        mvc.perform(

                        dashboardRequest(SERVICES)

                                .param(
                                        "serviceId",
                                        tenantB.serviceId()
                                                .toString()
                                )

                                .with(readerAIdentity())
                )

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.itemCount")
                        .value(0));
    }

    @Test
    void shouldExcludeForeignProfessionalFilter()
            throws Exception {

        grantFinancialPermissions();

        createScenario(tenantA, managerA);

        mvc.perform(

                        dashboardRequest(PROFESSIONALS)

                                .param(
                                        "professionalId",
                                        tenantB.professionalId()
                                                .toString()
                                )

                                .with(readerAIdentity())
                )

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.itemCount")
                        .value(0));
    }

    @Test
    void shouldExcludeMovementsOutsidePeriod()
            throws Exception {

        grantFinancialPermissions();

        createScenario(tenantA, managerA);

        from = from.minusDays(1);

        to = from;

        requestAsTenantA(SERVICES)

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.itemCount")
                        .value(0));
    }

    @Test
    void shouldRejectInvertedPeriod()
            throws Exception {

        grantFinancialPermissions();

        from = to.plusDays(1);

        requestAsTenantA(SERVICES)

                .andExpect(status().isBadRequest());
    }

    @Test
    void shouldRejectPeriodLongerThan366Days()
            throws Exception {

        grantFinancialPermissions();

        to = from.plusDays(366);

        requestAsTenantA(PROFESSIONALS)

                .andExpect(status().isBadRequest());
    }

    @Test
    void shouldRejectInvalidServiceIdentifier()
            throws Exception {

        grantFinancialPermissions();

        mvc.perform(

                        dashboardRequest(SERVICES)

                                .param(
                                        "serviceId",
                                        "invalid-uuid"
                                )

                                .with(readerAIdentity())
                )

                .andExpect(status().isBadRequest());
    }

    private void grantFinancialPermissions() {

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

    private void createScenario(

            Fixture fixture,

            UUID actorId

    ) throws Exception {

        UUID bookingId = createPendingBooking(fixture);

        int updated = jdbc.update(

                """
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

        UUID firstPayment = registerPayment(

                fixture,

                actorId,

                receivableId,

                "100.00"
        );

        registerPayment(

                fixture,

                actorId,

                receivableId,

                "50.00"
        );

        registerRefund(

                fixture,

                actorId,

                firstPayment,

                "10.00"
        );

        registerRefund(

                fixture,

                actorId,

                firstPayment,

                "15.00"
        );
    }

    private UUID registerPayment(

            Fixture fixture,

            UUID actorId,

            UUID receivableId,

            String amount

    ) {

        var result = financial.registerPayment(

                new FinancialUseCase.PaymentCommand(

                        fixture.tenantId(),

                        receivableId,

                        actorId,

                        Money.of(new BigDecimal(amount)),

                        PaymentMethod.PIX,

                        "Revenue performance integration",

                        movementTime,

                        UUID.randomUUID().toString()
                )
        );

        assertThat(result.replayed()).isFalse();

        return result.value().id();
    }

    private void registerRefund(

            Fixture fixture,

            UUID actorId,

            UUID paymentId,

            String amount

    ) {

        var result = financial.registerRefund(

                new FinancialUseCase.RefundCommand(

                        fixture.tenantId(),

                        paymentId,

                        actorId,

                        Money.of(new BigDecimal(amount)),

                        "Revenue performance refund",

                        movementTime,

                        UUID.randomUUID().toString()
                )
        );

        assertThat(result.replayed()).isFalse();
    }
}
