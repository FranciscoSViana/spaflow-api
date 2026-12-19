package com.spaflow.financial.adapter.in.web;

import com.spaflow.financial.adapter.in.web.dto.FinancialExpenseRequests.*;
import com.spaflow.financial.adapter.in.web.dto.FinancialExpenseResponses.*;
import com.spaflow.financial.adapter.in.web.dto.FinancialResponses.PageResponse;
import com.spaflow.financial.application.port.in.FinancialExpenseQueryUseCase;
import com.spaflow.financial.application.port.in.FinancialExpenseUseCase;
import com.spaflow.financial.application.port.in.FinancialExpenseUseCase.*;
import com.spaflow.financial.domain.model.ExpenseStatus;
import com.spaflow.financial.domain.model.Money;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.UUID;

import static com.spaflow.financial.adapter.in.web.FinancialWebSupport.*;

@RestController
@RequestMapping("/api/v1/financial")
public class FinancialExpenseController {

    private final FinancialRecordResponseMapper recordMapper;

    private final FinancialExpenseUseCase expenses;

    private final FinancialExpenseQueryUseCase queries;

    public FinancialExpenseController(
            FinancialExpenseUseCase expenses,
            FinancialExpenseQueryUseCase queries,
            FinancialRecordResponseMapper recordMapper
    ) {

        this.expenses = expenses;
        this.queries = queries;
        this.recordMapper = recordMapper;
    }

    // =========================================================
    // CATEGORIAS
    // =========================================================

    @PostMapping("/expense-categories")
    @PreAuthorize(
            "@tenantPermissionGuard.can(authentication, " +
                    "'tenant.finance.manage')"
    )
    public ResponseEntity<CategoryResponse> createCategory(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody CategoryRequest request
    ) {

        return created(
                recordMapper.categoryResponse(tenantId(jwt), 
                        expenses.createCategory(
                                tenantId(jwt),
                                request.name(),
                                request.description()
                        )
                )
        );
    }

    @GetMapping("/expense-categories")
    @PreAuthorize(
            "@tenantPermissionGuard.can(authentication, " +
                    "'tenant.finance.read')"
    )
    public ResponseEntity<PageResponse<CategoryResponse>>
    findCategories(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) Boolean active,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {

        return ok(
                recordMapper.categoryResponsePage(tenantId(jwt), queries.findCategories(
                                tenantId(jwt),
                                active,
                                page,
                                size
                        ))
        );
    }

    @GetMapping("/expense-categories/{id}")
    @PreAuthorize(
            "@tenantPermissionGuard.can(authentication, " +
                    "'tenant.finance.read')"
    )
    public ResponseEntity<CategoryResponse> getCategory(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID id
    ) {

        return ok(
                recordMapper.categoryResponse(tenantId(jwt), 
                        queries.getCategory(
                                tenantId(jwt),
                                id
                        )
                )
        );
    }

    @PutMapping("/expense-categories/{id}")
    @PreAuthorize(
            "@tenantPermissionGuard.can(authentication, " +
                    "'tenant.finance.manage')"
    )
    public ResponseEntity<CategoryResponse> updateCategory(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID id,
            @Valid @RequestBody CategoryRequest request
    ) {

        return ok(
                recordMapper.categoryResponse(tenantId(jwt), 
                        expenses.updateCategory(
                                tenantId(jwt),
                                id,
                                request.name(),
                                request.description()
                        )
                )
        );
    }

    @PatchMapping("/expense-categories/{id}/activate")
    @PreAuthorize(
            "@tenantPermissionGuard.can(authentication, " +
                    "'tenant.finance.manage')"
    )
    public ResponseEntity<CategoryResponse> activateCategory(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID id
    ) {

        return ok(
                recordMapper.categoryResponse(tenantId(jwt), 
                        expenses.changeCategoryStatus(
                                tenantId(jwt),
                                id,
                                true
                        )
                )
        );
    }

    @PatchMapping("/expense-categories/{id}/deactivate")
    @PreAuthorize(
            "@tenantPermissionGuard.can(authentication, " +
                    "'tenant.finance.manage')"
    )
    public ResponseEntity<CategoryResponse> deactivateCategory(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID id
    ) {

        return ok(
                recordMapper.categoryResponse(tenantId(jwt), 
                        expenses.changeCategoryStatus(
                                tenantId(jwt),
                                id,
                                false
                        )
                )
        );
    }

    // =========================================================
    // DESPESAS
    // =========================================================

    @PostMapping("/expenses")
    @PreAuthorize(
            "@tenantPermissionGuard.can(authentication, " +
                    "'tenant.finance.expense.create')"
    )
    public ResponseEntity<ExpenseResponse> createExpense(
            @AuthenticationPrincipal Jwt jwt,
            @RequestHeader("Idempotency-Key") String key,
            @Valid @RequestBody CreateExpenseRequest request
    ) {

        CreateExpenseCommand command =
                new CreateExpenseCommand(
                        tenantId(jwt),
                        request.categoryId(),
                        actorId(jwt),
                        request.description(),
                        request.supplierName(),
                        request.documentReference(),
                        request.notes(),
                        Money.of(request.amount()),
                        request.competenceDate(),
                        request.dueDate(),
                        key
                );

        return operation(
                expenses.createExpense(command),
                value -> recordMapper.expenseResponse(tenantId(jwt), value)
        );
    }

    @GetMapping("/expenses")
    @PreAuthorize(
            "@tenantPermissionGuard.can(authentication, " +
                    "'tenant.finance.read')"
    )
    public ResponseEntity<PageResponse<ExpenseResponse>>
    findExpenses(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) UUID categoryId,
            @RequestParam(required = false) ExpenseStatus status,

            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
            LocalDate dueFrom,

            @RequestParam(required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
            LocalDate dueTo,

            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {

        return ok(
                recordMapper.expenseResponsePage(tenantId(jwt), queries.findExpenses(
                                tenantId(jwt),
                                categoryId,
                                status,
                                dueFrom,
                                dueTo,
                                page,
                                size
                        ))
        );
    }

    @GetMapping("/expenses/{id}")
    @PreAuthorize(
            "@tenantPermissionGuard.can(authentication, " +
                    "'tenant.finance.read')"
    )
    public ResponseEntity<ExpenseDetailsResponse> getExpense(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID id
    ) {

        return ok(
                recordMapper.expenseDetailsResponse(tenantId(jwt), 
                        expenses.getExpense(
                                tenantId(jwt),
                                id
                        )
                )
        );
    }

    @PostMapping("/expenses/{id}/approve")
    @PreAuthorize(
            "@tenantPermissionGuard.can(authentication, " +
                    "'tenant.finance.payment.approve')"
    )
    public ResponseEntity<ExpenseHistoryResponse> approveExpense(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID id,
            @RequestHeader("Idempotency-Key") String key
    ) {

        return operation(
                expenses.approveExpense(
                        new ApproveExpenseCommand(
                                tenantId(jwt),
                                id,
                                actorId(jwt),
                                key
                        )
                ),
                value -> recordMapper.expenseHistoryResponse(tenantId(jwt), value)
        );
    }

    @PostMapping("/expenses/{id}/cancel")
    @PreAuthorize(
            "@tenantPermissionGuard.can(authentication, " +
                    "'tenant.finance.manage')"
    )
    public ResponseEntity<ExpenseHistoryResponse> cancelExpense(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID id,
            @RequestHeader("Idempotency-Key") String key,
            @Valid @RequestBody CancelExpenseRequest request
    ) {

        return operation(
                expenses.cancelExpense(
                        new CancelExpenseCommand(
                                tenantId(jwt),
                                id,
                                actorId(jwt),
                                request.reason(),
                                key
                        )
                ),
                value -> recordMapper.expenseHistoryResponse(tenantId(jwt), value)
        );
    }

    // =========================================================
    // PAGAMENTOS
    // =========================================================

    @PostMapping("/expenses/{id}/payments")
    @PreAuthorize(
            "@tenantPermissionGuard.can(authentication, " +
                    "'tenant.finance.payment.execute')"
    )
    public ResponseEntity<ExpensePaymentResponse> registerPayment(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID id,
            @RequestHeader("Idempotency-Key") String key,
            @Valid @RequestBody RegisterExpensePaymentRequest request
    ) {

        ExpensePaymentCommand command =
                new ExpensePaymentCommand(
                        tenantId(jwt),
                        id,
                        actorId(jwt),
                        Money.of(request.amount()),
                        request.method(),
                        request.notes(),
                        request.paidAt(),
                        key
                );

        return operation(
                expenses.registerPayment(command),
                value -> recordMapper.expensePaymentResponse(tenantId(jwt), value)
        );
    }

    @GetMapping("/expenses/{id}/payments")
    @PreAuthorize(
            "@tenantPermissionGuard.can(authentication, " +
                    "'tenant.finance.read')"
    )
    public ResponseEntity<PageResponse<ExpensePaymentResponse>>
    findPayments(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID id,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {

        return ok(
                recordMapper.expensePaymentResponsePage(tenantId(jwt), queries.findPayments(
                                tenantId(jwt),
                                id,
                                page,
                                size
                        ))
        );
    }

    // =========================================================
    // REVERSÕES
    // =========================================================

    @PostMapping("/expense-payments/{id}/reversals")
    @PreAuthorize(
            "@tenantPermissionGuard.can(authentication, " +
                    "'tenant.finance.expense.reversal.execute')"
    )
    public ResponseEntity<ExpenseReversalResponse> registerReversal(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID id,
            @RequestHeader("Idempotency-Key") String key,
            @Valid @RequestBody RegisterExpenseReversalRequest request
    ) {

        ExpenseReversalCommand command =
                new ExpenseReversalCommand(
                        tenantId(jwt),
                        id,
                        actorId(jwt),
                        Money.of(request.amount()),
                        request.reason(),
                        request.reversedAt(),
                        key
                );

        return operation(
                expenses.registerReversal(command),
                value -> recordMapper.expenseReversalResponse(tenantId(jwt), value)
        );
    }

    @GetMapping("/expense-payments/{id}/reversals")
    @PreAuthorize(
            "@tenantPermissionGuard.can(authentication, " +
                    "'tenant.finance.read')"
    )
    public ResponseEntity<PageResponse<ExpenseReversalResponse>>
    findReversals(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID id,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {

        return ok(
                recordMapper.expenseReversalResponsePage(tenantId(jwt), queries.findReversals(
                                tenantId(jwt),
                                id,
                                page,
                                size
                        ))
        );
    }

    // =========================================================
    // HISTÓRICO
    // =========================================================

    @GetMapping("/expenses/{id}/history")
    @PreAuthorize(
            "@tenantPermissionGuard.can(authentication, " +
                    "'tenant.finance.read')"
    )
    public ResponseEntity<PageResponse<ExpenseHistoryResponse>>
    findHistory(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID id,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {

        return ok(
                recordMapper.expenseHistoryResponsePage(tenantId(jwt), queries.findHistory(
                                tenantId(jwt),
                                id,
                                page,
                                size
                        ))
        );
    }
}
