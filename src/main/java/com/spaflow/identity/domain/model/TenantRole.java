package com.spaflow.identity.domain.model;

public enum TenantRole {
    TENANT_OWNER,
    TENANT_ADMIN,
    TENANT_STAFF;

    public boolean canManageSettings() {
        return this == TENANT_OWNER
                || this == TENANT_ADMIN;
    }

    public boolean canManageMembers() {
        return this == TENANT_OWNER;
    }
}
