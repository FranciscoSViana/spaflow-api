package com.spaflow.access.domain.model;

public record PlatformTenantSummary(
        long trial,
        long active,
        long suspended,
        long cancelled
) {

    public PlatformTenantSummary {

        if (trial < 0
                || active < 0
                || suspended < 0
                || cancelled < 0) {

            throw new IllegalArgumentException(
                    "Tenant counts cannot be negative."
            );
        }
    }

    public long total() {

        return Math.addExact(
                Math.addExact(trial, active),
                Math.addExact(suspended, cancelled)
        );
    }
}
