ALTER TABLE customer_account_link_authorizations
    ADD CONSTRAINT uk_customer_link_authorization_scope
        UNIQUE (id, user_id, tenant_id);

ALTER TABLE customer_link_requests
    ADD CONSTRAINT fk_customer_link_request_authorization_scope
        FOREIGN KEY (authorization_id, user_id, tenant_id)
            REFERENCES customer_account_link_authorizations
                (id, user_id, tenant_id);

ALTER TABLE customer_link_requests
    ADD COLUMN confirmed_at TIMESTAMPTZ;

ALTER TABLE customer_link_requests
    ADD CONSTRAINT ck_customer_link_request_confirmation
        CHECK (
            confirmed_at IS NULL
                OR (
                status = 'APPROVED'
                    AND authorization_id IS NOT NULL
                    AND reviewed_at IS NOT NULL
                    AND confirmed_at >= reviewed_at
                )
            );

ALTER TABLE customer_link_requests
    ADD CONSTRAINT ck_customer_link_request_review_period
        CHECK (
            reviewed_at IS NULL
                OR (
                reviewed_at >= created_at
                    AND reviewed_at < expires_at
                )
            );

CREATE INDEX ix_customer_link_request_user_created
    ON customer_link_requests (user_id, created_at);
