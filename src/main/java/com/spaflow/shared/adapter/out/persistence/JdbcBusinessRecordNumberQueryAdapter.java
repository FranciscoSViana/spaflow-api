package com.spaflow.shared.adapter.out.persistence;

import com.spaflow.shared.application.port.out.BusinessRecordNumberQueryPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.*;

@Repository
public class JdbcBusinessRecordNumberQueryAdapter implements BusinessRecordNumberQueryPort {

    private static final int BATCH_SIZE = 500;

    private final NamedParameterJdbcTemplate jdbc;

    public JdbcBusinessRecordNumberQueryAdapter(
            JdbcTemplate jdbc
    ) {
        this.jdbc = new NamedParameterJdbcTemplate(jdbc);
    }

    @Override
    public Map<UUID, String> tenantNumbers(
            TenantRecordType type,
            UUID tenantId,
            Collection<UUID> ids
    ) {
        Objects.requireNonNull(tenantId);

        return numbers(
                table(type),
                tenantId,
                ids
        );
    }

    @Override
    public Map<UUID, String> tenantRegistrationNumbers(
            Collection<UUID> authorizedTenantIds
    ) {
        return numbers(
                "tenants",
                null,
                authorizedTenantIds
        );
    }

    @Override
    public Optional<UUID> findTenantRecordId(
            TenantRecordType type,
            UUID tenantId,
            long number
    ) {
        Objects.requireNonNull(tenantId);

        if (number <= 0) {
            throw new IllegalArgumentException(
                    "Número de registro inválido."
            );
        }

        var matches = jdbc.query(
                "SELECT id FROM " + table(type) +
                        " WHERE tenant_id = :tenantId" +
                        " AND record_number = :number",
                Map.of(
                        "tenantId", tenantId,
                        "number", number
                ),
                (rs, row) -> rs.getObject(
                        "id",
                        UUID.class
                )
        );

        if (matches.size() > 1) {
            throw new IllegalStateException(
                    "Número de registro duplicado."
            );
        }

        return matches.stream().findFirst();
    }

    private Map<UUID, String> numbers(
            String table,
            UUID tenantId,
            Collection<UUID> ids
    ) {
        Objects.requireNonNull(ids);

        List<UUID> uniqueIds = new ArrayList<>(
                new LinkedHashSet<>(ids)
        );

        Map<UUID, String> values = new LinkedHashMap<>();

        for (
                int offset = 0;
                offset < uniqueIds.size();
                offset += BATCH_SIZE
        ) {
            List<UUID> batch = uniqueIds.subList(
                    offset,
                    Math.min(
                            uniqueIds.size(),
                            offset + BATCH_SIZE
                    )
            );

            Map<String, Object> params =
                    new LinkedHashMap<>();

            params.put("ids", batch);

            String sql =
                    "SELECT id, record_number FROM " +
                            table +
                            " WHERE id IN (:ids)";

            if (tenantId != null) {

                sql += " AND tenant_id = :tenantId";

                params.put("tenantId", tenantId);
            }

            jdbc.query(sql, params, rs -> {

                UUID id = rs.getObject(
                        "id",
                        UUID.class
                );

                long number = rs.getLong(
                        "record_number"
                );

                if (
                        rs.wasNull() ||
                                number <= 0 ||
                                values.put(
                                        id,
                                        Long.toString(number)
                                ) != null
                ) {
                    throw new IllegalStateException(
                            "Número de registro inconsistente."
                    );
                }
            });
        }

        return Map.copyOf(values);
    }

    private static String table(
            TenantRecordType type
    ) {
        return switch (Objects.requireNonNull(type)) {

            case PROFESSIONAL -> "professionals";

            case CATEGORY -> "service_categories";

            case SERVICE -> "spa_services";

            case BOOKING -> "appointments";

            case CUSTOMER -> "customers";

            case WEEKLY_HOURS -> "availability_weekly_hours";

            case BLOCK -> "availability_blocks";

            case TENANT_MEMBERSHIP -> "tenant_memberships";

            case SUPPORT_GRANT -> "access_support_grants";

            case FINANCIAL_RECEIVABLE -> "financial_receivables";

            case FINANCIAL_PAYMENT -> "financial_payments";

            case FINANCIAL_REFUND -> "financial_refunds";

            case FINANCIAL_EXPENSE_CATEGORY -> "financial_expense_categories";

            case FINANCIAL_EXPENSE -> "financial_expenses";

            case FINANCIAL_EXPENSE_PAYMENT -> "financial_expense_payments";

            case FINANCIAL_EXPENSE_REVERSAL -> "financial_expense_reversals";
        };
    }
}
