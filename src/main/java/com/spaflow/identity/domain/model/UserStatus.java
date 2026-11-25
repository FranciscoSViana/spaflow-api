package com.spaflow.identity.domain.model;

public enum UserStatus {
    ACTIVE,
    BLOCKED,
    DISABLED;

    public boolean canAuthenticate() {
        return this == ACTIVE;
    }
}
