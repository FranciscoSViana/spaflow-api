CREATE TABLE booking_policy_override_audit
(
    id            UUID PRIMARY KEY,
    tenant_id     UUID         NOT NULL,
    booking_id    UUID         NOT NULL,
    actor_user_id UUID         NOT NULL,
    operation     VARCHAR(20)  NOT NULL,
    reason        VARCHAR(500) NOT NULL,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT NOW(),

    CONSTRAINT ck_booking_policy_override_operation
        CHECK (operation IN ('CREATE', 'CANCEL', 'RESCHEDULE')),

    CONSTRAINT ck_booking_policy_override_reason
        CHECK (length(trim(reason)) BETWEEN 1 AND 500)
);

CREATE INDEX idx_booking_policy_override_audit_tenant_booking
    ON booking_policy_override_audit (tenant_id, booking_id);

CREATE INDEX idx_booking_policy_override_audit_actor
    ON booking_policy_override_audit (actor_user_id, created_at DESC);