CREATE TABLE rate_limit_counters
(
    policy        VARCHAR(64) NOT NULL,
    subject_hash  VARCHAR(64) NOT NULL,
    window_start  TIMESTAMPTZ NOT NULL,
    expires_at    TIMESTAMPTZ NOT NULL,
    request_count INTEGER     NOT NULL DEFAULT 1,

    CONSTRAINT pk_rate_limit_counters
        PRIMARY KEY (
                     policy,
                     subject_hash,
                     window_start
            ),

    CONSTRAINT ck_rate_limit_subject_hash
        CHECK (subject_hash ~ '^[a-f0-9]{64}$'
) ,

    CONSTRAINT ck_rate_limit_request_count
        CHECK (request_count > 0),

    CONSTRAINT ck_rate_limit_expiration
        CHECK (expires_at > window_start)
);

CREATE INDEX idx_rate_limit_counters_expiration
    ON rate_limit_counters (expires_at);