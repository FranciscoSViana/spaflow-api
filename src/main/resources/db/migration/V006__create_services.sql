CREATE TABLE service_categories
(
    id          UUID PRIMARY KEY,
    tenant_id   UUID         NOT NULL,
    name        VARCHAR(100) NOT NULL,
    description VARCHAR(500),
    active      BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at  TIMESTAMPTZ  NOT NULL,
    updated_at  TIMESTAMPTZ  NOT NULL,

    CONSTRAINT fk_service_categories_tenant
        FOREIGN KEY (tenant_id)
            REFERENCES tenants (id),

    CONSTRAINT uq_service_categories_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT ck_service_categories_name
        CHECK (LENGTH(TRIM(name)) > 0)
);

CREATE UNIQUE INDEX uq_service_categories_name
    ON service_categories (tenant_id, LOWER(name));

CREATE TABLE spa_services
(
    id               UUID PRIMARY KEY,
    tenant_id        UUID           NOT NULL,
    category_id      UUID           NOT NULL,

    name             VARCHAR(150)   NOT NULL,
    description      TEXT,
    duration_minutes INTEGER        NOT NULL,
    price            NUMERIC(12, 2) NOT NULL,
    status           VARCHAR(20)    NOT NULL DEFAULT 'ACTIVE',

    created_at       TIMESTAMPTZ    NOT NULL,
    updated_at       TIMESTAMPTZ    NOT NULL,

    CONSTRAINT fk_spa_services_tenant
        FOREIGN KEY (tenant_id)
            REFERENCES tenants (id),

    CONSTRAINT fk_spa_services_category
        FOREIGN KEY (tenant_id, category_id)
            REFERENCES service_categories (tenant_id, id),

    CONSTRAINT uq_spa_services_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT ck_spa_services_name
        CHECK (LENGTH(TRIM(name)) > 0),

    CONSTRAINT ck_spa_services_duration
        CHECK (duration_minutes BETWEEN 5 AND 1440),

    CONSTRAINT ck_spa_services_price
        CHECK (price >= 0),

    CONSTRAINT ck_spa_services_status
        CHECK (status IN ('ACTIVE', 'INACTIVE'))
);

CREATE INDEX idx_spa_services_tenant_status
    ON spa_services (tenant_id, status);

CREATE INDEX idx_spa_services_tenant_category
    ON spa_services (tenant_id, category_id);

CREATE UNIQUE INDEX uq_spa_services_name
    ON spa_services (tenant_id, LOWER(name));