CREATE TABLE refresh_session_families
(
    id                UUID PRIMARY KEY,
    user_id           UUID        NOT NULL
        REFERENCES users (id) ON DELETE RESTRICT,
    tenant_id         UUID
        REFERENCES tenants (id) ON DELETE RESTRICT,
    created_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
    revoked_at        TIMESTAMPTZ,
    revocation_reason VARCHAR(30),
    CONSTRAINT ck_refresh_family_revocation
        CHECK (
            (revoked_at IS NULL AND revocation_reason IS NULL)
                OR
            (revoked_at IS NOT NULL AND revocation_reason IS NOT NULL)
            ),
    CONSTRAINT ck_refresh_family_reason
        CHECK (
            revocation_reason IS NULL
                OR revocation_reason IN ('REUSE_DETECTED', 'LOGOUT', 'ADMIN_REVOKED')
            )
);

INSERT INTO refresh_session_families (id,
                                      user_id,
                                      tenant_id,
                                      created_at)
SELECT DISTINCT
ON (family_id)
    family_id,
    user_id,
    tenant_id,
    created_at
FROM refresh_sessions
ORDER BY family_id, created_at, id;

ALTER TABLE refresh_sessions
    ADD CONSTRAINT fk_refresh_sessions_family
        FOREIGN KEY (family_id)
            REFERENCES refresh_session_families (id)
            ON DELETE RESTRICT;

CREATE INDEX ix_refresh_families_user
    ON refresh_session_families (user_id);

CREATE INDEX ix_refresh_families_tenant
    ON refresh_session_families (tenant_id);
