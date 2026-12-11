CREATE TABLE customer_link_requests
(
    id                  UUID        NOT NULL,
    user_id             UUID        NOT NULL,
    tenant_id           UUID        NOT NULL,
    status              VARCHAR(20) NOT NULL,
    created_at          TIMESTAMPTZ NOT NULL,
    expires_at          TIMESTAMPTZ NOT NULL,
    reviewed_at         TIMESTAMPTZ,
    reviewed_by_user_id UUID,
    authorization_id    UUID,

    CONSTRAINT pk_customer_link_requests
        PRIMARY KEY (id),

    CONSTRAINT fk_customer_link_request_account
        FOREIGN KEY (user_id)
            REFERENCES customer_accounts (user_id),

    CONSTRAINT fk_customer_link_request_tenant
        FOREIGN KEY (tenant_id)
            REFERENCES tenants (id),

    CONSTRAINT fk_customer_link_request_reviewer
        FOREIGN KEY (reviewed_by_user_id)
            REFERENCES users (id),

    CONSTRAINT fk_customer_link_request_authorization
        FOREIGN KEY (authorization_id)
            REFERENCES customer_account_link_authorizations (id),

    CONSTRAINT uk_customer_link_request_authorization
        UNIQUE (authorization_id),

    CONSTRAINT ck_customer_link_request_status
        CHECK (
            status IN (
                       'PENDING',
                       'APPROVED',
                       'REJECTED',
                       'CANCELLED',
                       'EXPIRED'
                )
            ),

    CONSTRAINT ck_customer_link_request_expiration
        CHECK (expires_at > created_at),

    CONSTRAINT ck_customer_link_request_review
        CHECK (
            (
                status IN ('APPROVED', 'REJECTED')
                    AND reviewed_at IS NOT NULL
                    AND reviewed_by_user_id IS NOT NULL
                )
                OR (
                status IN ('PENDING', 'CANCELLED', 'EXPIRED')
                    AND reviewed_at IS NULL
                    AND reviewed_by_user_id IS NULL
                )
            ),

    CONSTRAINT ck_customer_link_request_approval
        CHECK (
            (status = 'APPROVED' AND authorization_id IS NOT NULL)
                OR
            (status <> 'APPROVED' AND authorization_id IS NULL)
            )
);

CREATE UNIQUE INDEX ux_customer_link_request_pending
    ON customer_link_requests (user_id, tenant_id) WHERE status = 'PENDING';

CREATE INDEX ix_customer_link_request_tenant
    ON customer_link_requests (
                               tenant_id,
                               status,
                               created_at DESC
        );

CREATE INDEX ix_customer_link_request_user
    ON customer_link_requests (
                               user_id,
                               created_at DESC
        );
