package com.spaflow.report.integration;

import com.spaflow.dashboard.support.DashboardIntegrationTestSupport;
import com.spaflow.financial.application.port.in.FinancialExpenseUseCase;
import com.spaflow.financial.application.port.in.FinancialUseCase;
import com.spaflow.financial.domain.model.Money;
import com.spaflow.financial.domain.model.PaymentMethod;
import com.spaflow.report.application.port.in.ReportUseCase;
import com.spaflow.report.domain.model.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class FinancialReconciliationIntegrationTest
        extends DashboardIntegrationTestSupport {

    private static final String DASHBOARD =
            "/api/v1/dashboard/financial";

    private static final String TREND =
            DASHBOARD + "/trend";

    private static final String REPORT =
            "/api/v1/reports/financial";

    private static final String EXPORT =
            REPORT + "/export";

    @Autowired
    private FinancialUseCase financial;

    @Autowired
    private FinancialExpenseUseCase expenses;

    @Autowired
    private ReportUseCase reports;

    private Instant movementTime;

    @BeforeEach
    void configureFinancialPermissions() {

        grantNotificationPermission(
                readerA,
                tenantA.tenantId(),
                "tenant.dashboard.financial.read"
        );

        grantNotificationPermission(
                readerA,
                tenantA.tenantId(),
                "tenant.reports.financial.read"
        );

        movementTime = Instant.now()
                .truncatedTo(ChronoUnit.MICROS);

        from = movementTime
                .atZone(DASHBOARD_ZONE)
                .toLocalDate();

        to = from;
    }

    @Test
    void shouldCalculateNetExpenseInDashboard()
            throws Exception {

        createExpenseScenario(tenantA, managerA);

        requestAsTenantA(DASHBOARD)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.financial.paidExpenses")
                        .value(60.0))
                .andExpect(jsonPath("$.financial.expenseReversals")
                        .value(15.0))
                .andExpect(jsonPath("$.financial.netExpenses")
                        .value(45.0))
                .andExpect(jsonPath("$.financial.netCashFlow")
                        .value(-45.0));
    }

    @Test
    void shouldReturnExpensePaymentAndReversalInReport()
            throws Exception {

        createExpenseScenario(tenantA, managerA);

        requestAsTenantA(REPORT)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements")
                        .value(2));

        mvc.perform(
                        dashboardRequest(REPORT)
                                .param(
                                        "movementType",
                                        "EXPENSE_PAYMENT"
                                )
                                .with(readerAIdentity())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements")
                        .value(1))
                .andExpect(jsonPath("$.items[0].amount")
                        .value(60.0))
                .andExpect(jsonPath("$.items[0].signedAmount")
                        .value(-60.0));

        mvc.perform(
                        dashboardRequest(REPORT)
                                .param(
                                        "movementType",
                                        "EXPENSE_REVERSAL"
                                )
                                .with(readerAIdentity())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements")
                        .value(1))
                .andExpect(jsonPath("$.items[0].amount")
                        .value(15.0))
                .andExpect(jsonPath("$.items[0].signedAmount")
                        .value(15.0));
    }

    @Test
    void shouldReconcileAllFourMovementTypes()
            throws Exception {

        createCustomerScenario(tenantA, managerA);

        createExpenseScenario(tenantA, managerA);

        var result = reports.financial(
                tenantA.tenantId(),
                new FinancialReportFilter(
                        new ReportPeriod(from, to),
                        null,
                        null
                ),
                new ReportPagination(0, 50)
        );

        assertThat(result.totalElements())
                .isEqualTo(4);

        assertThat(result.items())
                .extracting(FinancialReportItem::movementType)
                .containsExactlyInAnyOrder(
                        FinancialMovementType.CUSTOMER_PAYMENT,
                        FinancialMovementType.CUSTOMER_REFUND,
                        FinancialMovementType.EXPENSE_PAYMENT,
                        FinancialMovementType.EXPENSE_REVERSAL
                );

        BigDecimal net = result.items()
                .stream()
                .map(FinancialReportItem::signedAmount)
                .reduce(
                        BigDecimal.ZERO,
                        BigDecimal::add
                );

        assertThat(net)
                .isEqualByComparingTo("30.00");

        requestAsTenantA(DASHBOARD)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.financial.grossReceipts")
                        .value(100.0))
                .andExpect(jsonPath("$.financial.customerRefunds")
                        .value(25.0))
                .andExpect(jsonPath("$.financial.netReceipts")
                        .value(75.0))
                .andExpect(jsonPath("$.financial.netExpenses")
                        .value(45.0))
                .andExpect(jsonPath("$.financial.totalInflows")
                        .value(115.0))
                .andExpect(jsonPath("$.financial.totalOutflows")
                        .value(85.0))
                .andExpect(jsonPath("$.financial.netCashFlow")
                        .value(30.0));
    }

    @Test
    void shouldReconcileDailyFinancialTrend()
            throws Exception {

        createCustomerScenario(tenantA, managerA);

        createExpenseScenario(tenantA, managerA);

        assertFinancialTrend("DAY");
    }

    @Test
    void shouldReconcileWeeklyFinancialTrend()
            throws Exception {

        createCustomerScenario(tenantA, managerA);

        createExpenseScenario(tenantA, managerA);

        assertFinancialTrend("WEEK");
    }

    @Test
    void shouldReconcileMonthlyFinancialTrend()
            throws Exception {

        createCustomerScenario(tenantA, managerA);

        createExpenseScenario(tenantA, managerA);

        assertFinancialTrend("MONTH");
    }

    @Test
    void shouldExcludeForeignTenantExpenses()
            throws Exception {

        createExpenseScenario(tenantB, managerB);

        requestAsTenantA(DASHBOARD)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.financial.paidExpenses")
                        .value(0.0))
                .andExpect(jsonPath("$.financial.expenseReversals")
                        .value(0.0));

        requestAsTenantA(REPORT)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements")
                        .value(0));
    }

    @Test
    void shouldExportAllFourMovementTypes()
            throws Exception {

        createCustomerScenario(tenantA, managerA);

        createExpenseScenario(tenantA, managerA);

        var response = requestAsTenantA(EXPORT)
                .andExpect(status().isOk())
                .andExpect(content()
                        .contentTypeCompatibleWith("text/csv"))
                .andReturn()
                .getResponse();

        String csv = response.getContentAsString(
                StandardCharsets.UTF_8
        );

        assertThat(csv)
                .contains("CUSTOMER_PAYMENT")
                .contains("CUSTOMER_REFUND")
                .contains("EXPENSE_PAYMENT")
                .contains("EXPENSE_REVERSAL")
                .contains("-60,00")
                .contains("-25,00")
                .contains("15,00");

        assertThat(csv.lines().count())
                .isEqualTo(5);
    }

    private void assertFinancialTrend(
            String granularity
    ) throws Exception {

        mvc.perform(
                        dashboardRequest(TREND)
                                .param(
                                        "granularity",
                                        granularity
                                )
                                .with(readerAIdentity())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.points.length()")
                        .value(1))
                .andExpect(jsonPath("$.points[0].grossReceipts")
                        .value(100.0))
                .andExpect(jsonPath("$.points[0].customerRefunds")
                        .value(25.0))
                .andExpect(jsonPath("$.points[0].paidExpenses")
                        .value(60.0))
                .andExpect(jsonPath("$.points[0].expenseReversals")
                        .value(15.0))
                .andExpect(jsonPath("$.points[0].netCashFlow")
                        .value(30.0));
    }

    private void createCustomerScenario(
            Fixture fixture,
            UUID actorId
    ) throws Exception {

        UUID bookingId = createPendingBooking(fixture);

        int affected = jdbc.update("""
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

        assertThat(affected)
                .isEqualTo(1);

        UUID receivableId = financial.createReceivable(
                fixture.tenantId(),
                bookingId
        ).value().id();

        var payment = financial.registerPayment(
                new FinancialUseCase.PaymentCommand(
                        fixture.tenantId(),
                        receivableId,
                        actorId,
                        money("100.00"),
                        PaymentMethod.PIX,
                        "Reconciliation payment",
                        movementTime,
                        key()
                )
        );

        assertThat(payment.replayed())
                .isFalse();

        var refund = financial.registerRefund(
                new FinancialUseCase.RefundCommand(
                        fixture.tenantId(),
                        payment.value().id(),
                        actorId,
                        money("25.00"),
                        "Reconciliation refund",
                        movementTime,
                        key()
                )
        );

        assertThat(refund.replayed())
                .isFalse();
    }

    private void createExpenseScenario(
            Fixture fixture,
            UUID actorId
    ) {

        UUID tenantId = fixture.tenantId();

        UUID categoryId = expenses.createCategory(
                tenantId,
                "Categoria " + key(),
                "Categoria de conciliação"
        ).id();

        UUID expenseId = expenses.createExpense(
                new FinancialExpenseUseCase.CreateExpenseCommand(
                        tenantId,
                        categoryId,
                        actorId,
                        "Despesa de materiais",
                        "Fornecedor de teste",
                        null,
                        null,
                        money("60.00"),
                        from,
                        from,
                        key()
                )
        ).value().id();

        expenses.approveExpense(
                new FinancialExpenseUseCase.ApproveExpenseCommand(
                        tenantId,
                        expenseId,
                        actorId,
                        key()
                )
        );

        UUID paymentId = expenses.registerPayment(
                new FinancialExpenseUseCase.ExpensePaymentCommand(
                        tenantId,
                        expenseId,
                        actorId,
                        money("60.00"),
                        PaymentMethod.PIX,
                        "Pagamento de despesa",
                        movementTime,
                        key()
                )
        ).value().id();

        expenses.registerReversal(
                new FinancialExpenseUseCase.ExpenseReversalCommand(
                        tenantId,
                        paymentId,
                        actorId,
                        money("15.00"),
                        "Reversão parcial",
                        movementTime,
                        key()
                )
        );
    }

    private Money money(String value) {

        return Money.of(new BigDecimal(value));
    }

    private String key() {

        return UUID.randomUUID().toString();
    }
}
