package com.spaflow.notification.application.port.out;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

public interface FinancialNotificationContextPort {

    Optional<PaymentContext> findPayment(
            UUID tenantId,
            UUID paymentId
    );

    Optional<RefundContext> findRefund(
            UUID tenantId,
            UUID refundId
    );

    record CustomerContext(
            UUID tenantId,
            String tenantName,
            String customerName,
            String customerEmail,
            String customerPhone,
            String serviceName,
            ZoneId timezone
    ) {

        public CustomerContext {

            Objects.requireNonNull(tenantId);
            Objects.requireNonNull(tenantName);
            Objects.requireNonNull(customerName);
            Objects.requireNonNull(serviceName);
            Objects.requireNonNull(timezone);
        }

        @Override
        public String toString() {

            return "CustomerContext[tenantId="
                    + tenantId
                    + ", personalData=REDACTED]";
        }
    }

    record PaymentContext(
            UUID paymentId,
            CustomerContext customer,
            BigDecimal amount,
            String method,
            Instant receivedAt,
            Instant createdAt
    ) {

        public PaymentContext {

            Objects.requireNonNull(paymentId);
            Objects.requireNonNull(customer);
            Objects.requireNonNull(amount);
            Objects.requireNonNull(method);
            Objects.requireNonNull(receivedAt);
            Objects.requireNonNull(createdAt);

            if (amount.signum() <= 0) {

                throw new IllegalArgumentException(
                        "Invalid payment amount"
                );
            }

            if (receivedAt.isAfter(createdAt)) {

                throw new IllegalArgumentException(
                        "Invalid payment chronology"
                );
            }
        }

        @Override
        public String toString() {

            return "PaymentContext[paymentId="
                    + paymentId
                    + ", financialData=REDACTED]";
        }
    }

    record RefundContext(
            UUID refundId,
            CustomerContext customer,
            BigDecimal amount,
            Instant refundedAt,
            Instant createdAt
    ) {

        public RefundContext {

            Objects.requireNonNull(refundId);
            Objects.requireNonNull(customer);
            Objects.requireNonNull(amount);
            Objects.requireNonNull(refundedAt);
            Objects.requireNonNull(createdAt);

            if (amount.signum() <= 0) {

                throw new IllegalArgumentException(
                        "Invalid refund amount"
                );
            }

            if (refundedAt.isAfter(createdAt)) {

                throw new IllegalArgumentException(
                        "Invalid refund chronology"
                );
            }
        }

        @Override
        public String toString() {

            return "RefundContext[refundId="
                    + refundId
                    + ", financialData=REDACTED]";
        }
    }
}
