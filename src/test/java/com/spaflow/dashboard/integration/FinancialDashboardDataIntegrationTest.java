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
import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class FinancialDashboardDataIntegrationTest
        extends DashboardIntegrationTestSupport {

    private static final String FINANCIAL =
            "/api/v1/dashboard/financial";

    private static final String RECEIVABLES =
            "/api/v1/dashboard/financial/receivables";

    private static final String TREND =
            "/api/v1/dashboard/financial/trend";

    private static final String METHODS =
            "/api/v1/dashboard/financial/payment-methods";

    private static final String PERMISSION =
            "tenant.dashboard.financial.read";

    @Autowired
    private FinancialUseCase financial;

    private Instant movementTime;

    @BeforeEach
    void initializeFinancialDashboard() {

        grantNotificationPermission(
                readerA,
                tenantA.tenantId(),
                PERMISSION
        );

        grantNotificationPermission(
                readerB,
                tenantB.tenantId(),
                PERMISSION
        );

        movementTime = Instant.now();

        from = movementTime
                .atZone(DASHBOARD_ZONE)
                .toLocalDate();

        to = from;
    }

    @Test
    void shouldReturnZeroFinancialIndicatorsWithoutMovements()
            throws Exception {

        requestAsTenantA(FINANCIAL)

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.accountingBasis")
                        .value("CASH"))

                .andExpect(jsonPath("$.financial.grossReceipts")
                        .value(0.0))

                .andExpect(jsonPath("$.financial.customerRefunds")
                        .value(0.0))

                .andExpect(jsonPath("$.financial.netReceipts")
                        .value(0.0))

                .andExpect(jsonPath("$.financial.netCashFlow")
                        .value(0.0));
    }

    @Test
    void shouldSummarizePartialPayment()
            throws Exception {

        UUID receivableId = createReceivable(tenantA);

        registerPayment(
                tenantA,
                managerA,
                receivableId,
                "100.00"
        );

        requestAsTenantA(FINANCIAL)

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.financial.grossReceipts")
                        .value(100.0))

                .andExpect(jsonPath("$.financial.customerRefunds")
                        .value(0.0))

                .andExpect(jsonPath("$.financial.netReceipts")
                        .value(100.0))

                .andExpect(jsonPath("$.financial.netCashFlow")
                        .value(100.0));
    }

    @Test
    void shouldSummarizeFullPayment()
            throws Exception {

        UUID receivableId = createReceivable(tenantA);

        registerPayment(
                tenantA,
                managerA,
                receivableId,
                "150.00"
        );

        requestAsTenantA(RECEIVABLES)

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.totalCount")
                        .value(1))

                .andExpect(jsonPath("$.paidCount")
                        .value(1))

                .andExpect(jsonPath("$.outstandingAmount")
                        .value(0.0))

                .andExpect(jsonPath("$.netPaidAmount")
                        .value(150.0));
    }

    @Test
    void shouldDeductPartialRefundFromNetReceipts()
            throws Exception {

        UUID receivableId = createReceivable(tenantA);

        UUID paymentId = registerPayment(
                tenantA,
                managerA,
                receivableId,
                "100.00"
        );

        registerRefund(
                tenantA,
                managerA,
                paymentId,
                "25.00"
        );

        requestAsTenantA(FINANCIAL)

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.financial.grossReceipts")
                        .value(100.0))

                .andExpect(jsonPath("$.financial.customerRefunds")
                        .value(25.0))

                .andExpect(jsonPath("$.financial.netReceipts")
                        .value(75.0))

                .andExpect(jsonPath("$.financial.netCashFlow")
                        .value(75.0));
    }

    @Test
    void shouldReturnZeroNetReceiptsAfterFullRefund()
            throws Exception {

        UUID receivableId = createReceivable(tenantA);

        UUID paymentId = registerPayment(
                tenantA,
                managerA,
                receivableId,
                "100.00"
        );

        registerRefund(
                tenantA,
                managerA,
                paymentId,
                "100.00"
        );

        requestAsTenantA(FINANCIAL)

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.financial.grossReceipts")
                        .value(100.0))

                .andExpect(jsonPath("$.financial.customerRefunds")
                        .value(100.0))

                .andExpect(jsonPath("$.financial.netReceipts")
                        .value(0.0))

                .andExpect(jsonPath("$.financial.netCashFlow")
                        .value(0.0));
    }

    @Test
    void shouldSummarizeDiscountPaymentAndRefund()
            throws Exception {

        createDiscountedScenario();

        requestAsTenantA(RECEIVABLES)

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.totalCount")
                        .value(1))

                .andExpect(jsonPath("$.partiallyPaidCount")
                        .value(1))

                .andExpect(jsonPath("$.originalAmount")
                        .value(150.0))

                .andExpect(jsonPath("$.discountAmount")
                        .value(20.0))

                .andExpect(jsonPath("$.netContractedAmount")
                        .value(130.0))

                .andExpect(jsonPath("$.grossPaidAmount")
                        .value(100.0))

                .andExpect(jsonPath("$.refundedAmount")
                        .value(25.0))

                .andExpect(jsonPath("$.netPaidAmount")
                        .value(75.0))

                .andExpect(jsonPath("$.outstandingAmount")
                        .value(55.0));
    }

    @Test
    void shouldSummarizeOpenReceivableWithoutPayment()
            throws Exception {

        createReceivable(tenantA);

        requestAsTenantA(RECEIVABLES)

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.openCount")
                        .value(1))

                .andExpect(jsonPath("$.outstandingCount")
                        .value(1))

                .andExpect(jsonPath("$.originalAmount")
                        .value(150.0))

                .andExpect(jsonPath("$.netPaidAmount")
                        .value(0.0))

                .andExpect(jsonPath("$.outstandingAmount")
                        .value(150.0));
    }

    @Test
    void shouldSummarizePaymentMethods()
            throws Exception {

        createDiscountedScenario();

        requestAsTenantA(METHODS)

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.grossReceipts")
                        .value(100.0))

                .andExpect(jsonPath("$.refunds")
                        .value(25.0))

                .andExpect(jsonPath("$.netReceipts")
                        .value(75.0))

                .andExpect(jsonPath("$.methods.length()")
                        .value(1))

                .andExpect(jsonPath("$.methods[0].method")
                        .value("PIX"))

                .andExpect(jsonPath("$.methods[0].paymentCount")
                        .value(1))

                .andExpect(jsonPath("$.methods[0].refundCount")
                        .value(1))

                .andExpect(jsonPath("$.methods[0].grossReceipts")
                        .value(100.0))

                .andExpect(jsonPath("$.methods[0].netReceipts")
                        .value(75.0))

                .andExpect(jsonPath("$.methods[0].averagePaymentAmount")
                        .value(100.0))

                .andExpect(jsonPath("$.methods[0].grossReceiptShare")
                        .value(100.0));
    }

    @Test
    void shouldSummarizeDailyFinancialTrend()
            throws Exception {

        createDiscountedScenario();

        mvc.perform(
                        dashboardRequest(TREND)

                                .param("granularity", "DAY")

                                .with(readerAIdentity())
                )

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.points.length()")
                        .value(1))

                .andExpect(jsonPath("$.points[0].grossReceipts")
                        .value(100.0))

                .andExpect(jsonPath("$.points[0].customerRefunds")
                        .value(25.0))

                .andExpect(jsonPath("$.points[0].netReceipts")
                        .value(75.0))

                .andExpect(jsonPath("$.points[0].netCashFlow")
                        .value(75.0));
    }

    @Test
    void shouldFillMissingDailyFinancialBuckets()
            throws Exception {

        createDiscountedScenario();

        LocalDate movementDate = from;

        from = movementDate.minusDays(1);

        to = movementDate.plusDays(1);

        mvc.perform(
                        dashboardRequest(TREND)

                                .param("granularity", "DAY")

                                .with(readerAIdentity())
                )

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.points.length()")
                        .value(3))

                .andExpect(jsonPath("$.points[0].netReceipts")
                        .value(0.0))

                .andExpect(jsonPath("$.points[1].netReceipts")
                        .value(75.0))

                .andExpect(jsonPath("$.points[2].netReceipts")
                        .value(0.0));
    }

    @Test
    void shouldExcludeMovementsOutsideRequestedPeriod()
            throws Exception {

        createDiscountedScenario();

        from = from.minusDays(1);

        to = from;

        requestAsTenantA(FINANCIAL)

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.financial.grossReceipts")
                        .value(0.0))

                .andExpect(jsonPath("$.financial.customerRefunds")
                        .value(0.0))

                .andExpect(jsonPath("$.financial.netCashFlow")
                        .value(0.0));
    }

    @Test
    void shouldIsolateCashFlowBetweenTenants()
            throws Exception {

        UUID receivableA = createReceivable(tenantA);

        UUID receivableB = createReceivable(tenantB);

        registerPayment(
                tenantA,
                managerA,
                receivableA,
                "100.00"
        );

        registerPayment(
                tenantB,
                managerB,
                receivableB,
                "50.00"
        );

        requestAsTenantA(FINANCIAL)

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.financial.grossReceipts")
                        .value(100.0));

        requestAsTenantB(FINANCIAL)

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.financial.grossReceipts")
                        .value(50.0));
    }

    @Test
    void shouldIsolateReceivablesBetweenTenants()
            throws Exception {

        createDiscountedScenario();

        createReceivable(tenantB);

        requestAsTenantA(RECEIVABLES)

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.totalCount")
                        .value(1))

                .andExpect(jsonPath("$.outstandingAmount")
                        .value(55.0));

        requestAsTenantB(RECEIVABLES)

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.totalCount")
                        .value(1))

                .andExpect(jsonPath("$.outstandingAmount")
                        .value(150.0));
    }

    @Test
    void shouldIsolatePaymentMethodsBetweenTenants()
            throws Exception {

        UUID receivableId = createReceivable(tenantB);

        registerPayment(
                tenantB,
                managerB,
                receivableId,
                "80.00"
        );

        requestAsTenantA(METHODS)

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.grossReceipts")
                        .value(0.0))

                .andExpect(jsonPath("$.methods.length()")
                        .value(0));

        requestAsTenantB(METHODS)

                .andExpect(status().isOk())

                .andExpect(jsonPath("$.grossReceipts")
                        .value(80.0));
    }

    private UUID createReceivable(Fixture fixture)
            throws Exception {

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

        return financial.createReceivable(
                fixture.tenantId(),
                bookingId
        ).value().id();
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
                        money(amount),
                        PaymentMethod.PIX,
                        "Dashboard integration test",
                        movementTime,
                        key()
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
                        money(amount),
                        "Dashboard integration refund",
                        movementTime,
                        key()
                )
        );

        assertThat(result.replayed()).isFalse();
    }

    private void createDiscountedScenario()
            throws Exception {

        UUID receivableId = createReceivable(tenantA);

        financial.applyDiscount(
                new FinancialUseCase.DiscountCommand(
                        tenantA.tenantId(),
                        receivableId,
                        managerA,
                        money("20.00"),
                        "Dashboard integration discount",
                        key()
                )
        );

        UUID paymentId = registerPayment(
                tenantA,
                managerA,
                receivableId,
                "100.00"
        );

        registerRefund(
                tenantA,
                managerA,
                paymentId,
                "25.00"
        );
    }

    private Money money(String amount) {

        return Money.of(new BigDecimal(amount));
    }

    private String key() {

        return UUID.randomUUID().toString();
    }
}
