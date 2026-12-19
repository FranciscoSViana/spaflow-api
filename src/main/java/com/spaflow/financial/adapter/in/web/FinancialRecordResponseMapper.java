package com.spaflow.financial.adapter.in.web;

import com.spaflow.financial.adapter.in.web.dto.FinancialResponses.*;
import com.spaflow.financial.adapter.in.web.dto.CashFlowResponses.MovementResponse;
import com.spaflow.financial.adapter.in.web.dto.FinancialActorResponse;
import com.spaflow.shared.application.port.out.TenantMemberIdentityQueryPort;
import com.spaflow.financial.adapter.in.web.dto.FinancialExpenseResponses.*;
import com.spaflow.financial.application.model.FinancialPage;
import com.spaflow.financial.application.port.in.FinancialUseCase;
import com.spaflow.financial.application.port.in.FinancialExpenseUseCase;
import com.spaflow.financial.domain.model.*;
import com.spaflow.shared.application.port.out.BusinessRecordNumberQueryPort;
import com.spaflow.shared.application.port.out.BusinessRecordNumberQueryPort.TenantRecordType;
import org.springframework.stereotype.Component;
import java.util.*;
import java.util.function.*;

@Component
public class FinancialRecordResponseMapper {
    private final BusinessRecordNumberQueryPort numbers;

    private final TenantMemberIdentityQueryPort identities;

    public FinancialRecordResponseMapper(BusinessRecordNumberQueryPort numbers,
                                         TenantMemberIdentityQueryPort identities) {
        this.numbers = numbers;
        this.identities = identities;
    }

    @SafeVarargs
    private final <T> Function<UUID, FinancialActorResponse> actors(UUID tenant, List<T> rows,
            Function<T, UUID>... getters) {
        Set<UUID> userIds = new LinkedHashSet<>();
        for (T row : rows) {
            for (Function<T, UUID> getter : getters) {
                UUID id = getter.apply(row);
                if (id != null) userIds.add(id);
            }
        }
        var found = userIds.isEmpty() ? Map.<UUID, TenantMemberIdentityQueryPort.MemberIdentity>of()
                : identities.findByUserIds(tenant, userIds);
        return id -> id == null ? null : FinancialActorResponse.from(found.get(id));
    }

    private <T> BiFunction<TenantRecordType, UUID, String> lookup(UUID tenant, List<T> rows,
            Map<TenantRecordType, Function<T, UUID>> references) {
        Map<TenantRecordType, Map<UUID, String>> result = new EnumMap<>(TenantRecordType.class);
        references.forEach((type, getter) -> {
            var ids = rows.stream().map(getter).filter(Objects::nonNull).distinct().toList();
            if (!ids.isEmpty()) result.put(type, numbers.tenantNumbers(type, tenant, ids));
        });
        return (type, id) -> id == null ? null : BusinessRecordNumberQueryPort.requireNumber(
                result.getOrDefault(type, Map.of()), id);
    }

    public ReceivableResponse receivableResponse(UUID tenant, FinancialReceivable value) {
        return ReceivableResponse.from(value, lookup(tenant, List.of(value), Map.of(TenantRecordType.FINANCIAL_RECEIVABLE, FinancialReceivable::id, TenantRecordType.BOOKING, FinancialReceivable::appointmentId)));
    }

    public PageResponse<ReceivableResponse> receivableResponsePage(UUID tenant, FinancialPage<FinancialReceivable> page) {
        var found = lookup(tenant, page.content(), Map.of(TenantRecordType.FINANCIAL_RECEIVABLE, FinancialReceivable::id, TenantRecordType.BOOKING, FinancialReceivable::appointmentId));
        return new PageResponse<>(page.content().stream().map(value -> ReceivableResponse.from(value, found)).toList(),
                page.page(), page.size(), page.hasNext());
    }

    public PaymentResponse paymentResponse(UUID tenant, FinancialPayment value) {
        return PaymentResponse.from(value, lookup(tenant, List.of(value), Map.of(TenantRecordType.FINANCIAL_PAYMENT, FinancialPayment::id, TenantRecordType.FINANCIAL_RECEIVABLE, FinancialPayment::receivableId)), actors(tenant, List.of(value), FinancialPayment::createdBy));
    }

    public PageResponse<PaymentResponse> paymentResponsePage(UUID tenant, FinancialPage<FinancialPayment> page) {
        var found = lookup(tenant, page.content(), Map.of(TenantRecordType.FINANCIAL_PAYMENT, FinancialPayment::id, TenantRecordType.FINANCIAL_RECEIVABLE, FinancialPayment::receivableId));
        var actorLookup = actors(tenant, page.content(), FinancialPayment::createdBy);
        return new PageResponse<>(page.content().stream().map(value -> PaymentResponse.from(value, found, actorLookup)).toList(),
                page.page(), page.size(), page.hasNext());
    }

    public RefundResponse refundResponse(UUID tenant, FinancialRefund value) {
        return RefundResponse.from(value, lookup(tenant, List.of(value), Map.of(TenantRecordType.FINANCIAL_REFUND, FinancialRefund::id, TenantRecordType.FINANCIAL_PAYMENT, FinancialRefund::paymentId)), actors(tenant, List.of(value), FinancialRefund::createdBy));
    }

    public PageResponse<RefundResponse> refundResponsePage(UUID tenant, FinancialPage<FinancialRefund> page) {
        var found = lookup(tenant, page.content(), Map.of(TenantRecordType.FINANCIAL_REFUND, FinancialRefund::id, TenantRecordType.FINANCIAL_PAYMENT, FinancialRefund::paymentId));
        var actorLookup = actors(tenant, page.content(), FinancialRefund::createdBy);
        return new PageResponse<>(page.content().stream().map(value -> RefundResponse.from(value, found, actorLookup)).toList(),
                page.page(), page.size(), page.hasNext());
    }

    public DiscountResponse discountResponse(UUID tenant, FinancialDiscountAudit value) {
        return DiscountResponse.from(value, lookup(tenant, List.of(value), Map.of(TenantRecordType.FINANCIAL_RECEIVABLE, FinancialDiscountAudit::receivableId)), actors(tenant, List.of(value), FinancialDiscountAudit::createdBy));
    }

    public PageResponse<DiscountResponse> discountResponsePage(UUID tenant, FinancialPage<FinancialDiscountAudit> page) {
        var found = lookup(tenant, page.content(), Map.of(TenantRecordType.FINANCIAL_RECEIVABLE, FinancialDiscountAudit::receivableId));
        var actorLookup = actors(tenant, page.content(), FinancialDiscountAudit::createdBy);
        return new PageResponse<>(page.content().stream().map(value -> DiscountResponse.from(value, found, actorLookup)).toList(),
                page.page(), page.size(), page.hasNext());
    }

    public CategoryResponse categoryResponse(UUID tenant, FinancialExpenseCategory value) {
        return CategoryResponse.from(value, lookup(tenant, List.of(value), Map.of(TenantRecordType.FINANCIAL_EXPENSE_CATEGORY, FinancialExpenseCategory::id)));
    }

    public PageResponse<CategoryResponse> categoryResponsePage(UUID tenant, FinancialPage<FinancialExpenseCategory> page) {
        var found = lookup(tenant, page.content(), Map.of(TenantRecordType.FINANCIAL_EXPENSE_CATEGORY, FinancialExpenseCategory::id));
        return new PageResponse<>(page.content().stream().map(value -> CategoryResponse.from(value, found)).toList(),
                page.page(), page.size(), page.hasNext());
    }

    public ExpenseResponse expenseResponse(UUID tenant, FinancialExpense value) {
        return ExpenseResponse.from(value, lookup(tenant, List.of(value), Map.of(TenantRecordType.FINANCIAL_EXPENSE, FinancialExpense::id, TenantRecordType.FINANCIAL_EXPENSE_CATEGORY, FinancialExpense::categoryId)), actors(tenant, List.of(value), FinancialExpense::createdBy, FinancialExpense::approvedBy, FinancialExpense::cancelledBy));
    }

    public PageResponse<ExpenseResponse> expenseResponsePage(UUID tenant, FinancialPage<FinancialExpense> page) {
        var found = lookup(tenant, page.content(), Map.of(TenantRecordType.FINANCIAL_EXPENSE, FinancialExpense::id, TenantRecordType.FINANCIAL_EXPENSE_CATEGORY, FinancialExpense::categoryId));
        var actorLookup = actors(tenant, page.content(), FinancialExpense::createdBy, FinancialExpense::approvedBy, FinancialExpense::cancelledBy);
        return new PageResponse<>(page.content().stream().map(value -> ExpenseResponse.from(value, found, actorLookup)).toList(),
                page.page(), page.size(), page.hasNext());
    }

    public ExpensePaymentResponse expensePaymentResponse(UUID tenant, FinancialExpensePayment value) {
        return ExpensePaymentResponse.from(value, lookup(tenant, List.of(value), Map.of(TenantRecordType.FINANCIAL_EXPENSE_PAYMENT, FinancialExpensePayment::id, TenantRecordType.FINANCIAL_EXPENSE, FinancialExpensePayment::expenseId)), actors(tenant, List.of(value), FinancialExpensePayment::createdBy));
    }

    public PageResponse<ExpensePaymentResponse> expensePaymentResponsePage(UUID tenant, FinancialPage<FinancialExpensePayment> page) {
        var found = lookup(tenant, page.content(), Map.of(TenantRecordType.FINANCIAL_EXPENSE_PAYMENT, FinancialExpensePayment::id, TenantRecordType.FINANCIAL_EXPENSE, FinancialExpensePayment::expenseId));
        var actorLookup = actors(tenant, page.content(), FinancialExpensePayment::createdBy);
        return new PageResponse<>(page.content().stream().map(value -> ExpensePaymentResponse.from(value, found, actorLookup)).toList(),
                page.page(), page.size(), page.hasNext());
    }

    public ExpenseReversalResponse expenseReversalResponse(UUID tenant, FinancialExpenseReversal value) {
        return ExpenseReversalResponse.from(value, lookup(tenant, List.of(value), Map.of(TenantRecordType.FINANCIAL_EXPENSE_REVERSAL, FinancialExpenseReversal::id, TenantRecordType.FINANCIAL_EXPENSE_PAYMENT, FinancialExpenseReversal::paymentId)), actors(tenant, List.of(value), FinancialExpenseReversal::createdBy));
    }

    public PageResponse<ExpenseReversalResponse> expenseReversalResponsePage(UUID tenant, FinancialPage<FinancialExpenseReversal> page) {
        var found = lookup(tenant, page.content(), Map.of(TenantRecordType.FINANCIAL_EXPENSE_REVERSAL, FinancialExpenseReversal::id, TenantRecordType.FINANCIAL_EXPENSE_PAYMENT, FinancialExpenseReversal::paymentId));
        var actorLookup = actors(tenant, page.content(), FinancialExpenseReversal::createdBy);
        return new PageResponse<>(page.content().stream().map(value -> ExpenseReversalResponse.from(value, found, actorLookup)).toList(),
                page.page(), page.size(), page.hasNext());
    }

    public ExpenseHistoryResponse expenseHistoryResponse(UUID tenant, FinancialExpenseHistory value) {
        return ExpenseHistoryResponse.from(value, lookup(tenant, List.of(value), Map.of(TenantRecordType.FINANCIAL_EXPENSE, FinancialExpenseHistory::expenseId, TenantRecordType.FINANCIAL_EXPENSE_PAYMENT, FinancialExpenseHistory::paymentId, TenantRecordType.FINANCIAL_EXPENSE_REVERSAL, FinancialExpenseHistory::reversalId)), actors(tenant, List.of(value), FinancialExpenseHistory::actorId));
    }

    public PageResponse<ExpenseHistoryResponse> expenseHistoryResponsePage(UUID tenant, FinancialPage<FinancialExpenseHistory> page) {
        var found = lookup(tenant, page.content(), Map.of(TenantRecordType.FINANCIAL_EXPENSE, FinancialExpenseHistory::expenseId, TenantRecordType.FINANCIAL_EXPENSE_PAYMENT, FinancialExpenseHistory::paymentId, TenantRecordType.FINANCIAL_EXPENSE_REVERSAL, FinancialExpenseHistory::reversalId));
        var actorLookup = actors(tenant, page.content(), FinancialExpenseHistory::actorId);
        return new PageResponse<>(page.content().stream().map(value -> ExpenseHistoryResponse.from(value, found, actorLookup)).toList(),
                page.page(), page.size(), page.hasNext());
    }

    public ReceivableDetailsResponse receivableDetailsResponse(UUID tenant, FinancialUseCase.ReceivableDetails value) {
        return ReceivableDetailsResponse.from(value, lookup(tenant, List.of(value.receivable()), Map.of(TenantRecordType.FINANCIAL_RECEIVABLE, FinancialReceivable::id, TenantRecordType.BOOKING, FinancialReceivable::appointmentId)));
    }

    public ExpenseDetailsResponse expenseDetailsResponse(UUID tenant, FinancialExpenseUseCase.ExpenseDetails value) {
        return ExpenseDetailsResponse.from(value, lookup(tenant, List.of(value.expense()), Map.of(TenantRecordType.FINANCIAL_EXPENSE, FinancialExpense::id, TenantRecordType.FINANCIAL_EXPENSE_CATEGORY, FinancialExpense::categoryId)),
                actors(tenant, List.of(value.expense()), FinancialExpense::createdBy, FinancialExpense::approvedBy, FinancialExpense::cancelledBy));
    }

    public PageResponse<MovementResponse> cashFlowMovementResponsePage(UUID tenant,
            FinancialPage<CashFlowMovement> page) {
        Map<TenantRecordType, Set<UUID>> ids = new EnumMap<>(TenantRecordType.class);
        for (CashFlowMovement row : page.content()) {
            if (!tenant.equals(row.tenantId())) {
                throw new IllegalStateException("Cash flow tenant mismatch");
            }
            ids.computeIfAbsent(movementType(row.type()), ignored -> new LinkedHashSet<>()).add(row.id());
            ids.computeIfAbsent(referenceType(row.type()), ignored -> new LinkedHashSet<>()).add(row.referenceId());
        }
        Map<TenantRecordType, Map<UUID, String>> found = new EnumMap<>(TenantRecordType.class);
        ids.forEach((type, values) -> found.put(type, numbers.tenantNumbers(type, tenant, values)));
        return new PageResponse<>(page.content().stream().map(row -> MovementResponse.from(row,
                BusinessRecordNumberQueryPort.requireNumber(found.get(movementType(row.type())), row.id()),
                BusinessRecordNumberQueryPort.requireNumber(found.get(referenceType(row.type())), row.referenceId())
        )).toList(), page.page(), page.size(), page.hasNext());
    }

    private static TenantRecordType movementType(CashFlowMovementType type) {
        return switch (type) {
            case CUSTOMER_PAYMENT -> TenantRecordType.FINANCIAL_PAYMENT;
            case CUSTOMER_REFUND -> TenantRecordType.FINANCIAL_REFUND;
            case EXPENSE_PAYMENT -> TenantRecordType.FINANCIAL_EXPENSE_PAYMENT;
            case EXPENSE_REVERSAL -> TenantRecordType.FINANCIAL_EXPENSE_REVERSAL;
        };
    }

    private static TenantRecordType referenceType(CashFlowMovementType type) {
        return switch (type) {
            case CUSTOMER_PAYMENT -> TenantRecordType.FINANCIAL_RECEIVABLE;
            case CUSTOMER_REFUND -> TenantRecordType.FINANCIAL_PAYMENT;
            case EXPENSE_PAYMENT -> TenantRecordType.FINANCIAL_EXPENSE;
            case EXPENSE_REVERSAL -> TenantRecordType.FINANCIAL_EXPENSE_PAYMENT;
        };
    }
}
