package com.spaflow.tenant.domain.model;

public enum TenantRegistrationStatus {

    PENDING_EMAIL_VERIFICATION,

    PENDING_REVIEW,

    APPROVED,

    REJECTED,

    CANCELLED;

    public boolean canVerifyEmail() {

        return this == PENDING_EMAIL_VERIFICATION;
    }

    public boolean canReview() {

        return this == PENDING_REVIEW;
    }

    public boolean canCancel() {

        return this == PENDING_EMAIL_VERIFICATION
                || this == PENDING_REVIEW;
    }

    public boolean isFinalized() {

        return this == APPROVED
                || this == REJECTED
                || this == CANCELLED;
    }

    public boolean canTransitionTo(
            TenantRegistrationStatus target
    ) {

        if (target == null || target == this) {

            return false;
        }

        return switch (this) {

            case PENDING_EMAIL_VERIFICATION -> target == PENDING_REVIEW
                    || target == CANCELLED;

            case PENDING_REVIEW -> target == APPROVED
                    || target == REJECTED
                    || target == CANCELLED;

            case APPROVED, REJECTED, CANCELLED -> false;
        };
    }
}
