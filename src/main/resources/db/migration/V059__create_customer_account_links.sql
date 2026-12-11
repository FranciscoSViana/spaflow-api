CREATE TABLE customer_account_links
(
    id          UUID        NOT NULL,
    user_id     UUID        NOT NULL,
    tenant_id   UUID        NOT NULL,
    customer_id UUID        NOT NULL,
    linked_at   TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT pk_customer_account_links
        PRIMARY KEY (id),

    CONSTRAINT fk_customer_account_links_user
        FOREIGN KEY (user_id)
            REFERENCES users (id),

    CONSTRAINT fk_customer_account_links_tenant
        FOREIGN KEY (tenant_id)
            REFERENCES tenants (id),

    CONSTRAINT fk_customer_account_links_customer
        FOREIGN KEY (tenant_id, customer_id)
            REFERENCES customers (tenant_id, id),

    CONSTRAINT uq_customer_account_links_user_tenant
        UNIQUE (user_id, tenant_id),

    CONSTRAINT uq_customer_account_links_customer
        UNIQUE (tenant_id, customer_id)
);

CREATE INDEX ix_customer_account_links_tenant_user
    ON customer_account_links (tenant_id, user_id);
