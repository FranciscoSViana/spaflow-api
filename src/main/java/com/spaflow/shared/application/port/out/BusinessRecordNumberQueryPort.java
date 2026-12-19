package com.spaflow.shared.application.port.out;

import java.util.*;

/**
 * Read-only projection of business record numbers.
 * Callers must authorize the underlying entities
 * before requesting their numbers.
 */
public interface BusinessRecordNumberQueryPort {

    enum TenantRecordType {
        PROFESSIONAL,
        CATEGORY,
        SERVICE,
        BOOKING,
        CUSTOMER,
        WEEKLY_HOURS,
        BLOCK,
        TENANT_MEMBERSHIP,
        SUPPORT_GRANT,
        FINANCIAL_RECEIVABLE,
        FINANCIAL_PAYMENT,
        FINANCIAL_REFUND,
        FINANCIAL_EXPENSE_CATEGORY,
        FINANCIAL_EXPENSE,
        FINANCIAL_EXPENSE_PAYMENT,
        FINANCIAL_EXPENSE_REVERSAL
    }

    Map<UUID, String> tenantNumbers(
            TenantRecordType type,
            UUID tenantId,
            Collection<UUID> ids
    );

    Map<UUID, String> tenantRegistrationNumbers(
            Collection<UUID> authorizedTenantIds
    );

    Optional<UUID> findTenantRecordId(
            TenantRecordType type,
            UUID tenantId,
            long number
    );

    default String tenantNumber(
            TenantRecordType type,
            UUID tenantId,
            UUID id
    ) {
        return requireNumber(
                tenantNumbers(type, tenantId, List.of(id)),
                id
        );
    }

    default String tenantRegistrationNumber(UUID tenantId) {
        return requireNumber(
                tenantRegistrationNumbers(List.of(tenantId)),
                tenantId
        );
    }

    static String requireNumber(
            Map<UUID, String> numbers,
            UUID id
    ) {
        String number = numbers.get(id);

        if (number == null ||
                !number.matches("[1-9][0-9]{0,18}")) {

            throw new IllegalStateException(
                    "Número de registro indisponível."
            );
        }

        return number;
    }
}
