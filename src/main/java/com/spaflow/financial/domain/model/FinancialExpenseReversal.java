package com.spaflow.financial.domain.model;

import java.time.Instant;
import java.util.UUID;

import static com.spaflow.financial.domain.policy.ExpenseOperationPolicy.*;

public record FinancialExpenseReversal(

        UUID id,
        UUID tenantId,
        UUID paymentId,

        Money amount,
        String reason,

        String idempotencyKey,
        String requestFingerprint,

        Instant reversedAt,
        UUID createdBy,
        Instant createdAt

) {

    public FinancialExpenseReversal {

        validateIdentity(id, tenantId);

        require(
                paymentId != null,
                "Pagamento obrigatório."
        );

        reason = requiredText(
                reason,
                500,
                "Motivo da reversão"
        );

        validateMovement(
                amount,
                idempotencyKey,
                requestFingerprint,
                createdBy,
                reversedAt,
                createdAt
        );
    }

    public static FinancialExpenseReversal create(

            FinancialExpensePayment payment,
            Money amount,
            FinancialTotal totalReversed,
            String reason,
            String idempotencyKey,
            String requestFingerprint,
            Instant reversedAt,
            UUID actorId,
            Instant now

    ) {

        require(
                payment != null,
                "Pagamento obrigatório."
        );

        payment.validateReversal(
                amount,
                totalReversed
        );

        require(
                reversedAt != null
                        && !reversedAt.isBefore(
                        payment.paidAt()
                ),
                "Reversão anterior ao pagamento."
        );

        return new FinancialExpenseReversal(
                UUID.randomUUID(),
                payment.tenantId(),
                payment.id(),
                amount,
                reason,
                idempotencyKey,
                requestFingerprint,
                reversedAt,
                actorId,
                now
        );
    }
}
