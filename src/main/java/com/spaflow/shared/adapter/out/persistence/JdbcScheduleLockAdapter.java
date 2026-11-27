package com.spaflow.shared.adapter.out.persistence;

import com.spaflow.shared.application.port.out.ScheduleLockPort;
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
public class JdbcScheduleLockAdapter implements ScheduleLockPort {

    private static final String LOCK_NAMESPACE =
            "spaflow:schedule:v1:";

    private static final long HASH_SEED = 0L;

    private final JdbcTemplate jdbc;

    public JdbcScheduleLockAdapter(
            JdbcTemplate jdbc
    ) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void acquire(UUID tenantId) {

        Objects.requireNonNull(
                tenantId,
                "Tenant obrigatório para bloqueio da agenda."
        );

        validateTransaction();

        String lockIdentity = LOCK_NAMESPACE + tenantId;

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

                    statement.setString(1, lockIdentity);
                    statement.setLong(2, HASH_SEED);

                    statement.execute();

                    return null;
                }
        );
    }

    private void validateTransaction() {

        if (!TransactionSynchronizationManager
                .isActualTransactionActive()) {

            throw new IllegalTransactionStateException(
                    "O bloqueio da agenda exige uma transação ativa."
            );
        }

        if (TransactionSynchronizationManager
                .isCurrentTransactionReadOnly()) {

            throw new IllegalTransactionStateException(
                    "O bloqueio da agenda exige uma transação de escrita."
            );
        }
    }
}
