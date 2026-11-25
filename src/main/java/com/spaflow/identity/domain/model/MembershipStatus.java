package com.spaflow.identity.domain.model;

public enum MembershipStatus {
    ACTIVE,
    SUSPENDED,
    REVOKED;

    public boolean grantsAccess() {
        return this == ACTIVE;
    }
}
