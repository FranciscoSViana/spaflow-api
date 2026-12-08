package com.spaflow.financial.adapter.in.web.dto;

import com.spaflow.financial.application.port.in.FinancialUseCase;
import com.spaflow.financial.domain.model.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class FinancialResponses {

    private FinancialResponses() {
    }

    public record ReceivableResponse(
            UUID id,
            UUID appointmentId,
            BigDecimal originalAmount,
            BigDecimal discountAmount,
            String currency,
            ReceivableStatus status,
            long version,
            Instant createdAt,
            Instant updatedAt
    ) {

        public static ReceivableResponse from(
                FinancialReceivable receivable
        ) {

            return new ReceivableResponse(
                    receivable.id(),
                    receivable.appointmentId(),
                    receivable.originalAmount().amount(),
                    receivable.discountAmount().amount(),
                    "BRL",
                    receivable.status(),
                    receivable.version(),
                    receivable.createdAt(),
                    receivable.updatedAt()
            );
        }
    }

    public record ReceivableDetailsResponse(
            ReceivableResponse receivable,
            BigDecimal netAmount,
            BigDecimal totalPaid,
            BigDecimal totalRefunded,
            BigDecimal netPaid,
            BigDecimal outstandingAmount,
            BigDecimal collectibleAmount
    ) {

        public static ReceivableDetailsResponse from(
                FinancialUseCase.ReceivableDetails details
        ) {

            var balance = details.balance();

            return new ReceivableDetailsResponse(
                    ReceivableResponse.from(
                            details.receivable()
                    ),
                    balance.netAmount().amount(),
                    balance.totalPaid().amount(),
                    balance.totalRefunded().amount(),
                    balance.netPaid().amount(),
                    balance.outstandingAmount().amount(),
                    balance.collectibleAmount().amount()
            );
        }
    }

    public record PaymentResponse(
            UUID id,
            UUID receivableId,
            BigDecimal amount,
            PaymentMethod method,
            PaymentSource source,
            String notes,
            Instant receivedAt,
            UUID createdBy,
            Instant createdAt
    ) {

        public static PaymentResponse from(
                FinancialPayment payment
        ) {

            return new PaymentResponse(
                    payment.id(),
                    payment.receivableId(),
                    payment.amount().amount(),
                    payment.method(),
                    payment.source(),
                    payment.notes(),
                    payment.receivedAt(),
                    payment.createdBy(),
                    payment.createdAt()
            );
        }
    }

    public record RefundResponse(
            UUID id,
            UUID paymentId,
            BigDecimal amount,
            String reason,
            PaymentSource source,
            Instant refundedAt,
            UUID createdBy,
            Instant createdAt
    ) {

        public static RefundResponse from(
                FinancialRefund refund
        ) {

            return new RefundResponse(
                    refund.id(),
                    refund.paymentId(),
                    refund.amount().amount(),
                    refund.reason(),
                    refund.source(),
                    refund.refundedAt(),
                    refund.createdBy(),
                    refund.createdAt()
            );
        }
    }

    public record DiscountResponse(
            UUID id,
            UUID receivableId,
            BigDecimal previousDiscount,
            BigDecimal newDiscount,
            String reason,
            UUID createdBy,
            Instant createdAt
    ) {

        public static DiscountResponse from(
                FinancialDiscountAudit audit
        ) {

            return new DiscountResponse(
                    audit.id(),
                    audit.receivableId(),
                    audit.previousDiscount().amount(),
                    audit.newDiscount().amount(),
                    audit.reason(),
                    audit.createdBy(),
                    audit.createdAt()
            );
        }
    }

    public record PageResponse<T>(
            List<T> content,
            int page,
            int size,
            boolean hasNext
    ) {

        public PageResponse {

            content = List.copyOf(content);
        }
    }
}
