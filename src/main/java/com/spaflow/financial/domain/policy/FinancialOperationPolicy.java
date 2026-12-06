package com.spaflow.financial.domain.policy;

import com.spaflow.financial.domain.exception.FinancialDomainException;
import com.spaflow.financial.domain.model.Money;
import com.spaflow.financial.domain.model.PaymentSource;

import java.time.Instant;
import java.util.UUID;

public final class FinancialOperationPolicy {

    private FinancialOperationPolicy() {
    }

    public static void validate(

            Money amount,

            PaymentSource source,

            String idempotencyKey,

            String requestFingerprint,

            String provider,

            String externalReference,

            UUID createdBy,

            Instant occurredAt,

            Instant createdAt

    ) {

        if (amount == null || !amount.isPositive()) {

            throw new FinancialDomainException(
                    "Valor da movimentação deve ser positivo."
            );
        }

        if (source == null) {

            throw new FinancialDomainException(
                    "Origem da movimentação obrigatória."
            );
        }

        if (idempotencyKey == null
                || idempotencyKey.isBlank()
                || idempotencyKey.length() > 128) {

            throw new FinancialDomainException(
                    "Chave de idempotência inválida."
            );
        }

        if (requestFingerprint == null
                || !requestFingerprint.matches("^[0-9a-f]{64}$")) {

            throw new FinancialDomainException(
                    "Fingerprint da operação inválido."
            );
        }

        if (occurredAt == null
                || createdAt == null
                || occurredAt.isAfter(createdAt)) {

            throw new FinancialDomainException(
                    "Data da movimentação inválida."
            );
        }

        if (source == PaymentSource.MANUAL) {

            if (createdBy == null) {

                throw new FinancialDomainException(
                        "Responsável pela operação manual obrigatório."
                );
            }

            if (provider != null || externalReference != null) {

                throw new FinancialDomainException(
                        "Operação manual não deve possuir dados de gateway."
                );
            }

        } else {

            if (provider == null
                    || provider.isBlank()
                    || provider.length() > 80) {

                throw new FinancialDomainException(
                        "Provedor de pagamento inválido."
                );
            }

            if (externalReference == null
                    || externalReference.isBlank()
                    || externalReference.length() > 200) {

                throw new FinancialDomainException(
                        "Referência externa inválida."
                );
            }
        }
    }
}
