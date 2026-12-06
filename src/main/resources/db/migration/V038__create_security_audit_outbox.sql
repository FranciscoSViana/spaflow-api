-- ============================================================
-- V038 - Security Audit Transactional Outbox
--
-- Objetivos:
--   1. Registrar eventos críticos de revogação de forma durável.
--   2. Desacoplar a revogação da tabela final de auditoria.
--   3. Permitir processamento concorrente e idempotente.
--   4. Preservar eventos que necessitem de recuperação.
-- ============================================================

CREATE TABLE security_audit_outbox
(

    id              UUID        NOT NULL,

    user_id         UUID,

    tenant_id       UUID,

    event_type      VARCHAR(80) NOT NULL,

    outcome         VARCHAR(20) NOT NULL,

    ip_address      INET,

    user_agent      VARCHAR(500),

    status          VARCHAR(20) NOT NULL DEFAULT 'PENDING',

    attempts        INTEGER     NOT NULL DEFAULT 0,

    max_attempts    INTEGER     NOT NULL DEFAULT 10,

    next_attempt_at TIMESTAMPTZ,

    occurred_at     TIMESTAMPTZ NOT NULL
                                         DEFAULT clock_timestamp(),

    created_at      TIMESTAMPTZ NOT NULL
                                         DEFAULT clock_timestamp(),

    processed_at    TIMESTAMPTZ,

    last_error_code VARCHAR(100),

    -- ========================================================
    -- Primary key
    -- ========================================================

    CONSTRAINT pk_security_audit_outbox
        PRIMARY KEY (id),

    -- ========================================================
    -- Referential integrity
    -- ========================================================

    CONSTRAINT fk_security_audit_outbox_user
        FOREIGN KEY (user_id)
            REFERENCES users (id)
            ON DELETE SET NULL,

    CONSTRAINT fk_security_audit_outbox_tenant
        FOREIGN KEY (tenant_id)
            REFERENCES tenants (id)
            ON DELETE SET NULL,

    -- ========================================================
    -- Event types and outcomes
    -- ========================================================

    CONSTRAINT ck_security_audit_outbox_event_type
        CHECK (
            event_type IN (
                           'REFRESH_REUSE_DETECTED',
                           'SESSION_FAMILY_REVOKED',
                           'LOGOUT_SUCCESS'
                )
            ),

    CONSTRAINT ck_security_audit_outbox_outcome
        CHECK (
            outcome IN (
                        'SUCCESS',
                        'FAILURE'
                )
            ),

    CONSTRAINT ck_security_audit_outbox_event_outcome
        CHECK (
            (
                event_type = 'REFRESH_REUSE_DETECTED'
                    AND outcome = 'FAILURE'
                )
                OR
            (
                event_type IN (
                               'SESSION_FAMILY_REVOKED',
                               'LOGOUT_SUCCESS'
                    )
                    AND outcome = 'SUCCESS'
                )
            ),

    -- ========================================================
    -- Processing states
    -- ========================================================

    CONSTRAINT ck_security_audit_outbox_status
        CHECK (
            status IN (
                       'PENDING',
                       'RETRY',
                       'PROCESSED',
                       'FAILED'
                )
            ),

    -- ========================================================
    -- Retry limits
    -- ========================================================

    CONSTRAINT ck_security_audit_outbox_max_attempts
        CHECK (
            max_attempts BETWEEN 1 AND 100
            ),

    CONSTRAINT ck_security_audit_outbox_attempts
        CHECK (
            attempts >= 0
                AND attempts <= max_attempts
            ),

    -- ========================================================
    -- Safe error codes
    -- ========================================================

    CONSTRAINT ck_security_audit_outbox_error_code
        CHECK (
            last_error_code IS NULL
                OR last_error_code ~ '^[A-Z][A-Z0-9_]{0,99}$'
) ,

    -- ========================================================
    -- Timestamp consistency
    -- ========================================================

    CONSTRAINT ck_security_audit_outbox_occurred_at
        CHECK (
            occurred_at <= created_at
        ),

    CONSTRAINT ck_security_audit_outbox_processed_at
        CHECK (
            processed_at IS NULL
            OR processed_at >= created_at
        ),

    CONSTRAINT ck_security_audit_outbox_next_attempt_at
        CHECK (
            next_attempt_at IS NULL
            OR next_attempt_at >= created_at
        ),

    -- ========================================================
    -- State consistency
    -- ========================================================

    CONSTRAINT ck_security_audit_outbox_state
        CHECK (

            (
                status = 'PENDING'
                AND attempts = 0
                AND next_attempt_at IS NOT NULL
                AND processed_at IS NULL
                AND last_error_code IS NULL
            )

            OR

            (
                status = 'RETRY'
                AND attempts > 0
                AND attempts < max_attempts
                AND next_attempt_at IS NOT NULL
                AND processed_at IS NULL
                AND last_error_code IS NOT NULL
            )

            OR

            (
                status = 'PROCESSED'
                AND attempts > 0
                AND next_attempt_at IS NULL
                AND processed_at IS NOT NULL
                AND last_error_code IS NULL
            )

            OR

            (
                status = 'FAILED'
                AND attempts = max_attempts
                AND next_attempt_at IS NULL
                AND processed_at IS NULL
                AND last_error_code IS NOT NULL
            )
        )
);

-- ============================================================
-- Pending event processing
-- ============================================================

CREATE INDEX ix_security_audit_outbox_due
    ON security_audit_outbox (
                              next_attempt_at,
                              created_at,
                              id
        ) WHERE status IN ('PENDING', 'RETRY');

-- ============================================================
-- Operational monitoring
-- ============================================================

CREATE INDEX ix_security_audit_outbox_failed
    ON security_audit_outbox (
                              created_at,
                              id
        ) WHERE status = 'FAILED';

-- ============================================================
-- Processed event retention
-- ============================================================

CREATE INDEX ix_security_audit_outbox_processed
    ON security_audit_outbox (
                              processed_at,
                              id
        ) WHERE status = 'PROCESSED';

-- ============================================================
-- Referential lookup and tenant audit
-- ============================================================

CREATE INDEX ix_security_audit_outbox_user
    ON security_audit_outbox (
                              user_id,
                              occurred_at DESC
        ) WHERE user_id IS NOT NULL;

CREATE INDEX ix_security_audit_outbox_tenant
    ON security_audit_outbox (
                              tenant_id,
                              occurred_at DESC
        ) WHERE tenant_id IS NOT NULL;

-- ============================================================
-- Documentation
-- ============================================================

COMMENT
ON TABLE security_audit_outbox IS
    'Durable transactional outbox for security revocation events.';

COMMENT
ON COLUMN security_audit_outbox.id IS
    'Event UUID reused as the primary key in security_audit_events.';

COMMENT
ON COLUMN security_audit_outbox.occurred_at IS
    'Original occurrence time preserved in the final audit event.';

COMMENT
ON COLUMN security_audit_outbox.attempts IS
    'Number of completed processing attempts recorded in the database.';

COMMENT
ON COLUMN security_audit_outbox.last_error_code IS
    'Controlled error code. Never store raw exceptions or credentials.';

COMMENT
ON COLUMN security_audit_outbox.processed_at IS
    'Timestamp of successful transfer to the final audit table.';
