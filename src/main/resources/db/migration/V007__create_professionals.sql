CREATE TABLE professionals
(
    id         UUID PRIMARY KEY,
    tenant_id  UUID         NOT NULL,
    full_name  VARCHAR(150) NOT NULL,
    email      VARCHAR(254),
    phone      VARCHAR(30),
    biography  TEXT,
    status     VARCHAR(20)  NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMPTZ  NOT NULL,
    updated_at TIMESTAMPTZ  NOT NULL,

    CONSTRAINT fk_professionals_tenant
        FOREIGN KEY (tenant_id)
            REFERENCES tenants (id),

    CONSTRAINT uq_professionals_tenant_id
        UNIQUE (tenant_id, id),

    CONSTRAINT ck_professionals_name
        CHECK (LENGTH(TRIM(full_name)) > 0),

    CONSTRAINT ck_professionals_status
        CHECK (status IN ('ACTIVE', 'INACTIVE'))
);

CREATE INDEX idx_professionals_tenant_status
    ON professionals (tenant_id, status);

CREATE INDEX idx_professionals_tenant_name
    ON professionals (tenant_id, full_name);

CREATE TABLE professional_services
(
    tenant_id               UUID        NOT NULL,
    professional_id         UUID        NOT NULL,
    service_id              UUID        NOT NULL,

    custom_price            NUMERIC(12, 2),
    custom_duration_minutes INTEGER,

    created_at              TIMESTAMPTZ NOT NULL,

    CONSTRAINT pk_professional_services
        PRIMARY KEY (tenant_id, professional_id, service_id),

    CONSTRAINT fk_professional_services_professional
        FOREIGN KEY (tenant_id, professional_id)
            REFERENCES professionals (tenant_id, id),

    CONSTRAINT fk_professional_services_service
        FOREIGN KEY (tenant_id, service_id)
            REFERENCES spa_services (tenant_id, id),

    CONSTRAINT ck_professional_services_price
        CHECK (
            custom_price IS NULL
                OR custom_price >= 0
            ),

    CONSTRAINT ck_professional_services_duration
        CHECK (
            custom_duration_minutes IS NULL
                OR custom_duration_minutes BETWEEN 5 AND 1440
            )
);

CREATE INDEX idx_professional_services_service
    ON professional_services (tenant_id, service_id);