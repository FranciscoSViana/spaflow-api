package com.spaflow.financial.integration;

import com.spaflow.financial.application.exception.FinancialApplicationException;
import com.spaflow.financial.adapter.in.web.FinancialRecordResponseMapper;
import com.spaflow.shared.application.port.out.TenantMemberIdentityQueryPort;
import com.spaflow.financial.application.port.in.CashFlowMovementQueryUseCase;
import com.spaflow.financial.application.port.in.CashFlowQueryUseCase;
import com.spaflow.financial.application.port.in.FinancialExpenseUseCase;
import com.spaflow.financial.application.port.in.FinancialExpenseUseCase.ApproveExpenseCommand;
import com.spaflow.financial.application.port.in.FinancialExpenseUseCase.CreateExpenseCommand;
import com.spaflow.financial.application.port.in.FinancialExpenseUseCase.ExpensePaymentCommand;
import com.spaflow.financial.application.port.in.FinancialExpenseUseCase.ExpenseReversalCommand;
import com.spaflow.financial.application.port.in.FinancialUseCase;
import com.spaflow.financial.application.port.in.FinancialUseCase.DiscountCommand;
import com.spaflow.financial.application.port.in.FinancialUseCase.PaymentCommand;
import com.spaflow.financial.application.port.in.FinancialUseCase.RefundCommand;
import com.spaflow.financial.domain.exception.FinancialDomainException;
import com.spaflow.financial.domain.model.*;
import com.spaflow.shared.support.CatalogVisibilityHttpIntegrationTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class CashFlowIntegrationTest
        extends CatalogVisibilityHttpIntegrationTestSupport {

    @Autowired
    private FinancialUseCase financial;

    @Autowired
    private FinancialExpenseUseCase expenses;

    @Autowired
    private CashFlowQueryUseCase cashFlow;

    @Autowired
    private CashFlowMovementQueryUseCase movements;

    @Autowired
    private FinancialRecordResponseMapper responseMapper;

    @Autowired
    private TenantMemberIdentityQueryPort memberIdentities;

    @Test
    void shouldResolveAllFourMovementNumbersAndReferencesWithinTenant() throws Exception {
        Instant from = start();
        populateAllSources(tenantA, managerA, from);
        populateAllSources(tenantB, managerB, from);

        var page = movements.findMovements(tenantA.tenantId(), from,
                from.plusSeconds(60), null, 0, 20);
        var response = responseMapper.cashFlowMovementResponsePage(tenantA.tenantId(), page);

        assertEquals(4, response.content().size());
        assertEquals(page.page(), response.page());
        assertEquals(page.size(), response.size());
        assertEquals(page.hasNext(), response.hasNext());
        for (int i = 0; i < page.content().size(); i++) {
            var source = page.content().get(i);
            var row = response.content().get(i);
            String table = switch (row.type()) {
                case CUSTOMER_PAYMENT -> "financial_payments";
                case CUSTOMER_REFUND -> "financial_refunds";
                case EXPENSE_PAYMENT -> "financial_expense_payments";
                case EXPENSE_REVERSAL -> "financial_expense_reversals";
            };
            String reference = switch (row.type()) {
                case CUSTOMER_PAYMENT -> "financial_receivables";
                case CUSTOMER_REFUND -> "financial_payments";
                case EXPENSE_PAYMENT -> "financial_expenses";
                case EXPENSE_REVERSAL -> "financial_expense_payments";
            };
            assertEquals(source.id(), row.id());
            assertEquals(source.referenceId(), row.referenceId());
            assertEquals(source.signedAmount(), row.signedAmount());
            assertEquals(recordNumber(table, tenantA.tenantId(), row.id()), row.recordNumber());
            assertEquals(recordNumber(reference, tenantA.tenantId(), row.referenceId()), row.referenceRecordNumber());
        }
        assertThrows(IllegalStateException.class,
                () -> responseMapper.cashFlowMovementResponsePage(tenantB.tenantId(), page));
    }

    @Test
    void shouldProjectOnlyTenantMemberIdentitiesIncludingSuspendedMembers() {
        var tenantId = tenantA.tenantId();
        var identities = memberIdentities.findByUserIds(tenantId,
                List.of(managerA, managerA, managerB, UUID.randomUUID()));
        assertEquals(1, identities.size());
        var identity = identities.get(managerA);
        assertNotNull(identity);
        assertEquals(jdbc.queryForObject("""
                SELECT CAST(record_number AS text) FROM tenant_memberships
                WHERE tenant_id = ? AND user_id = ?
                """, String.class, tenantId, managerA), identity.recordNumber());
        assertEquals(jdbc.queryForObject("SELECT full_name FROM users WHERE id = ?",
                String.class, managerA), identity.fullName());

        String previous = jdbc.queryForObject("""
                SELECT status FROM tenant_memberships WHERE tenant_id = ? AND user_id = ?
                """, String.class, tenantId, managerA);
        try {
            assertEquals(1, jdbc.update("""
                    UPDATE tenant_memberships SET status = 'SUSPENDED'
                    WHERE tenant_id = ? AND user_id = ?
                    """, tenantId, managerA));
            assertEquals(identity, memberIdentities.findByUserIds(tenantId, List.of(managerA)).get(managerA));
        } finally {
            jdbc.update("UPDATE tenant_memberships SET status = ? WHERE tenant_id = ? AND user_id = ?",
                    previous, tenantId, managerA);
        }
        assertTrue(memberIdentities.findByUserIds(tenantId, List.of()).isEmpty());
    }

    private String recordNumber(String table, UUID tenantId, UUID id) {
        // Names are selected only from the test switches above.
        return jdbc.queryForObject("SELECT CAST(record_number AS text) FROM " + table
                + " WHERE tenant_id = ? AND id = ?", String.class, tenantId, id);
    }

    @Test
    void shouldConsolidateAllFourFinancialSources()
            throws Exception {

        Instant from = start();

        populateAllSources(
                tenantA,
                managerA,
                from
        );

        var summary = cashFlow.summarize(
                tenantA.tenantId(),
                from,
                from.plusSeconds(60)
        );

        assertAmount("120.00",
                summary.customerPayments().amount());

        assertAmount("20.00",
                summary.customerRefunds().amount());

        assertAmount("80.00",
                summary.expensePayments().amount());

        assertAmount("30.00",
                summary.expenseReversals().amount());

        assertAmount("150.00", summary.totalInflows());
        assertAmount("100.00", summary.totalOutflows());
        assertAmount("50.00", summary.netCashFlow());
    }

    @Test
    void shouldReturnZeroForEmptyPeriod() {

        Instant from = start();

        var summary = cashFlow.summarize(
                tenantA.tenantId(),
                from,
                from.plusSeconds(60)
        );

        assertAmount("0.00", summary.totalInflows());
        assertAmount("0.00", summary.totalOutflows());
        assertAmount("0.00", summary.netCashFlow());

        var page = movements.findMovements(
                tenantA.tenantId(),
                from,
                from.plusSeconds(60),
                null,
                0,
                20
        );

        assertTrue(page.content().isEmpty());
        assertFalse(page.hasNext());
    }

    @Test
    void shouldNotIncludeDiscountsOrUnpaidExpenses()
            throws Exception {

        Instant from = start();

        var receivable = createReceivable(tenantA);

        financial.applyDiscount(
                new DiscountCommand(
                        tenantA.tenantId(),
                        receivable.id(),
                        managerA,
                        money("20.00"),
                        "Desconto autorizado",
                        key()
                )
        );

        createExpense(
                tenantA.tenantId(),
                managerA,
                "200.00"
        );

        Instant to = Instant.now().plusSeconds(60);

        var summary = cashFlow.summarize(
                tenantA.tenantId(),
                from,
                to
        );

        assertAmount("0.00", summary.totalInflows());
        assertAmount("0.00", summary.totalOutflows());

        assertTrue(
                movements.findMovements(
                        tenantA.tenantId(),
                        from,
                        to,
                        null,
                        0,
                        20
                ).content().isEmpty()
        );
    }

    @Test
    void shouldIsolateSummaryByTenant()
            throws Exception {

        Instant from = start();

        populateAllSources(
                tenantA,
                managerA,
                from
        );

        var summary = cashFlow.summarize(
                tenantB.tenantId(),
                from,
                from.plusSeconds(60)
        );

        assertAmount("0.00", summary.customerPayments().amount());
        assertAmount("0.00", summary.customerRefunds().amount());
        assertAmount("0.00", summary.expensePayments().amount());
        assertAmount("0.00", summary.expenseReversals().amount());
        assertAmount("0.00", summary.netCashFlow());
    }

    @Test
    void shouldIsolateMovementsByTenant()
            throws Exception {

        Instant from = start();

        populateAllSources(
                tenantA,
                managerA,
                from
        );

        populateAllSources(
                tenantB,
                managerB,
                from
        );

        var page = movements.findMovements(
                tenantA.tenantId(),
                from,
                from.plusSeconds(60),
                null,
                0,
                20
        );

        assertEquals(4, page.content().size());

        assertTrue(
                page.content()
                        .stream()
                        .allMatch(movement ->
                                tenantA.tenantId()
                                        .equals(movement.tenantId())
                        )
        );
    }

    @Test
    void shouldIncludeStartAndExcludeEndBoundary() {

        Instant from = start();

        Instant to = from.plusSeconds(60);

        var expense = createExpense(
                tenantA.tenantId(),
                managerA,
                "500.00"
        );

        approve(
                tenantA.tenantId(),
                expense.id(),
                managerA
        );

        payExpense(
                tenantA.tenantId(),
                expense.id(),
                managerA,
                "10.00",
                from.minusSeconds(1)
        );

        var included = payExpense(
                tenantA.tenantId(),
                expense.id(),
                managerA,
                "20.00",
                from
        );

        payExpense(
                tenantA.tenantId(),
                expense.id(),
                managerA,
                "30.00",
                to
        );

        var summary = cashFlow.summarize(
                tenantA.tenantId(),
                from,
                to
        );

        assertAmount(
                "20.00",
                summary.expensePayments().amount()
        );

        var page = movements.findMovements(
                tenantA.tenantId(),
                from,
                to,
                null,
                0,
                20
        );

        assertEquals(1, page.content().size());

        assertEquals(
                included.id(),
                page.content().getFirst().id()
        );
    }

    @Test
    void shouldReturnAllFourMovementTypes()
            throws Exception {

        Instant from = start();

        populateAllSources(
                tenantA,
                managerA,
                from
        );

        var page = movements.findMovements(
                tenantA.tenantId(),
                from,
                from.plusSeconds(60),
                null,
                0,
                20
        );

        assertEquals(4, page.content().size());

        assertEquals(
                java.util.EnumSet.allOf(
                        CashFlowMovementType.class
                ),
                page.content()
                        .stream()
                        .map(CashFlowMovement::type)
                        .collect(
                                java.util.stream.Collectors.toSet()
                        )
        );
    }

    @Test
    void shouldFilterEveryMovementType()
            throws Exception {

        Instant from = start();

        populateAllSources(
                tenantA,
                managerA,
                from
        );

        for (var type : CashFlowMovementType.values()) {

            var page = movements.findMovements(
                    tenantA.tenantId(),
                    from,
                    from.plusSeconds(60),
                    type,
                    0,
                    20
            );

            assertEquals(1, page.content().size());

            assertEquals(
                    type,
                    page.content().getFirst().type()
            );
        }
    }

    @Test
    void shouldOrderMovementsByDescendingOccurrence()
            throws Exception {

        Instant from = start();

        populateAllSources(
                tenantA,
                managerA,
                from
        );

        var page = movements.findMovements(
                tenantA.tenantId(),
                from,
                from.plusSeconds(60),
                null,
                0,
                20
        );

        assertEquals(
                List.of(
                        CashFlowMovementType.EXPENSE_REVERSAL,
                        CashFlowMovementType.EXPENSE_PAYMENT,
                        CashFlowMovementType.CUSTOMER_REFUND,
                        CashFlowMovementType.CUSTOMER_PAYMENT
                ),
                page.content()
                        .stream()
                        .map(CashFlowMovement::type)
                        .toList()
        );
    }

    @Test
    void shouldPaginateMovementsWithoutDuplicates()
            throws Exception {

        Instant from = start();

        populateAllSources(
                tenantA,
                managerA,
                from
        );

        var first = movements.findMovements(
                tenantA.tenantId(),
                from,
                from.plusSeconds(60),
                null,
                0,
                2
        );

        var second = movements.findMovements(
                tenantA.tenantId(),
                from,
                from.plusSeconds(60),
                null,
                1,
                2
        );

        assertEquals(2, first.content().size());
        assertEquals(2, second.content().size());

        assertTrue(first.hasNext());
        assertFalse(second.hasNext());

        List<CashFlowMovement> all = new ArrayList<>();

        all.addAll(first.content());
        all.addAll(second.content());

        assertEquals(
                4L,
                all.stream()
                        .map(movement ->
                                movement.type().name()
                                        + ":" + movement.id()
                        )
                        .distinct()
                        .count()
        );
    }

    @Test
    void summaryMustMatchCompletePaginatedStatement()
            throws Exception {

        Instant from = start();

        Instant to = from.plusSeconds(60);

        populateAllSources(
                tenantA,
                managerA,
                from
        );

        var summary = cashFlow.summarize(
                tenantA.tenantId(),
                from,
                to
        );

        BigDecimal net = BigDecimal.ZERO;
        BigDecimal inflows = BigDecimal.ZERO;
        BigDecimal outflows = BigDecimal.ZERO;

        int pageNumber = 0;
        int count = 0;

        boolean hasNext;

        do {

            var page = movements.findMovements(
                    tenantA.tenantId(),
                    from,
                    to,
                    null,
                    pageNumber,
                    1
            );

            for (var movement : page.content()) {

                count++;

                net = net.add(
                        movement.signedAmount()
                );

                if (movement.isInflow()) {

                    inflows = inflows.add(
                            movement.amount().amount()
                    );

                } else {

                    outflows = outflows.add(
                            movement.amount().amount()
                    );
                }
            }

            hasNext = page.hasNext();

            pageNumber++;

            assertTrue(
                    pageNumber <= 10,
                    "Unexpected pagination loop"
            );

        } while (hasNext);

        assertEquals(4, count);

        assertEquals(
                0,
                summary.totalInflows().compareTo(inflows)
        );

        assertEquals(
                0,
                summary.totalOutflows().compareTo(outflows)
        );

        assertEquals(
                0,
                summary.netCashFlow().compareTo(net)
        );
    }

    @Test
    void shouldRejectInvalidSummaryPeriod() {

        Instant from = start();

        assertThrows(
                FinancialDomainException.class,
                () -> cashFlow.summarize(
                        tenantA.tenantId(),
                        from,
                        from
                )
        );
    }

    @Test
    void shouldRejectSummaryPeriodAbove366Days() {

        Instant from = start();

        assertThrows(
                FinancialDomainException.class,
                () -> cashFlow.summarize(
                        tenantA.tenantId(),
                        from,
                        from.plus(367, ChronoUnit.DAYS)
                )
        );
    }

    @Test
    void shouldRejectMovementPeriodAbove366Days() {

        Instant from = start();

        assertThrows(
                FinancialApplicationException.class,
                () -> movements.findMovements(
                        tenantA.tenantId(),
                        from,
                        from.plus(367, ChronoUnit.DAYS),
                        null,
                        0,
                        20
                )
        );
    }

    @Test
    void shouldRejectInvalidMovementPagination() {

        Instant from = start();

        int[][] invalid = {
                {-1, 20},
                {0, 0},
                {0, 101},
                {1001, 100}
        };

        for (int[] parameters : invalid) {

            assertThrows(
                    FinancialApplicationException.class,
                    () -> movements.findMovements(
                            tenantA.tenantId(),
                            from,
                            from.plusSeconds(60),
                            null,
                            parameters[0],
                            parameters[1]
                    )
            );
        }
    }

    @Test
    void shouldNotDuplicateMovementsAfterIdempotentReplay() {

        Instant from = start();

        var expense = createExpense(
                tenantA.tenantId(),
                managerA,
                "150.00"
        );

        approve(
                tenantA.tenantId(),
                expense.id(),
                managerA
        );

        var command = new ExpensePaymentCommand(
                tenantA.tenantId(),
                expense.id(),
                managerA,
                money("100.00"),
                PaymentMethod.PIX,
                null,
                from,
                key()
        );

        var first = expenses.registerPayment(command);

        var replay = expenses.registerPayment(command);

        assertFalse(first.replayed());
        assertTrue(replay.replayed());

        assertEquals(
                first.value().id(),
                replay.value().id()
        );

        var summary = cashFlow.summarize(
                tenantA.tenantId(),
                from,
                from.plusSeconds(60)
        );

        assertAmount(
                "100.00",
                summary.expensePayments().amount()
        );

        var page = movements.findMovements(
                tenantA.tenantId(),
                from,
                from.plusSeconds(60),
                null,
                0,
                20
        );

        assertEquals(1, page.content().size());
    }

    private void populateAllSources(
            Fixture fixture,
            UUID actorId,
            Instant from
    ) throws Exception {

        UUID tenantId = fixture.tenantId();

        var receivable = createReceivable(fixture);

        var payment = financial.registerPayment(
                new PaymentCommand(
                        tenantId,
                        receivable.id(),
                        actorId,
                        money("120.00"),
                        PaymentMethod.PIX,
                        null,
                        from.plusSeconds(10),
                        key()
                )
        ).value();

        financial.registerRefund(
                new RefundCommand(
                        tenantId,
                        payment.id(),
                        actorId,
                        money("20.00"),
                        "Estorno de integracao",
                        from.plusSeconds(20),
                        key()
                )
        );

        var expense = createExpense(
                tenantId,
                actorId,
                "200.00"
        );

        approve(
                tenantId,
                expense.id(),
                actorId
        );

        var expensePayment = payExpense(
                tenantId,
                expense.id(),
                actorId,
                "80.00",
                from.plusSeconds(30)
        );

        expenses.registerReversal(
                new ExpenseReversalCommand(
                        tenantId,
                        expensePayment.id(),
                        actorId,
                        money("30.00"),
                        "Reversao de integracao",
                        from.plusSeconds(40),
                        key()
                )
        );
    }

    private FinancialReceivable createReceivable(
            Fixture fixture
    ) throws Exception {

        var booking = createPublicBooking(fixture);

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
                booking.bookingId()
        );

        assertEquals(1, updated);

        return financial.createReceivable(
                fixture.tenantId(),
                booking.bookingId()
        ).value();
    }

    private FinancialExpense createExpense(
            UUID tenantId,
            UUID actorId,
            String amount
    ) {

        var category = expenses.createCategory(
                tenantId,
                "Categoria-" + key(),
                null
        );

        LocalDate today = LocalDate.now();

        return expenses.createExpense(
                new CreateExpenseCommand(
                        tenantId,
                        category.id(),
                        actorId,
                        "Despesa de integracao",
                        null,
                        null,
                        null,
                        money(amount),
                        today,
                        today.plusDays(10),
                        key()
                )
        ).value();
    }

    private void approve(
            UUID tenantId,
            UUID expenseId,
            UUID actorId
    ) {

        expenses.approveExpense(
                new ApproveExpenseCommand(
                        tenantId,
                        expenseId,
                        actorId,
                        key()
                )
        );
    }

    private FinancialExpensePayment payExpense(
            UUID tenantId,
            UUID expenseId,
            UUID actorId,
            String amount,
            Instant paidAt
    ) {

        return expenses.registerPayment(
                new ExpensePaymentCommand(
                        tenantId,
                        expenseId,
                        actorId,
                        money(amount),
                        PaymentMethod.PIX,
                        null,
                        paidAt,
                        key()
                )
        ).value();
    }

    private static Instant start() {

        return Instant.now()
                .minus(2, ChronoUnit.HOURS)
                .truncatedTo(ChronoUnit.SECONDS);
    }

    private static Money money(String amount) {

        return Money.of(new BigDecimal(amount));
    }

    private static String key() {

        return UUID.randomUUID().toString();
    }

    private static void assertAmount(
            String expected,
            BigDecimal actual
    ) {

        assertEquals(
                0,
                new BigDecimal(expected).compareTo(actual),
                "Unexpected financial amount: " + actual
        );
    }
}
