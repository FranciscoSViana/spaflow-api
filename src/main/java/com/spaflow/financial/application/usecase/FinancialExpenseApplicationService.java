package com.spaflow.financial.application.usecase;

import com.spaflow.financial.application.exception.FinancialExpenseApplicationException;
import com.spaflow.financial.application.port.in.FinancialExpenseUseCase;
import com.spaflow.financial.application.port.in.FinancialUseCase.OperationResult;
import com.spaflow.financial.application.port.out.*;
import com.spaflow.financial.domain.model.*;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static com.spaflow.financial.application.exception.FinancialExpenseApplicationException.Code.*;
import static com.spaflow.financial.application.usecase.FinancialExpenseOperationValidator.*;

@Service
@Transactional(isolation = Isolation.READ_COMMITTED)
public class FinancialExpenseApplicationService
        implements FinancialExpenseUseCase {

    private static final String EXPENSE_CREATE =
            "EXPENSE_CREATE";

    private static final String EXPENSE_APPROVE =
            "EXPENSE_APPROVE";

    private static final String EXPENSE_PAYMENT =
            "EXPENSE_PAYMENT";

    private static final String EXPENSE_REVERSAL =
            "EXPENSE_REVERSAL";

    private static final String EXPENSE_CANCEL =
            "EXPENSE_CANCEL";

    private final FinancialExpenseCategoryRepositoryPort categories;
    private final FinancialExpenseRepositoryPort expenses;
    private final FinancialExpensePaymentRepositoryPort payments;
    private final FinancialExpenseReversalRepositoryPort reversals;
    private final FinancialExpenseHistoryRepositoryPort histories;
    private final FinancialExpenseBalanceService balances;
    private final FinancialIdempotencyService idempotency;

    public FinancialExpenseApplicationService(
            FinancialExpenseCategoryRepositoryPort categories,
            FinancialExpenseRepositoryPort expenses,
            FinancialExpensePaymentRepositoryPort payments,
            FinancialExpenseReversalRepositoryPort reversals,
            FinancialExpenseHistoryRepositoryPort histories,
            FinancialExpenseBalanceService balances,
            FinancialIdempotencyService idempotency
    ) {
        this.categories = categories;
        this.expenses = expenses;
        this.payments = payments;
        this.reversals = reversals;
        this.histories = histories;
        this.balances = balances;
        this.idempotency = idempotency;
    }

    // =========================================================
    // CATEGORIAS
    // =========================================================

    @Override
    public FinancialExpenseCategory createCategory(
            UUID tenantId,
            String name,
            String description
    ) {

        requireTenant(tenantId);

        String normalizedName = requiredText(
                name,
                "Nome da categoria",
                120
        );

        String normalizedDescription = optionalText(
                description,
                "Descrição da categoria",
                500
        );

        if (categories.findByName(
                tenantId,
                normalizedName
        ).isPresent()) {

            throw categoryAlreadyExists();
        }

        FinancialExpenseCategory category =
                FinancialExpenseCategory.create(
                        tenantId,
                        normalizedName,
                        normalizedDescription,
                        now()
                );

        try {

            categories.insert(category);

        } catch (DuplicateKeyException exception) {

            throw categoryAlreadyExists();
        }

        return category;
    }

    @Override
    public FinancialExpenseCategory updateCategory(
            UUID tenantId,
            UUID categoryId,
            String name,
            String description
    ) {

        requireTenant(tenantId);
        requireId(categoryId, "Categoria");

        String normalizedName = requiredText(
                name,
                "Nome da categoria",
                120
        );

        String normalizedDescription = optionalText(
                description,
                "Descrição da categoria",
                500
        );

        FinancialExpenseCategory current =
                lockCategory(
                        tenantId,
                        categoryId
                );

        categories.findByName(
                tenantId,
                normalizedName
        ).ifPresent(existing -> {

            if (!existing.id().equals(categoryId)) {
                throw categoryAlreadyExists();
            }
        });

        FinancialExpenseCategory updated =
                current.update(
                        normalizedName,
                        normalizedDescription,
                        now()
                );

        try {

            if (!categories.update(updated)) {
                throw concurrentModification();
            }

        } catch (DuplicateKeyException exception) {

            throw categoryAlreadyExists();
        }

        return updated;
    }

    @Override
    public FinancialExpenseCategory changeCategoryStatus(
            UUID tenantId,
            UUID categoryId,
            boolean active
    ) {

        requireTenant(tenantId);
        requireId(categoryId, "Categoria");

        FinancialExpenseCategory current =
                lockCategory(
                        tenantId,
                        categoryId
                );

        if (current.active() == active) {
            return current;
        }

        Instant time = now();

        FinancialExpenseCategory updated = active
                ? current.activate(time)
                : current.deactivate(time);

        if (!categories.update(updated)) {

            throw concurrentModification();
        }

        return updated;
    }

    // =========================================================
    // CRIAÇÃO DE DESPESA
    // =========================================================

    @Override
    public OperationResult<FinancialExpense> createExpense(
            CreateExpenseCommand command
    ) {

        requireCommand(command);

        validateOperation(
                command.tenantId(),
                command.actorId(),
                command.idempotencyKey()
        );

        requireId(
                command.categoryId(),
                "Categoria"
        );

        requirePositiveAmount(command.amount());

        String fingerprint =
                FinancialExpenseRequestFingerprint
                        .createExpense(command);

        idempotency.acquire(
                command.tenantId(),
                EXPENSE_CREATE,
                command.idempotencyKey()
        );

        var existing = expenses.findByIdempotencyKey(
                command.tenantId(),
                command.idempotencyKey()
        );

        if (existing.isPresent()) {

            FinancialExpense expense = existing.get();

            idempotency.validateReplay(
                    expense.requestFingerprint(),
                    fingerprint
            );

            return replayed(expense);
        }

        FinancialExpenseCategory category =
                lockCategory(
                        command.tenantId(),
                        command.categoryId()
                );

        if (!category.active()) {

            throw new FinancialExpenseApplicationException(
                    CATEGORY_INACTIVE,
                    "Categoria de despesa inativa."
            );
        }

        Instant time = now();

        FinancialExpense expense =
                FinancialExpense.create(
                        command.tenantId(),
                        category,
                        command.description(),
                        command.supplierName(),
                        command.documentReference(),
                        command.notes(),
                        command.amount(),
                        command.competenceDate(),
                        command.dueDate(),
                        command.idempotencyKey(),
                        fingerprint,
                        command.actorId(),
                        time
                );

        expenses.insert(expense);

        appendHistory(
                null,
                expense,
                ExpenseEventType.CREATED,
                null,
                null,
                null,
                command.idempotencyKey(),
                fingerprint,
                command.actorId(),
                time
        );

        return created(expense);
    }

    // =========================================================
    // APROVAÇÃO
    // =========================================================

    @Override
    public OperationResult<FinancialExpenseHistory> approveExpense(
            ApproveExpenseCommand command
    ) {

        requireCommand(command);

        validateOperation(
                command.tenantId(),
                command.actorId(),
                command.idempotencyKey()
        );

        requireId(
                command.expenseId(),
                "Despesa"
        );

        String fingerprint =
                FinancialExpenseRequestFingerprint
                        .approveExpense(command);

        idempotency.acquire(
                command.tenantId(),
                EXPENSE_APPROVE,
                command.idempotencyKey()
        );

        var existing = histories.findByOperation(
                command.tenantId(),
                ExpenseEventType.APPROVED,
                command.idempotencyKey()
        );

        if (existing.isPresent()) {

            FinancialExpenseHistory history = existing.get();

            idempotency.validateReplay(
                    history.requestFingerprint(),
                    fingerprint
            );

            return replayed(history);
        }

        FinancialExpense current =
                lockExpense(
                        command.tenantId(),
                        command.expenseId()
                );

        Instant time = now();

        FinancialExpense approved =
                current.approve(
                        command.actorId(),
                        time
                );

        updateExpense(current, approved);

        FinancialExpenseHistory history =
                appendHistory(
                        current,
                        approved,
                        ExpenseEventType.APPROVED,
                        null,
                        null,
                        null,
                        command.idempotencyKey(),
                        fingerprint,
                        command.actorId(),
                        time
                );

        return created(history);
    }

    // =========================================================
    // PAGAMENTO DE DESPESA
    // =========================================================

    @Override
    public OperationResult<FinancialExpensePayment> registerPayment(
            ExpensePaymentCommand command
    ) {

        requireCommand(command);

        validateOperation(
                command.tenantId(),
                command.actorId(),
                command.idempotencyKey()
        );

        requireId(
                command.expenseId(),
                "Despesa"
        );

        requirePositiveAmount(command.amount());

        if (command.method() == null) {

            throw invalidOperation(
                    "Método de pagamento obrigatório."
            );
        }

        String fingerprint =
                FinancialExpenseRequestFingerprint
                        .registerPayment(command);

        idempotency.acquire(
                command.tenantId(),
                EXPENSE_PAYMENT,
                command.idempotencyKey()
        );

        var existing = payments.findByIdempotencyKey(
                command.tenantId(),
                command.idempotencyKey()
        );

        if (existing.isPresent()) {

            FinancialExpensePayment payment = existing.get();

            idempotency.validateReplay(
                    payment.requestFingerprint(),
                    fingerprint
            );

            return replayed(payment);
        }

        FinancialExpense current =
                lockExpense(
                        command.tenantId(),
                        command.expenseId()
                );

        FinancialExpenseBalanceService.Totals totals =
                balances.loadTotals(
                        current.tenantId(),
                        current.id()
                );

        Instant time = now();

        Instant paidAt = resolveOccurredAt(
                command.paidAt(),
                time
        );

        FinancialExpense updated =
                current.registerPayment(
                        command.amount(),
                        totals.totalPaid(),
                        totals.totalReversed(),
                        time
                );

        FinancialExpensePayment payment =
                FinancialExpensePayment.create(
                        current.tenantId(),
                        current.id(),
                        command.amount(),
                        command.method(),
                        command.idempotencyKey(),
                        fingerprint,
                        command.notes(),
                        paidAt,
                        command.actorId(),
                        time
                );

        payments.insert(payment);

        updateExpense(current, updated);

        appendHistory(
                current,
                updated,
                ExpenseEventType.PAYMENT_REGISTERED,
                payment.id(),
                null,
                null,
                command.idempotencyKey(),
                fingerprint,
                command.actorId(),
                time
        );

        return created(payment);
    }

    // =========================================================
    // REVERSÃO DE PAGAMENTO
    // =========================================================

    @Override
    public OperationResult<FinancialExpenseReversal> registerReversal(
            ExpenseReversalCommand command
    ) {

        requireCommand(command);

        validateOperation(
                command.tenantId(),
                command.actorId(),
                command.idempotencyKey()
        );

        requireId(
                command.paymentId(),
                "Pagamento"
        );

        requirePositiveAmount(command.amount());

        String reason = requiredText(
                command.reason(),
                "Motivo da reversão",
                500
        );

        String fingerprint =
                FinancialExpenseRequestFingerprint
                        .registerReversal(command);

        idempotency.acquire(
                command.tenantId(),
                EXPENSE_REVERSAL,
                command.idempotencyKey()
        );

        var existing = reversals.findByIdempotencyKey(
                command.tenantId(),
                command.idempotencyKey()
        );

        if (existing.isPresent()) {

            FinancialExpenseReversal reversal =
                    existing.get();

            idempotency.validateReplay(
                    reversal.requestFingerprint(),
                    fingerprint
            );

            return replayed(reversal);
        }

        FinancialExpensePayment payment =
                payments.findById(
                        command.tenantId(),
                        command.paymentId()
                ).orElseThrow(
                        this::paymentNotFound
                );

        FinancialExpense current =
                lockExpense(
                        command.tenantId(),
                        payment.expenseId()
                );

        FinancialExpenseBalanceService.Totals totals =
                balances.loadTotals(
                        current.tenantId(),
                        current.id()
                );

        FinancialTotal paymentReversed =
                balances.loadPaymentReversals(
                        current.tenantId(),
                        payment.id()
                );

        Instant time = now();

        Instant reversedAt = resolveOccurredAt(
                command.reversedAt(),
                time
        );

        validateReversalDate(
                payment.paidAt(),
                reversedAt
        );

        FinancialExpenseReversal reversal =
                FinancialExpenseReversal.create(
                        payment,
                        command.amount(),
                        paymentReversed,
                        reason,
                        command.idempotencyKey(),
                        fingerprint,
                        reversedAt,
                        command.actorId(),
                        time
                );

        FinancialExpense updated =
                current.registerReversal(
                        reversal.amount(),
                        totals.totalPaid(),
                        totals.totalReversed(),
                        time
                );

        reversals.insert(reversal);

        updateExpense(current, updated);

        appendHistory(
                current,
                updated,
                ExpenseEventType.PAYMENT_REVERSED,
                payment.id(),
                reversal.id(),
                reversal.reason(),
                command.idempotencyKey(),
                fingerprint,
                command.actorId(),
                time
        );

        return created(reversal);
    }

    // =========================================================
    // CANCELAMENTO
    // =========================================================

    @Override
    public OperationResult<FinancialExpenseHistory> cancelExpense(
            CancelExpenseCommand command
    ) {

        requireCommand(command);

        validateOperation(
                command.tenantId(),
                command.actorId(),
                command.idempotencyKey()
        );

        requireId(
                command.expenseId(),
                "Despesa"
        );

        String reason = requiredText(
                command.reason(),
                "Motivo do cancelamento",
                500
        );

        String fingerprint =
                FinancialExpenseRequestFingerprint
                        .cancelExpense(command);

        idempotency.acquire(
                command.tenantId(),
                EXPENSE_CANCEL,
                command.idempotencyKey()
        );

        var existing = histories.findByOperation(
                command.tenantId(),
                ExpenseEventType.CANCELLED,
                command.idempotencyKey()
        );

        if (existing.isPresent()) {

            FinancialExpenseHistory history =
                    existing.get();

            idempotency.validateReplay(
                    history.requestFingerprint(),
                    fingerprint
            );

            return replayed(history);
        }

        FinancialExpense current =
                lockExpense(
                        command.tenantId(),
                        command.expenseId()
                );

        FinancialExpenseBalanceService.Totals totals =
                balances.loadTotals(
                        current.tenantId(),
                        current.id()
                );

        Instant time = now();

        FinancialExpense cancelled =
                current.cancel(
                        command.actorId(),
                        reason,
                        totals.totalPaid(),
                        totals.totalReversed(),
                        time
                );

        updateExpense(current, cancelled);

        FinancialExpenseHistory history =
                appendHistory(
                        current,
                        cancelled,
                        ExpenseEventType.CANCELLED,
                        null,
                        null,
                        reason,
                        command.idempotencyKey(),
                        fingerprint,
                        command.actorId(),
                        time
                );

        return created(history);
    }

    // =========================================================
    // CONSULTA INDIVIDUAL
    // =========================================================

    @Override
    @Transactional(
            readOnly = true,
            isolation = Isolation.REPEATABLE_READ
    )
    public ExpenseDetails getExpense(
            UUID tenantId,
            UUID expenseId
    ) {

        requireTenant(tenantId);
        requireId(expenseId, "Despesa");

        FinancialExpense expense =
                expenses.findById(
                        tenantId,
                        expenseId
                ).orElseThrow(
                        this::expenseNotFound
                );

        return new ExpenseDetails(
                expense,
                balances.calculate(expense)
        );
    }

    // =========================================================
    // INFRAESTRUTURA INTERNA
    // =========================================================

    private FinancialExpenseCategory lockCategory(
            UUID tenantId,
            UUID categoryId
    ) {

        return categories.findByIdForUpdate(
                tenantId,
                categoryId
        ).orElseThrow(
                this::categoryNotFound
        );
    }

    private FinancialExpense lockExpense(
            UUID tenantId,
            UUID expenseId
    ) {

        return expenses.findByIdForUpdate(
                tenantId,
                expenseId
        ).orElseThrow(
                this::expenseNotFound
        );
    }

    private void updateExpense(
            FinancialExpense previous,
            FinancialExpense updated
    ) {

        if (!expenses.update(
                updated,
                previous.version()
        )) {

            throw concurrentModification();
        }
    }

    private FinancialExpenseHistory appendHistory(
            FinancialExpense previous,
            FinancialExpense updated,
            ExpenseEventType eventType,
            UUID paymentId,
            UUID reversalId,
            String reason,
            String idempotencyKey,
            String fingerprint,
            UUID actorId,
            Instant time
    ) {

        FinancialExpenseHistory history =
                FinancialExpenseHistory.create(
                        previous,
                        updated,
                        eventType,
                        paymentId,
                        reversalId,
                        reason,
                        idempotencyKey,
                        fingerprint,
                        actorId,
                        time
                );

        histories.insert(history);

        return history;
    }

    private void validateOperation(
            UUID tenantId,
            UUID actorId,
            String idempotencyKey
    ) {

        requireTenant(tenantId);
        requireActor(actorId);
        requireIdempotencyKey(idempotencyKey);
    }

    private void requireCommand(Object command) {

        if (command == null) {

            throw invalidOperation(
                    "Dados da operação obrigatórios."
            );
        }
    }

    private Instant now() {

        return Instant.now()
                .truncatedTo(ChronoUnit.MICROS);
    }

    private <T> OperationResult<T> created(T value) {

        return new OperationResult<>(
                value,
                false
        );
    }

    private <T> OperationResult<T> replayed(T value) {

        return new OperationResult<>(
                value,
                true
        );
    }

    private FinancialExpenseApplicationException
    categoryNotFound() {

        return new FinancialExpenseApplicationException(
                CATEGORY_NOT_FOUND,
                "Categoria de despesa não encontrada."
        );
    }

    private FinancialExpenseApplicationException
    categoryAlreadyExists() {

        return new FinancialExpenseApplicationException(
                CATEGORY_ALREADY_EXISTS,
                "Já existe uma categoria com este nome."
        );
    }

    private FinancialExpenseApplicationException
    expenseNotFound() {

        return new FinancialExpenseApplicationException(
                EXPENSE_NOT_FOUND,
                "Despesa não encontrada."
        );
    }

    private FinancialExpenseApplicationException
    paymentNotFound() {

        return new FinancialExpenseApplicationException(
                EXPENSE_PAYMENT_NOT_FOUND,
                "Pagamento de despesa não encontrado."
        );
    }

    private FinancialExpenseApplicationException
    concurrentModification() {

        return new FinancialExpenseApplicationException(
                CONCURRENT_MODIFICATION,
                "O registro foi alterado por outra operação."
        );
    }

    private FinancialExpenseApplicationException
    invalidOperation(String message) {

        return new FinancialExpenseApplicationException(
                INVALID_OPERATION,
                message
        );
    }
}
