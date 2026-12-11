ALTER TABLE customer_account_links
    ADD CONSTRAINT fk_customer_account_links_account
        FOREIGN KEY (user_id)
            REFERENCES customer_accounts (user_id);

CREATE TABLE customer_account_link_audit
(
    id          UUID        NOT NULL,
    user_id     UUID        NOT NULL,
    tenant_id   UUID        NOT NULL,
    customer_id UUID        NOT NULL,
    event_type  VARCHAR(30) NOT NULL,
    proof_type  VARCHAR(30) NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT pk_customer_account_link_audit
        PRIMARY KEY (id),

    CONSTRAINT fk_customer_link_audit_account
        FOREIGN KEY (user_id)
            REFERENCES customer_accounts (user_id),

    CONSTRAINT fk_customer_link_audit_customer
        FOREIGN KEY (tenant_id, customer_id)
            REFERENCES customers (tenant_id, id),

    CONSTRAINT ck_customer_link_audit_event
        CHECK (
            event_type IN (
                           'LINK_CREATED',
                           'LINK_REVOKED'
                )
            ),

    CONSTRAINT ck_customer_link_audit_proof
        CHECK (
            proof_type IN (
                           'VERIFIED_CONTACTS',
                           'AUTHORIZED_REVIEW',
                           'AUTHENTICATED_BOOKING'
                )
            )
);

CREATE INDEX ix_customer_link_audit_user
    ON customer_account_link_audit (
                                    user_id,
                                    occurred_at DESC
        );

CREATE INDEX ix_customer_link_audit_tenant
    ON customer_account_link_audit (
                                    tenant_id,
                                    customer_id,
                                    occurred_at DESC
        );
