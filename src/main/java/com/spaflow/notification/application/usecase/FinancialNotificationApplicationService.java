package com.spaflow.notification.application.usecase;

import com.spaflow.notification.application.port.in.FinancialNotificationUseCase;
import com.spaflow.notification.application.port.in.NotificationEnqueueUseCase;
import com.spaflow.notification.application.port.in.NotificationEnqueueUseCase.EnqueueCommand;
import com.spaflow.notification.application.port.out.FinancialNotificationContextPort;
import com.spaflow.notification.application.port.out.FinancialNotificationContextPort.CustomerContext;
import com.spaflow.notification.domain.exception.NotificationDomainException;
import com.spaflow.notification.domain.model.NotificationChannel;
import com.spaflow.notification.domain.model.NotificationEventType;
import com.spaflow.notification.domain.model.NotificationReference;
import com.spaflow.shared.application.port.out.DatabaseTimePort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Service
public class FinancialNotificationApplicationService
        implements FinancialNotificationUseCase {

    private static final Locale BRAZIL =
            Locale.forLanguageTag("pt-BR");

    private static final DateTimeFormatter DATE_FORMAT =
            DateTimeFormatter.ofPattern(
                    "dd/MM/yyyy",
                    BRAZIL
            );

    private static final Duration NOTIFICATION_VALIDITY =
            Duration.ofHours(24);

    private final FinancialNotificationContextPort contexts;

    private final NotificationEnqueueUseCase enqueue;

    private final DatabaseTimePort databaseTime;

    public FinancialNotificationApplicationService(
            FinancialNotificationContextPort contexts,
            NotificationEnqueueUseCase enqueue,
            DatabaseTimePort databaseTime
    ) {

        this.contexts = Objects.requireNonNull(contexts);

        this.enqueue = Objects.requireNonNull(enqueue);

        this.databaseTime =
                Objects.requireNonNull(databaseTime);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void paymentReceived(
            UUID tenantId,
            UUID paymentId
    ) {

        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(paymentId);

        var context = contexts.findPayment(
                tenantId,
                paymentId
        ).orElseThrow(() ->
                new NotificationDomainException(
                        "Payment notification context not found"
                )
        );

        validateContext(
                tenantId,
                paymentId,
                context.customer(),
                context.paymentId()
        );

        Map<String, String> variables =
                commonVariables(context.customer());

        variables.put(
                "paymentAmount",
                formatMoney(context.amount())
        );

        variables.put(
                "paymentMethod",
                formatPaymentMethod(context.method())
        );

        variables.put(
                "paymentDate",
                formatDate(
                        context.receivedAt(),
                        context.customer().timezone()
                )
        );

        variables.put(
                "paymentReference",
                paymentId.toString()
        );

        enqueueForChannels(
                context.customer(),
                NotificationEventType.PAYMENT_RECEIVED,
                NotificationReference.payment(paymentId),
                variables,
                context.createdAt()
        );
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void paymentRefunded(
            UUID tenantId,
            UUID refundId
    ) {

        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(refundId);

        var context = contexts.findRefund(
                tenantId,
                refundId
        ).orElseThrow(() ->
                new NotificationDomainException(
                        "Refund notification context not found"
                )
        );

        validateContext(
                tenantId,
                refundId,
                context.customer(),
                context.refundId()
        );

        Map<String, String> variables =
                commonVariables(context.customer());

        variables.put(
                "refundAmount",
                formatMoney(context.amount())
        );

        variables.put(
                "refundDate",
                formatDate(
                        context.refundedAt(),
                        context.customer().timezone()
                )
        );

        variables.put(
                "refundReference",
                refundId.toString()
        );

        enqueueForChannels(
                context.customer(),
                NotificationEventType.PAYMENT_REFUNDED,
                NotificationReference.refund(refundId),
                variables,
                context.createdAt()
        );
    }

    private void enqueueForChannels(
            CustomerContext customer,
            NotificationEventType eventType,
            NotificationReference reference,
            Map<String, String> variables,
            Instant createdAt
    ) {

        Instant now = databaseTime.now();

        Instant expiresAt =
                createdAt.plus(NOTIFICATION_VALIDITY);

        if (!expiresAt.isAfter(now)) {

            return;
        }

        enqueue.enqueue(
                new EnqueueCommand(
                        customer.tenantId(),
                        eventType,
                        NotificationChannel.EMAIL,
                        reference,
                        normalizeDestination(
                                customer.customerEmail()
                        ),
                        variables,
                        now,
                        expiresAt
                )
        );

        enqueue.enqueue(
                new EnqueueCommand(
                        customer.tenantId(),
                        eventType,
                        NotificationChannel.SMS,
                        reference,
                        normalizeDestination(
                                customer.customerPhone()
                        ),
                        variables,
                        now,
                        expiresAt
                )
        );
    }

    private Map<String, String> commonVariables(
            CustomerContext customer
    ) {

        Map<String, String> variables =
                new HashMap<>();

        variables.put(
                "tenantName",
                customer.tenantName()
        );

        variables.put(
                "customerName",
                customer.customerName()
        );

        variables.put(
                "serviceName",
                customer.serviceName()
        );

        return variables;
    }

    private void validateContext(
            UUID expectedTenantId,
            UUID expectedReferenceId,
            CustomerContext customer,
            UUID actualReferenceId
    ) {

        if (!expectedTenantId.equals(
                customer.tenantId()
        ) || !expectedReferenceId.equals(
                actualReferenceId
        )) {

            throw new NotificationDomainException(
                    "Financial notification context mismatch"
            );
        }
    }

    private String normalizeDestination(
            String destination
    ) {

        if (destination == null
                || destination.isBlank()) {

            return null;
        }

        return destination.trim();
    }

    private String formatMoney(
            BigDecimal amount
    ) {

        NumberFormat formatter =
                NumberFormat.getCurrencyInstance(BRAZIL);

        formatter.setCurrency(
                Currency.getInstance("BRL")
        );

        return formatter.format(amount);
    }

    private String formatDate(
            Instant instant,
            ZoneId timezone
    ) {

        return DATE_FORMAT.format(
                instant.atZone(timezone)
        );
    }

    private String formatPaymentMethod(
            String method
    ) {

        return switch (method) {

            case "PIX" -> "Pix";

            case "CASH" -> "Dinheiro";

            case "CREDIT_CARD" -> "Cartão de crédito";

            case "DEBIT_CARD" -> "Cartão de débito";

            case "BANK_TRANSFER" -> "Transferência bancária";

            case "OTHER" -> "Outros";

            default -> throw new NotificationDomainException(
                    "Unsupported payment method"
            );
        };
    }
}
