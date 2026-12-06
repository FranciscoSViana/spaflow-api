package com.spaflow.identity.adapter.out.persistence;

import com.spaflow.identity.application.exception.SecurityAuditPersistenceException;
import com.spaflow.identity.application.port.out.SecurityAuditOutboxRepositoryPort;
import com.spaflow.identity.domain.model.SecurityAuditEvent;
import com.spaflow.identity.domain.model.SecurityAuditOutboxEvent;
import com.spaflow.identity.domain.model.SecurityAuditOutboxPolicy;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Repository
public class JdbcSecurityAuditOutboxAdapter implements SecurityAuditOutboxRepositoryPort {

    private static final String AUDIT_PERSISTENCE_FAILURE = "AUDIT_PERSISTENCE_FAILURE";

    private static final String AUDIT_EVENT_CONFLICT = "AUDIT_EVENT_CONFLICT";

    private final JdbcTemplate jdbc;

    public JdbcSecurityAuditOutboxAdapter(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // ==========================================
    // ENFILEIRAMENTO
    // ==========================================

    @Override
    @Transactional(
            propagation = Propagation.MANDATORY
    )
    public void enqueue(
            SecurityAuditEvent event,
            int maxAttempts
    ) {

        Objects.requireNonNull(event, "event");

        if (!SecurityAuditOutboxEvent.supports(
                event.eventType()
        )) {

            throw new IllegalArgumentException(
                    "Evento não suportado pela outbox de segurança."
            );
        }

        if (maxAttempts < 1 || maxAttempts > 100) {

            throw new IllegalArgumentException(
                    "Limite de tentativas inválido."
            );
        }

        try {

            int affectedRows = jdbc.update(
                    """
                    INSERT INTO security_audit_outbox (
                        id,
                        user_id,
                        tenant_id,
                        event_type,
                        outcome,
                        ip_address,
                        user_agent,
                        status,
                        attempts,
                        max_attempts,
                        next_attempt_at,
                        occurred_at,
                        created_at,
                        processed_at,
                        last_error_code
                    )
                    VALUES (
                        ?,
                        ?,
                        ?,
                        ?,
                        ?,
                        CAST(? AS inet),
                        ?,
                        'PENDING',
                        0,
                        ?,
                        statement_timestamp(),
                        statement_timestamp(),
                        statement_timestamp(),
                        NULL,
                        NULL
                    )
                    """,
                    event.id(),
                    event.userId(),
                    event.tenantId(),
                    event.eventType().name(),
                    event.outcome().name(),
                    event.ipAddress(),
                    event.userAgent(),
                    maxAttempts
            );

            requireSingleRow(affectedRows);

        } catch (DataAccessException exception) {

            throw new SecurityAuditPersistenceException(
                    exception
            );
        }
    }

    // ==========================================
    // PROCESSAMENTO
    // ==========================================

    @Override
    @Transactional(
            propagation = Propagation.MANDATORY
    )
    public boolean processNext(
            SecurityAuditOutboxPolicy policy
    ) {

        Objects.requireNonNull(policy, "policy");

        List<PendingEvent> events = jdbc.query(
                """
                SELECT
                    id,
                    attempts,
                    max_attempts
                FROM security_audit_outbox
                WHERE status IN ('PENDING', 'RETRY')
                  AND next_attempt_at <= statement_timestamp()
                  AND attempts < max_attempts
                ORDER BY
                    next_attempt_at,
                    created_at,
                    id
                LIMIT 1
                FOR UPDATE SKIP LOCKED
                """,
                (rs, rowNum) -> new PendingEvent(
                        rs.getObject("id", UUID.class),
                        rs.getInt("attempts"),
                        rs.getInt("max_attempts")
                )
        );

        if (events.isEmpty()) {

            return false;
        }

        PendingEvent event = events.getFirst();

        int nextAttempt = event.attempts() + 1;

        DeliveryResult result = jdbc.execute(
                (ConnectionCallback<DeliveryResult>)
                        connection -> deliver(
                                connection,
                                event.id()
                        )
        );

        if (result == null) {

            throw new IllegalStateException(
                    "Resultado de entrega não encontrado."
            );
        }

        switch (result) {

            case DELIVERED -> markProcessed(
                    event.id(),
                    nextAttempt
            );

            case PERSISTENCE_FAILURE -> registerFailure(
                    event,
                    nextAttempt,
                    AUDIT_PERSISTENCE_FAILURE,
                    policy
            );

            case CONFLICT -> registerFailure(
                    event,
                    nextAttempt,
                    AUDIT_EVENT_CONFLICT,
                    policy
            );
        }

        return true;
    }

    // ==========================================
    // ENTREGA COM SAVEPOINT
    // ==========================================

    private DeliveryResult deliver(
            Connection connection,
            UUID eventId
    ) throws SQLException {

        Savepoint savepoint =
                connection.setSavepoint();

        DeliveryResult result;

        try {

            int affectedRows;

            try (var statement =
                         connection.prepareStatement(
                                 """
                                 INSERT INTO security_audit_events (
                                     id,
                                     user_id,
                                     tenant_id,
                                     event_type,
                                     outcome,
                                     ip_address,
                                     user_agent,
                                     created_at
                                 )
                                 SELECT
                                     id,
                                     user_id,
                                     tenant_id,
                                     event_type,
                                     outcome,
                                     ip_address,
                                     user_agent,
                                     occurred_at
                                 FROM security_audit_outbox
                                 WHERE id = ?
                                 ON CONFLICT (id) DO NOTHING
                                 """
                         )) {

                statement.setObject(1, eventId);

                affectedRows =
                        statement.executeUpdate();
            }

            if (affectedRows == 1) {

                result = DeliveryResult.DELIVERED;

            } else if (
                    affectedRows == 0
                            && matchesExistingEvent(
                            connection,
                            eventId
                    )
            ) {

                result = DeliveryResult.DELIVERED;

            } else {

                result = DeliveryResult.CONFLICT;
            }

        } catch (SQLException exception) {

            // Desfaz apenas a tentativa de entrega.
            // O bloqueio da outbox foi adquirido
            // antes da criação do savepoint.
            connection.rollback(savepoint);

            connection.releaseSavepoint(savepoint);

            return DeliveryResult.PERSISTENCE_FAILURE;
        }

        connection.releaseSavepoint(savepoint);

        return result;
    }

    // ==========================================
    // VALIDAÇÃO DE IDEMPOTÊNCIA
    // ==========================================

    private boolean matchesExistingEvent(
            Connection connection,
            UUID eventId
    ) throws SQLException {

        try (var statement =
                     connection.prepareStatement(
                             """
                             SELECT EXISTS (
                                 SELECT 1
                                 FROM security_audit_outbox o
                                 JOIN security_audit_events a
                                   ON a.id = o.id
                                 WHERE o.id = ?
                                   AND a.user_id
                                       IS NOT DISTINCT FROM o.user_id
                                   AND a.tenant_id
                                       IS NOT DISTINCT FROM o.tenant_id
                                   AND a.event_type = o.event_type
                                   AND a.outcome = o.outcome
                                   AND a.ip_address
                                       IS NOT DISTINCT FROM o.ip_address
                                   AND a.user_agent
                                       IS NOT DISTINCT FROM o.user_agent
                                   AND a.created_at = o.occurred_at
                             )
                             """
                     )) {

            statement.setObject(1, eventId);

            try (var resultSet =
                         statement.executeQuery()) {

                return resultSet.next()
                        && resultSet.getBoolean(1);
            }
        }
    }

    // ==========================================
    // PROCESSAMENTO CONCLUÍDO
    // ==========================================

    private void markProcessed(
            UUID eventId,
            int attempts
    ) {

        int affectedRows = jdbc.update(
                """
                UPDATE security_audit_outbox
                SET
                    status = 'PROCESSED',
                    attempts = ?,
                    next_attempt_at = NULL,
                    processed_at = GREATEST(
                        statement_timestamp(),
                        created_at
                    ),
                    last_error_code = NULL
                WHERE id = ?
                  AND status IN ('PENDING', 'RETRY')
                """,
                attempts,
                eventId
        );

        requireSingleRow(affectedRows);
    }

    // ==========================================
    // CONTROLE DE FALHAS
    // ==========================================

    private void registerFailure(
            PendingEvent event,
            int attempts,
            String errorCode,
            SecurityAuditOutboxPolicy policy
    ) {

        if (attempts >= event.maxAttempts()) {

            markFailed(
                    event.id(),
                    attempts,
                    errorCode
            );

            return;
        }

        Duration backoff =
                policy.calculateBackoff(attempts);

        markRetry(
                event.id(),
                attempts,
                errorCode,
                backoff
        );
    }

    private void markRetry(
            UUID eventId,
            int attempts,
            String errorCode,
            Duration backoff
    ) {

        int affectedRows = jdbc.update(
                """
                UPDATE security_audit_outbox
                SET
                    status = 'RETRY',
                    attempts = ?,
                    next_attempt_at = GREATEST(
                        statement_timestamp(),
                        created_at
                    ) + (
                        CAST(? AS bigint)
                        * INTERVAL '1 millisecond'
                    ),
                    processed_at = NULL,
                    last_error_code = ?
                WHERE id = ?
                  AND status IN ('PENDING', 'RETRY')
                """,
                attempts,
                backoff.toMillis(),
                errorCode,
                eventId
        );

        requireSingleRow(affectedRows);
    }

    private void markFailed(
            UUID eventId,
            int attempts,
            String errorCode
    ) {

        int affectedRows = jdbc.update(
                """
                UPDATE security_audit_outbox
                SET
                    status = 'FAILED',
                    attempts = ?,
                    next_attempt_at = NULL,
                    processed_at = NULL,
                    last_error_code = ?
                WHERE id = ?
                  AND status IN ('PENDING', 'RETRY')
                """,
                attempts,
                errorCode,
                eventId
        );

        requireSingleRow(affectedRows);
    }

    // ==========================================
    // VALIDAÇÕES AUXILIARES
    // ==========================================

    private void requireSingleRow(
            int affectedRows
    ) {

        if (affectedRows != 1) {

            throw new SecurityAuditPersistenceException(
                    new IllegalStateException(
                            "Quantidade inesperada de registros."
                    )
            );
        }
    }

    private record PendingEvent(
            UUID id,
            int attempts,
            int maxAttempts
    ) {
    }

    private enum DeliveryResult {

        DELIVERED,
        PERSISTENCE_FAILURE,
        CONFLICT
    }
}
