package com.spaflow.identity.domain.model;

public enum CustomerAccountStatus {

    ACTIVE,
    DISABLED;

    public boolean canAuthenticate() {
        return this == ACTIVE;
    }
}
