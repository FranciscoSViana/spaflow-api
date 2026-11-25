CREATE TABLE availability_weekly_hours
(
    id              UUID PRIMARY KEY,

    tenant_id       UUID        NOT NULL
        REFERENCES tenants (id),

    professional_id UUID,

    day_of_week     SMALLINT    NOT NULL,

    start_time      TIME        NOT NULL,
    end_time        TIME        NOT NULL,

    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT ck_availability_day
        CHECK (day_of_week BETWEEN 1 AND 7),

    CONSTRAINT ck_availability_hours
        CHECK (start_time < end_time)
);

CREATE INDEX idx_availability_weekly_lookup
    ON availability_weekly_hours (
                                  tenant_id,
                                  professional_id,
                                  day_of_week
        );

CREATE TABLE availability_blocks
(
    id              UUID PRIMARY KEY,

    tenant_id       UUID        NOT NULL
        REFERENCES tenants (id),

    professional_id UUID,

    starts_at       TIMESTAMPTZ NOT NULL,
    ends_at         TIMESTAMPTZ NOT NULL,

    reason          VARCHAR(255),

    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT ck_availability_blocks
        CHECK (starts_at < ends_at)
);

CREATE INDEX idx_availability_blocks_lookup
    ON availability_blocks (
                            tenant_id,
                            professional_id,
                            starts_at,
                            ends_at
        );