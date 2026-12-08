package com.spaflow.financial.adapter.out.persistence;

import com.spaflow.financial.application.port.out.FinancialOperationLockPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.PreparedStatementCallback;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Objects;
import java.util.UUID;

@Repository
public class JdbcFinancialOperationLockAdapter
        implements FinancialOperationLockPort {

    private static final String LOCK_NAMESPACE =
            "spaflow:financial:v1:";

    private static final long HASH_SEED = 0L;

    private final JdbcTemplate jdbc;

    public JdbcFinancialOperationLockAdapter(
            JdbcTemplate jdbc
    ) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void acquire(
            UUID tenantId,
            String operation,
            String idempotencyKey
    ) {

        Objects.requireNonNull(
                tenantId,
                "Tenant obrigatório."
        );

        validateOperation(operation);

        validateIdempotencyKey(idempotencyKey);

        validateTransaction();

        String lockIdentity =
                LOCK_NAMESPACE
                        + tenantId
                        + ":"
                        + operation
                        + ":"
                        + idempotencyKey;

        jdbc.execute(
                """
                        SELECT pg_advisory_xact_lock(
                            hashtextextended(
                                CAST(? AS TEXT),
                                CAST(? AS BIGINT)
                            )
                        )
                        """,
                (PreparedStatementCallback<Void>) statement -> {

                    statement.setString(
                            1,
                            lockIdentity
                    );

                    statement.setLong(
                            2,
                            HASH_SEED
                    );

                    statement.execute();

                    return null;
                }
        );
    }

    private void validateOperation(String operation) {

        if (operation == null
                || !operation.matches("[A-Z_]{1,40}")) {

            throw new IllegalArgumentException(
                    "Operação financeira inválida."
            );
        }
    }

    private void validateIdempotencyKey(String key) {

        if (key == null
                || key.isBlank()
                || key.length() > 128) {

            throw new IllegalArgumentException(
                    "Chave de idempotência inválida."
            );
        }
    }

    private void validateTransaction() {

        if (!TransactionSynchronizationManager
                .isActualTransactionActive()) {

            throw new IllegalTransactionStateException(
                    "Bloqueio financeiro exige transação ativa."
            );
        }

        if (TransactionSynchronizationManager
                .isCurrentTransactionReadOnly()) {

            throw new IllegalTransactionStateException(
                    "Bloqueio financeiro exige transação de escrita."
            );
        }
    }
}
