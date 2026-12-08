package com.spaflow.financial.application.usecase;

import com.spaflow.financial.application.exception.FinancialApplicationException;
import com.spaflow.financial.application.port.in.FinancialUseCase;
import com.spaflow.financial.application.port.out.*;
import com.spaflow.financial.domain.event.FinancialPaymentReceivedEvent;
import com.spaflow.financial.domain.event.FinancialPaymentRefundedEvent;
import com.spaflow.financial.domain.model.*;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import static com.spaflow.financial.application.exception.FinancialApplicationException.Code.*;

@Service
public class FinancialApplicationService implements FinancialUseCase {

    private static final String PAYMENT_OPERATION = "PAYMENT";

    private static final String REFUND_OPERATION = "REFUND";

    private static final String DISCOUNT_OPERATION = "DISCOUNT";

    private static final Set<String> ELIGIBLE_BOOKING_STATUSES = Set.of("CONFIRMED", "COMPLETED");

    private final FinancialBookingQueryPort bookings;

    private final FinancialReceivableRepositoryPort receivables;

    private final FinancialPaymentRepositoryPort payments;

    private final FinancialRefundRepositoryPort refunds;

    private final FinancialDiscountAuditRepositoryPort discounts;

    private final FinancialBalanceService balances;

    private final FinancialIdempotencyService idempotency;

    private final ApplicationEventPublisher eventPublisher;

    public FinancialApplicationService(
            FinancialBookingQueryPort bookings,
            FinancialReceivableRepositoryPort receivables,
            FinancialPaymentRepositoryPort payments,
            FinancialRefundRepositoryPort refunds,
            FinancialDiscountAuditRepositoryPort discounts,
            FinancialBalanceService balances,
            FinancialIdempotencyService idempotency,
            ApplicationEventPublisher eventPublisher
    ) {

        this.bookings = bookings;
        this.receivables = receivables;
        this.payments = payments;
        this.refunds = refunds;
        this.discounts = discounts;
        this.balances = balances;
        this.idempotency = idempotency;

        this.eventPublisher =
                Objects.requireNonNull(eventPublisher);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public OperationResult<FinancialReceivable> createReceivable(
            UUID tenantId,
            UUID appointmentId
    ) {

        requireId(tenantId, "Tenant");
        requireId(appointmentId, "Agendamento");

        var booking = bookings.findByIdForUpdate(
                        tenantId,
                        appointmentId
                )
                .orElseThrow(() -> error(
                        BOOKING_NOT_FOUND,
                        "Agendamento não encontrado."
                ));

        var existing = receivables.findByAppointmentId(
                tenantId,
                appointmentId
        );

        if (existing.isPresent()) {

            return new OperationResult<>(
                    existing.get(),
                    true
            );
        }

        if (!ELIGIBLE_BOOKING_STATUSES.contains(
                booking.status()
        )) {

            throw error(
                    BOOKING_NOT_ELIGIBLE,
                    "Agendamento não elegível para criação de recebível."
            );
        }

        var receivable = FinancialReceivable.create(
                tenantId,
                appointmentId,
                Money.of(booking.price()),
                now()
        );

        receivables.insert(receivable);

        return new OperationResult<>(
                receivable,
                false
        );
    }

    @Override
    @Transactional(
            readOnly = true,
            isolation = Isolation.REPEATABLE_READ
    )
    public ReceivableDetails getReceivable(
            UUID tenantId,
            UUID receivableId
    ) {

        requireId(tenantId, "Tenant");
        requireId(receivableId, "Recebível");

        var receivable = receivables.findById(
                        tenantId,
                        receivableId
                )
                .orElseThrow(() -> error(
                        RECEIVABLE_NOT_FOUND,
                        "Recebível não encontrado."
                ));

        ReceivableBalance balance =
                balances.calculate(receivable);

        if (receivable.status() != balance.status()) {

            throw error(
                    INCONSISTENT_BALANCE,
                    "Status do recebível inconsistente."
            );
        }

        return new ReceivableDetails(
                receivable,
                balance
        );
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public OperationResult<FinancialDiscountAudit> applyDiscount(
            DiscountCommand command
    ) {

        requireCommand(command);

        requireId(command.tenantId(), "Tenant");
        requireId(command.receivableId(), "Recebível");
        requireId(command.actorId(), "Responsável");

        requireMoney(command.discount());

        String reason = normalizeRequiredText(
                command.reason(),
                500,
                "Justificativa"
        );

        String fingerprint =
                FinancialRequestFingerprint.calculate(
                        DISCOUNT_OPERATION,
                        command.tenantId().toString(),
                        command.receivableId().toString(),
                        command.actorId().toString(),
                        command.discount().amount().toPlainString(),
                        reason
                );

        idempotency.acquire(
                command.tenantId(),
                DISCOUNT_OPERATION,
                command.idempotencyKey()
        );

        var existing = discounts.findByIdempotencyKey(
                command.tenantId(),
                command.idempotencyKey()
        );

        if (existing.isPresent()) {

            idempotency.validateReplay(
                    existing.get().requestFingerprint(),
                    fingerprint
            );

            return new OperationResult<>(
                    existing.get(),
                    true
            );
        }

        var receivable = lockReceivable(
                command.tenantId(),
                command.receivableId()
        );

        var totals = loadConsistentTotals(receivable);

        Instant now = mutationTime(receivable);

        var updated = receivable.applyDiscount(
                command.discount(),
                totals.totalPaid(),
                totals.totalRefunded(),
                now
        );

        var audit = FinancialDiscountAudit.create(
                receivable,
                updated,
                reason,
                command.idempotencyKey(),
                fingerprint,
                command.actorId(),
                now
        );

        updateReceivable(receivable, updated);

        discounts.insert(audit);

        return new OperationResult<>(
                audit,
                false
        );
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public OperationResult<FinancialPayment> registerPayment(
            PaymentCommand command
    ) {

        requireCommand(command);

        requireId(command.tenantId(), "Tenant");
        requireId(command.receivableId(), "Recebível");
        requireId(command.actorId(), "Responsável");

        requirePositiveMoney(command.amount());

        if (command.method() == null) {

            throw error(
                    INVALID_OPERATION,
                    "Forma de pagamento obrigatória."
            );
        }

        String notes = normalizeOptionalText(
                command.notes(),
                1000,
                "Observações"
        );

        Instant requestedReceivedAt =
                normalizeInstant(command.receivedAt());

        String fingerprint =
                FinancialRequestFingerprint.calculate(
                        PAYMENT_OPERATION,
                        command.tenantId().toString(),
                        command.receivableId().toString(),
                        command.actorId().toString(),
                        command.amount().amount().toPlainString(),
                        command.method().name(),
                        notes,
                        instantValue(requestedReceivedAt)
                );

        idempotency.acquire(
                command.tenantId(),
                PAYMENT_OPERATION,
                command.idempotencyKey()
        );

        var existing = payments.findByIdempotencyKey(
                command.tenantId(),
                command.idempotencyKey()
        );

        if (existing.isPresent()) {

            idempotency.validateReplay(
                    existing.get().requestFingerprint(),
                    fingerprint
            );

            return new OperationResult<>(
                    existing.get(),
                    true
            );
        }

        var receivable = lockReceivable(
                command.tenantId(),
                command.receivableId()
        );

        var totals = loadConsistentTotals(receivable);

        Instant now = mutationTime(receivable);

        Instant receivedAt = requestedReceivedAt == null
                ? now
                : requestedReceivedAt;

        validateOccurrence(receivedAt, now);

        var payment = FinancialPayment.createManual(
                command.tenantId(),
                command.receivableId(),
                command.amount(),
                command.method(),
                command.idempotencyKey(),
                fingerprint,
                notes,
                receivedAt,
                command.actorId(),
                now
        );

        FinancialTotal updatedTotalPaid =
                totals.totalPaid().add(payment.amount());

        var updated = receivable.reconcile(
                updatedTotalPaid,
                totals.totalRefunded(),
                now
        );

        payments.insert(payment);

        updateReceivable(receivable, updated);

        eventPublisher.publishEvent(
                new FinancialPaymentReceivedEvent(
                        command.tenantId(),
                        payment.id()
                )
        );

        return new OperationResult<>(
                payment,
                false
        );
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public OperationResult<FinancialRefund> registerRefund(
            RefundCommand command
    ) {

        requireCommand(command);

        requireId(command.tenantId(), "Tenant");
        requireId(command.paymentId(), "Pagamento");
        requireId(command.actorId(), "Responsável");

        requirePositiveMoney(command.amount());

        String reason = normalizeRequiredText(
                command.reason(),
                500,
                "Justificativa"
        );

        Instant requestedRefundedAt =
                normalizeInstant(command.refundedAt());

        String fingerprint =
                FinancialRequestFingerprint.calculate(
                        REFUND_OPERATION,
                        command.tenantId().toString(),
                        command.paymentId().toString(),
                        command.actorId().toString(),
                        command.amount().amount().toPlainString(),
                        reason,
                        instantValue(requestedRefundedAt)
                );

        idempotency.acquire(
                command.tenantId(),
                REFUND_OPERATION,
                command.idempotencyKey()
        );

        var existing = refunds.findByIdempotencyKey(
                command.tenantId(),
                command.idempotencyKey()
        );

        if (existing.isPresent()) {

            idempotency.validateReplay(
                    existing.get().requestFingerprint(),
                    fingerprint
            );

            return new OperationResult<>(
                    existing.get(),
                    true
            );
        }

        var payment = payments.findById(
                        command.tenantId(),
                        command.paymentId()
                )
                .orElseThrow(() -> error(
                        PAYMENT_NOT_FOUND,
                        "Pagamento não encontrado."
                ));

        if (payment.source() != PaymentSource.MANUAL) {

            throw error(
                    INVALID_OPERATION,
                    "Pagamento online exige fluxo de estorno específico."
            );
        }

        var receivable = lockReceivable(
                command.tenantId(),
                payment.receivableId()
        );

        var totals = loadConsistentTotals(receivable);

        Money refundedForPayment = Money.of(
                refunds.sumByPaymentId(
                        command.tenantId(),
                        payment.id()
                )
        );

        payment.validateRefund(
                command.amount(),
                refundedForPayment
        );

        Instant now = mutationTime(receivable);

        Instant refundedAt = requestedRefundedAt == null
                ? now
                : requestedRefundedAt;

        validateOccurrence(refundedAt, now);

        if (refundedAt.isBefore(payment.receivedAt())) {

            throw error(
                    INVALID_OPERATION,
                    "Estorno não pode ser anterior ao pagamento."
            );
        }

        var refund = FinancialRefund.createManual(
                command.tenantId(),
                payment.id(),
                command.amount(),
                reason,
                command.idempotencyKey(),
                fingerprint,
                refundedAt,
                command.actorId(),
                now
        );

        FinancialTotal updatedTotalRefunded =
                totals.totalRefunded().add(refund.amount());

        var updated = receivable.reconcile(
                totals.totalPaid(),
                updatedTotalRefunded,
                now
        );

        refunds.insert(refund);

        updateReceivable(receivable, updated);

        eventPublisher.publishEvent(
                new FinancialPaymentRefundedEvent(
                        command.tenantId(),
                        refund.id()
                )
        );

        return new OperationResult<>(
                refund,
                false
        );
    }

    private FinancialReceivable lockReceivable(
            UUID tenantId,
            UUID receivableId
    ) {

        return receivables.findByIdForUpdate(
                        tenantId,
                        receivableId
                )
                .orElseThrow(() -> error(
                        RECEIVABLE_NOT_FOUND,
                        "Recebível não encontrado."
                ));
    }

    private FinancialBalanceService.Totals loadConsistentTotals(
            FinancialReceivable receivable
    ) {

        var totals = balances.loadTotals(
                receivable.tenantId(),
                receivable.id()
        );

        var balance = receivable.calculateBalance(
                totals.totalPaid(),
                totals.totalRefunded()
        );

        if (balance.status() != receivable.status()) {

            throw error(
                    INCONSISTENT_BALANCE,
                    "Status financeiro inconsistente."
            );
        }

        return totals;
    }

    private void updateReceivable(
            FinancialReceivable previous,
            FinancialReceivable updated
    ) {

        if (!receivables.update(
                updated,
                previous.version()
        )) {

            throw error(
                    CONCURRENT_MODIFICATION,
                    "Recebível alterado por outra operação."
            );
        }
    }

    private static Instant now() {

        return Instant.now()
                .truncatedTo(ChronoUnit.MICROS);
    }

    private static Instant mutationTime(
            FinancialReceivable receivable
    ) {

        Instant current = now();

        if (current.isBefore(receivable.updatedAt())) {

            throw error(
                    INVALID_OPERATION,
                    "Relógio da aplicação anterior à última atualização financeira."
            );
        }

        return current;
    }

    private static Instant normalizeInstant(
            Instant instant
    ) {

        return instant == null
                ? null
                : instant.truncatedTo(ChronoUnit.MICROS);
    }

    private static String instantValue(
            Instant instant
    ) {

        return instant == null
                ? null
                : instant.toString();
    }

    private static void validateOccurrence(
            Instant occurredAt,
            Instant now
    ) {

        if (occurredAt.isAfter(now)) {

            throw error(
                    INVALID_OPERATION,
                    "Data da movimentação não pode estar no futuro."
            );
        }
    }

    private static void requireCommand(Object command) {

        if (command == null) {

            throw error(
                    INVALID_OPERATION,
                    "Comando financeiro obrigatório."
            );
        }
    }

    private static void requireId(
            UUID id,
            String field
    ) {

        if (id == null) {

            throw error(
                    INVALID_OPERATION,
                    field + " obrigatório."
            );
        }
    }

    private static void requireMoney(Money amount) {

        if (amount == null) {

            throw error(
                    INVALID_OPERATION,
                    "Valor financeiro obrigatório."
            );
        }
    }

    private static void requirePositiveMoney(
            Money amount
    ) {

        requireMoney(amount);

        if (!amount.isPositive()) {

            throw error(
                    INVALID_OPERATION,
                    "Valor financeiro deve ser positivo."
            );
        }
    }

    private static String normalizeRequiredText(
            String value,
            int maxLength,
            String field
    ) {

        String normalized = normalizeOptionalText(
                value,
                maxLength,
                field
        );

        if (normalized == null) {

            throw error(
                    INVALID_OPERATION,
                    field + " obrigatória."
            );
        }

        return normalized;
    }

    private static String normalizeOptionalText(
            String value,
            int maxLength,
            String field
    ) {

        if (value == null || value.isBlank()) {
            return null;
        }

        String normalized = value.trim();

        if (normalized.length() > maxLength) {

            throw error(
                    INVALID_OPERATION,
                    field + " excede o tamanho permitido."
            );
        }

        return normalized;
    }

    private static FinancialApplicationException error(
            FinancialApplicationException.Code code,
            String message
    ) {

        return new FinancialApplicationException(
                code,
                message
        );
    }
}
