package com.spaflow.financial.integration;

import com.spaflow.shared.support.CatalogVisibilityHttpIntegrationTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class FinancialExpenseHttpIntegrationTest
        extends CatalogVisibilityHttpIntegrationTestSupport {

    private static final String BASE =
            "/api/v1/financial";

    private static final List<String> PERMISSIONS = List.of(
            "tenant.finance.read",
            "tenant.finance.manage",
            "tenant.finance.expense.create",
            "tenant.finance.payment.approve",
            "tenant.finance.payment.execute",
            "tenant.finance.expense.reversal.execute"
    );

    @BeforeEach
    void initializeFinancialPermissions() {

        for (String permission : PERMISSIONS) {

            grantPermission(
                    managerA,
                    tenantA.tenantId(),
                    permission
            );

            grantPermission(
                    managerB,
                    tenantB.tenantId(),
                    permission
            );
        }
    }

    @Test
    void unauthenticatedUserMustNotReadExpenses()
            throws Exception {

        mvc.perform(
                get(BASE + "/expenses")
        ).andExpect(status().isUnauthorized());
    }

    @Test
    void unauthenticatedUserMustNotReadCashFlow()
            throws Exception {

        mvc.perform(
                get(BASE + "/cash-flow")
                        .param("from", "2026-01-01T00:00:00Z")
                        .param("to", "2026-02-01T00:00:00Z")
        ).andExpect(status().isUnauthorized());
    }

    @Test
    void userWithoutPermissionMustNotReadExpenses()
            throws Exception {

        mvc.perform(
                get(BASE + "/expenses")
                        .with(readerIdentity())
        ).andExpect(status().isForbidden());
    }

    @Test
    void userWithoutPermissionMustNotCreateCategory()
            throws Exception {

        mvc.perform(
                post(BASE + "/expense-categories")
                        .with(readerIdentity())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(categoryBody("Marketing"))
        ).andExpect(status().isForbidden());
    }

    @Test
    void shouldCreateCategory()
            throws Exception {

        mvc.perform(
                        post(BASE + "/expense-categories")
                                .with(managerIdentity())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(categoryBody("Marketing"))
                )
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNotEmpty())
                .andExpect(jsonPath("$.recordNumber").isString())
                .andExpect(jsonPath("$.name").value("Marketing"))
                .andExpect(jsonPath("$.active").value(true))
                .andExpect(header().string(
                        "Cache-Control",
                        "no-store"
                ));
    }

    @Test
    void shouldRejectDuplicateCategory()
            throws Exception {

        createCategory("Marketing");

        mvc.perform(
                        post(BASE + "/expense-categories")
                                .with(managerIdentity())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(categoryBody("marketing"))
                )
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code")
                        .value("CATEGORY_ALREADY_EXISTS"));
    }

    @Test
    void shouldRejectInvalidCategory()
            throws Exception {

        mvc.perform(
                post(BASE + "/expense-categories")
                        .with(managerIdentity())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(categoryBody(" "))
        ).andExpect(status().isBadRequest());
    }

    @Test
    void shouldUpdateCategory()
            throws Exception {

        UUID categoryId = createCategory("Marketing");

        mvc.perform(
                        put(BASE + "/expense-categories/" + categoryId)
                                .with(managerIdentity())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(categoryBody("Publicidade"))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name")
                        .value("Publicidade"));
    }

    @Test
    void shouldDeactivateAndReactivateCategory()
            throws Exception {

        UUID categoryId = createCategory("Marketing");

        mvc.perform(
                        patch(BASE + "/expense-categories/"
                                + categoryId + "/deactivate")
                                .with(managerIdentity())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false));

        mvc.perform(
                        patch(BASE + "/expense-categories/"
                                + categoryId + "/activate")
                                .with(managerIdentity())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(true));
    }

    @Test
    void shouldFilterActiveCategories()
            throws Exception {

        createCategory("Marketing");

        UUID inactive = createCategory("Manutenção");

        mvc.perform(
                patch(BASE + "/expense-categories/"
                        + inactive + "/deactivate")
                        .with(managerIdentity())
        ).andExpect(status().isOk());

        mvc.perform(
                        get(BASE + "/expense-categories")
                                .with(managerIdentity())
                                .param("active", "true")
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()")
                        .value(1))
                .andExpect(jsonPath("$.content[0].name")
                        .value("Marketing"));
    }

    @Test
    void shouldNotReadCategoryFromAnotherTenant()
            throws Exception {

        UUID categoryId = createCategory("Marketing");

        mvc.perform(
                get(BASE + "/expense-categories/" + categoryId)
                        .with(identity(
                                managerB,
                                tenantB.tenantId()
                        ))
        ).andExpect(status().isNotFound());
    }

    @Test
    void shouldNotUpdateCategoryFromAnotherTenant()
            throws Exception {

        UUID categoryId = createCategory("Marketing");

        mvc.perform(
                put(BASE + "/expense-categories/" + categoryId)
                        .with(identity(
                                managerB,
                                tenantB.tenantId()
                        ))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(categoryBody("Unauthorized"))
        ).andExpect(status().isNotFound());
    }

    @Test
    void shouldCreateExpense()
            throws Exception {

        UUID categoryId = createCategory("Marketing");

        mvc.perform(
                        post(BASE + "/expenses")
                                .with(managerIdentity())
                                .header("Idempotency-Key", key())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(expenseBody(categoryId, "150.00"))
                )
                .andExpect(status().isCreated())
                .andExpect(header().string(
                        "Idempotency-Replayed",
                        "false"
                ))
                .andExpect(jsonPath("$.recordNumber").isString())
                .andExpect(jsonPath("$.categoryRecordNumber").isString())
                .andExpect(jsonPath("$.createdByActor.recordNumber").value(actorNumber()))
                .andExpect(jsonPath("$.createdByActor.fullName").value(actorName()))
                .andExpect(jsonPath("$.approvedByActor").doesNotExist())
                .andExpect(jsonPath("$.cancelledByActor").doesNotExist())
                .andExpect(jsonPath("$.status")
                        .value("PENDING_APPROVAL"))
                .andExpect(jsonPath("$.amount").value(150.00))
                .andExpect(jsonPath("$.currency").value("BRL"))
                .andExpect(jsonPath("$.requestFingerprint")
                        .doesNotExist())
                .andExpect(jsonPath("$.idempotencyKey")
                        .doesNotExist());
    }

    @Test
    void shouldReplayExpenseCreation()
            throws Exception {

        UUID categoryId = createCategory("Marketing");

        String key = key();

        String body = expenseBody(categoryId, "150.00");

        String first = mvc.perform(
                        post(BASE + "/expenses")
                                .with(managerIdentity())
                                .header("Idempotency-Key", key)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body)
                )
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();

        String id = mapper.readTree(first)
                .get("id")
                .asString();

        mvc.perform(
                        post(BASE + "/expenses")
                                .with(managerIdentity())
                                .header("Idempotency-Key", key)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body)
                )
                .andExpect(status().isOk())
                .andExpect(header().string(
                        "Idempotency-Replayed",
                        "true"
                ))
                .andExpect(jsonPath("$.id").value(id));
    }

    @Test
    void shouldRejectIdempotencyConflict()
            throws Exception {

        UUID categoryId = createCategory("Marketing");

        String key = key();

        mvc.perform(
                post(BASE + "/expenses")
                        .with(managerIdentity())
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(expenseBody(categoryId, "150.00"))
        ).andExpect(status().isCreated());

        mvc.perform(
                        post(BASE + "/expenses")
                                .with(managerIdentity())
                                .header("Idempotency-Key", key)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(expenseBody(categoryId, "200.00"))
                )
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code")
                        .value("IDEMPOTENCY_CONFLICT"));
    }

    @Test
    void shouldRequireIdempotencyKey()
            throws Exception {

        UUID categoryId = createCategory("Marketing");

        mvc.perform(
                post(BASE + "/expenses")
                        .with(managerIdentity())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(expenseBody(categoryId, "150.00"))
        ).andExpect(status().isBadRequest());
    }

    @Test
    void shouldRejectNegativeExpenseAmount()
            throws Exception {

        UUID categoryId = createCategory("Marketing");

        mvc.perform(
                post(BASE + "/expenses")
                        .with(managerIdentity())
                        .header("Idempotency-Key", key())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(expenseBody(categoryId, "-10.00"))
        ).andExpect(status().isBadRequest());
    }

    @Test
    void shouldNotCreateExpenseUsingForeignCategory()
            throws Exception {

        UUID categoryId = createCategory("Marketing");

        mvc.perform(
                post(BASE + "/expenses")
                        .with(identity(
                                managerB,
                                tenantB.tenantId()
                        ))
                        .header("Idempotency-Key", key())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(expenseBody(categoryId, "150.00"))
        ).andExpect(status().isNotFound());
    }

    @Test
    void shouldReadExpenseDetails()
            throws Exception {

        UUID expenseId = createExpense();

        mvc.perform(
                        get(BASE + "/expenses/" + expenseId)
                                .with(managerIdentity())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.expense.id")
                        .value(expenseId.toString()))
                .andExpect(jsonPath("$.totalPaid").value(0))
                .andExpect(jsonPath("$.outstandingAmount")
                        .value(150.00))
                .andExpect(jsonPath("$.payableAmount")
                        .value(0));
    }

    @Test
    void shouldNotReadExpenseFromAnotherTenant()
            throws Exception {

        UUID expenseId = createExpense();

        mvc.perform(
                get(BASE + "/expenses/" + expenseId)
                        .with(identity(
                                managerB,
                                tenantB.tenantId()
                        ))
        ).andExpect(status().isNotFound());
    }

    @Test
    void shouldListExpensesWithPagination()
            throws Exception {

        createExpense();
        createExpense();

        mvc.perform(
                        get(BASE + "/expenses")
                                .with(managerIdentity())
                                .param("page", "0")
                                .param("size", "1")
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()")
                        .value(1))
                .andExpect(jsonPath("$.hasNext").value(true))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(1));

        mvc.perform(
                        get(BASE + "/expenses")
                                .with(managerIdentity())
                                .param("page", "1")
                                .param("size", "1")
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()")
                        .value(1))
                .andExpect(jsonPath("$.hasNext").value(false));
    }

    @Test
    void shouldRejectInvalidPagination()
            throws Exception {

        mvc.perform(
                get(BASE + "/expenses")
                        .with(managerIdentity())
                        .param("size", "101")
        ).andExpect(status().isBadRequest());
    }

    @Test
    void shouldRejectInvalidDueDateRange()
            throws Exception {

        mvc.perform(
                get(BASE + "/expenses")
                        .with(managerIdentity())
                        .param("dueFrom", "2026-12-31")
                        .param("dueTo", "2026-12-01")
        ).andExpect(status().isBadRequest());
    }

    @Test
    void shouldApproveExpense()
            throws Exception {

        UUID expenseId = createExpense();

        mvc.perform(
                        post(BASE + "/expenses/" + expenseId + "/approve")
                                .with(managerIdentity())
                                .header("Idempotency-Key", key())
                )
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.eventType")
                        .value("APPROVED"))
                .andExpect(jsonPath("$.newStatus")
                        .value("APPROVED"));
    }

    @Test
    void shouldNotApproveWithoutPermission()
            throws Exception {

        UUID expenseId = createExpense();

        grantPermission(
                readerA,
                tenantA.tenantId(),
                "tenant.finance.expense.create"
        );

        mvc.perform(
                post(BASE + "/expenses/" + expenseId + "/approve")
                        .with(readerIdentity())
                        .header("Idempotency-Key", key())
        ).andExpect(status().isForbidden());
    }

    @Test
    void shouldRegisterPartialPayment()
            throws Exception {

        UUID expenseId = createApprovedExpense();

        registerPayment(expenseId, "50.00");

        mvc.perform(
                        get(BASE + "/expenses/" + expenseId)
                                .with(managerIdentity())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.expense.createdByActor.recordNumber").value(actorNumber()))
                .andExpect(jsonPath("$.expense.approvedByActor.recordNumber").value(actorNumber()))
                .andExpect(jsonPath("$.expense.approvedByActor.fullName").value(actorName()))
                .andExpect(jsonPath("$.expense.status")
                        .value("PARTIALLY_PAID"))
                .andExpect(jsonPath("$.netPaid").value(50.00))
                .andExpect(jsonPath("$.outstandingAmount")
                        .value(100.00));
    }

    @Test
    void shouldRejectPaymentBeforeApproval()
            throws Exception {

        UUID expenseId = createExpense();

        mvc.perform(
                post(BASE + "/expenses/" + expenseId + "/payments")
                        .with(managerIdentity())
                        .header("Idempotency-Key", key())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(paymentBody("50.00"))
        ).andExpect(status().isBadRequest());
    }

    @Test
    void shouldRejectPaymentAboveOutstandingAmount()
            throws Exception {

        UUID expenseId = createApprovedExpense();

        mvc.perform(
                post(BASE + "/expenses/" + expenseId + "/payments")
                        .with(managerIdentity())
                        .header("Idempotency-Key", key())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(paymentBody("151.00"))
        ).andExpect(status().isBadRequest());
    }

    @Test
    void shouldListExpensePayments()
            throws Exception {

        UUID expenseId = createApprovedExpense();

        UUID paymentId = registerPayment(expenseId, "50.00");

        mvc.perform(
                        get(BASE + "/expenses/" + expenseId + "/payments")
                                .with(managerIdentity())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()")
                        .value(1))
                .andExpect(jsonPath("$.content[0].recordNumber").isString())
                .andExpect(jsonPath("$.content[0].expenseRecordNumber").isString())
                .andExpect(jsonPath("$.content[0].createdByActor.recordNumber").value(actorNumber()))
                .andExpect(jsonPath("$.content[0].createdByActor.fullName").value(actorName()))
                .andExpect(jsonPath("$.content[0].id")
                        .value(paymentId.toString()));
    }

    @Test
    void shouldNotListForeignExpensePayments()
            throws Exception {

        UUID expenseId = createApprovedExpense();

        registerPayment(expenseId, "50.00");

        mvc.perform(
                get(BASE + "/expenses/" + expenseId + "/payments")
                        .with(identity(
                                managerB,
                                tenantB.tenantId()
                        ))
        ).andExpect(status().isNotFound());
    }

    @Test
    void shouldRegisterExpenseReversal()
            throws Exception {

        UUID expenseId = createApprovedExpense();

        UUID paymentId = registerPayment(expenseId, "150.00");

        registerReversal(paymentId, "50.00");

        mvc.perform(
                        get(BASE + "/expenses/" + expenseId)
                                .with(managerIdentity())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.expense.status")
                        .value("PARTIALLY_PAID"))
                .andExpect(jsonPath("$.totalPaid")
                        .value(150.00))
                .andExpect(jsonPath("$.totalReversed")
                        .value(50.00))
                .andExpect(jsonPath("$.netPaid")
                        .value(100.00));
    }

    @Test
    void paymentPermissionMustNotAuthorizeReversal()
            throws Exception {

        UUID expenseId = createApprovedExpense();

        UUID paymentId = registerPayment(expenseId, "50.00");

        grantPermission(
                readerA,
                tenantA.tenantId(),
                "tenant.finance.payment.execute"
        );

        mvc.perform(
                post(BASE + "/expense-payments/"
                        + paymentId + "/reversals")
                        .with(readerIdentity())
                        .header("Idempotency-Key", key())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(reversalBody("10.00"))
        ).andExpect(status().isForbidden());
    }

    @Test
    void shouldNotReversePaymentFromAnotherTenant()
            throws Exception {

        UUID expenseId = createApprovedExpense();

        UUID paymentId = registerPayment(expenseId, "50.00");

        mvc.perform(
                post(BASE + "/expense-payments/"
                        + paymentId + "/reversals")
                        .with(identity(
                                managerB,
                                tenantB.tenantId()
                        ))
                        .header("Idempotency-Key", key())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(reversalBody("10.00"))
        ).andExpect(status().isNotFound());
    }

    @Test
    void shouldListExpenseReversals()
            throws Exception {

        UUID expenseId = createApprovedExpense();

        UUID paymentId = registerPayment(expenseId, "50.00");

        registerReversal(paymentId, "10.00");

        mvc.perform(
                        get(BASE + "/expense-payments/"
                                + paymentId + "/reversals")
                                .with(managerIdentity())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()")
                        .value(1))
                .andExpect(jsonPath("$.content[0].recordNumber").isString())
                .andExpect(jsonPath("$.content[0].paymentRecordNumber").isString())
                .andExpect(jsonPath("$.content[0].createdByActor.recordNumber").value(actorNumber()))
                .andExpect(jsonPath("$.content[0].createdByActor.fullName").value(actorName()))
                .andExpect(jsonPath("$.content[0].amount")
                        .value(10.00));
    }

    @Test
    void shouldCancelPendingExpense()
            throws Exception {

        UUID expenseId = createExpense();

        mvc.perform(
                        post(BASE + "/expenses/" + expenseId + "/cancel")
                                .with(managerIdentity())
                                .header("Idempotency-Key", key())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {
                                            "reason": "Despesa duplicada"
                                        }
                                        """)
                )
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.actor.recordNumber").value(actorNumber()))
                .andExpect(jsonPath("$.actor.fullName").value(actorName()))
                .andExpect(jsonPath("$.newStatus")
                        .value("CANCELLED"));
    }

    @Test
    void shouldReadExpenseHistory()
            throws Exception {

        UUID expenseId = createApprovedExpense();

        UUID paymentId = registerPayment(expenseId, "50.00");

        registerReversal(paymentId, "10.00");

        mvc.perform(
                        get(BASE + "/expenses/" + expenseId + "/history")
                                .with(managerIdentity())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()")
                        .value(4))
                .andExpect(jsonPath("$.content[0].actor.recordNumber").value(actorNumber()))
                .andExpect(jsonPath("$.content[0].actor.fullName").value(actorName()))
                .andExpect(jsonPath("$.content[0].expenseRecordNumber").isString())
                .andExpect(jsonPath("$.content[0].paymentRecordNumber").isString())
                .andExpect(jsonPath("$.content[0].reversalRecordNumber").isString())
                .andExpect(jsonPath("$.content[0].eventType")
                        .value("PAYMENT_REVERSED"))
                .andExpect(jsonPath("$.content[3].eventType")
                        .value("CREATED"));
    }

    @Test
    void shouldNotReadForeignExpenseHistory()
            throws Exception {

        UUID expenseId = createExpense();

        mvc.perform(
                get(BASE + "/expenses/" + expenseId + "/history")
                        .with(identity(
                                managerB,
                                tenantB.tenantId()
                        ))
        ).andExpect(status().isNotFound());
    }

    @Test
    void shouldSummarizeExpenseCashFlow()
            throws Exception {

        Instant from = Instant.now()
                .minus(1, ChronoUnit.DAYS);

        UUID expenseId = createApprovedExpense();

        UUID paymentId = registerPayment(expenseId, "100.00");

        registerReversal(paymentId, "25.00");

        Instant to = Instant.now()
                .plus(1, ChronoUnit.DAYS);

        mvc.perform(
                        get(BASE + "/cash-flow")
                                .with(managerIdentity())
                                .param("from", from.toString())
                                .param("to", to.toString())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.expensePayments")
                        .value(100.00))
                .andExpect(jsonPath("$.expenseReversals")
                        .value(25.00))
                .andExpect(jsonPath("$.totalInflows")
                        .value(25.00))
                .andExpect(jsonPath("$.totalOutflows")
                        .value(100.00))
                .andExpect(jsonPath("$.netCashFlow")
                        .value(-75.00));
    }

    @Test
    void shouldListCashFlowMovements()
            throws Exception {

        UUID expenseId = createApprovedExpense();

        UUID paymentId = registerPayment(expenseId, "100.00");

        registerReversal(paymentId, "25.00");

        mvc.perform(
                        get(BASE + "/cash-flow/movements")
                                .with(managerIdentity())
                                .param(
                                        "from",
                                        Instant.now()
                                                .minus(1, ChronoUnit.DAYS)
                                                .toString()
                                )
                                .param(
                                        "to",
                                        Instant.now()
                                                .plus(1, ChronoUnit.DAYS)
                                                .toString()
                                )
                                .param("type", "EXPENSE_PAYMENT")
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()")
                        .value(1))
                .andExpect(jsonPath("$.content[0].recordNumber").value(
                        jdbc.queryForObject("SELECT CAST(record_number AS text) FROM financial_expense_payments WHERE tenant_id = ? AND id = ?",
                                String.class, tenantA.tenantId(), paymentId)))
                .andExpect(jsonPath("$.content[0].referenceRecordNumber").value(
                        jdbc.queryForObject("SELECT CAST(record_number AS text) FROM financial_expenses WHERE tenant_id = ? AND id = ?",
                                String.class, tenantA.tenantId(), expenseId)))
                .andExpect(jsonPath("$.content[0].signedAmount")
                        .value(-100.00))
                .andExpect(jsonPath("$.content[0].inflow")
                        .value(false));
    }

    @Test
    void cashFlowMustNotIncludeAnotherTenant()
            throws Exception {

        UUID expenseId = createApprovedExpense();

        registerPayment(expenseId, "100.00");

        mvc.perform(
                        get(BASE + "/cash-flow")
                                .with(identity(
                                        managerB,
                                        tenantB.tenantId()
                                ))
                                .param(
                                        "from",
                                        Instant.now()
                                                .minus(1, ChronoUnit.DAYS)
                                                .toString()
                                )
                                .param(
                                        "to",
                                        Instant.now()
                                                .plus(1, ChronoUnit.DAYS)
                                                .toString()
                                )
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.expensePayments")
                        .value(0))
                .andExpect(jsonPath("$.netCashFlow")
                        .value(0));
    }

    @Test
    void shouldRejectInvalidCashFlowPeriod()
            throws Exception {

        mvc.perform(
                get(BASE + "/cash-flow/movements")
                        .with(managerIdentity())
                        .param("from", "2026-12-31T00:00:00Z")
                        .param("to", "2026-12-01T00:00:00Z")
        ).andExpect(status().isBadRequest());
    }

    // =========================================================
    // HELPERS
    // =========================================================

    private UUID createCategory(String name)
            throws Exception {

        String response = mvc.perform(
                        post(BASE + "/expense-categories")
                                .with(managerIdentity())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(categoryBody(name))
                )
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();

        return extractId(response);
    }

    private UUID createExpense()
            throws Exception {

        UUID categoryId = createCategory(
                "Categoria-" + UUID.randomUUID()
        );

        String response = mvc.perform(
                        post(BASE + "/expenses")
                                .with(managerIdentity())
                                .header("Idempotency-Key", key())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(expenseBody(categoryId, "150.00"))
                )
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();

        return extractId(response);
    }

    private UUID createApprovedExpense()
            throws Exception {

        UUID expenseId = createExpense();

        mvc.perform(
                post(BASE + "/expenses/" + expenseId + "/approve")
                        .with(managerIdentity())
                        .header("Idempotency-Key", key())
        ).andExpect(status().isCreated());

        return expenseId;
    }

    private UUID registerPayment(
            UUID expenseId,
            String amount
    ) throws Exception {

        String response = mvc.perform(
                        post(BASE + "/expenses/" + expenseId + "/payments")
                                .with(managerIdentity())
                                .header("Idempotency-Key", key())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(paymentBody(amount))
                )
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();

        return extractId(response);
    }

    private UUID registerReversal(
            UUID paymentId,
            String amount
    ) throws Exception {

        String response = mvc.perform(
                        post(BASE + "/expense-payments/"
                                + paymentId + "/reversals")
                                .with(managerIdentity())
                                .header("Idempotency-Key", key())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(reversalBody(amount))
                )
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();

        return extractId(response);
    }

    private UUID extractId(String response)
            throws Exception {

        return UUID.fromString(
                mapper.readTree(response)
                        .get("id")
                        .asString()
        );
    }

    private static String categoryBody(String name) {

        return """
                {
                    "name": "%s",
                    "description": "Categoria de homologação"
                }
                """.formatted(name);
    }

    private static String expenseBody(
            UUID categoryId,
            String amount
    ) {

        LocalDate today = LocalDate.now();

        return """
                {
                    "categoryId": "%s",
                    "description": "Despesa de homologação",
                    "supplierName": "Fornecedor Teste",
                    "documentReference": "NF-001",
                    "notes": "Teste automatizado",
                    "amount": %s,
                    "competenceDate": "%s",
                    "dueDate": "%s"
                }
                """.formatted(
                categoryId,
                amount,
                today,
                today.plusDays(10)
        );
    }

    private static String paymentBody(String amount) {

        return """
                {
                    "amount": %s,
                    "method": "PIX",
                    "notes": "Pagamento de homologação"
                }
                """.formatted(amount);
    }

    private static String reversalBody(String amount) {

        return """
                {
                    "amount": %s,
                    "reason": "Reversão de homologação"
                }
                """.formatted(amount);
    }

    private static String key() {

        return UUID.randomUUID().toString();
    }

    private String actorNumber() {
        return jdbc.queryForObject("""
                SELECT CAST(record_number AS text) FROM tenant_memberships
                WHERE tenant_id = ? AND user_id = ?
                """, String.class, tenantA.tenantId(), managerA);
    }

    private String actorName() {
        return jdbc.queryForObject("SELECT full_name FROM users WHERE id = ?", String.class, managerA);
    }
}
