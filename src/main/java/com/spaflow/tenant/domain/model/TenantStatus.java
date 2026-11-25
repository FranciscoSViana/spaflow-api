
package com.spaflow.tenant.domain.model;

public enum TenantStatus {

    TRIAL,
    ACTIVE,
    SUSPENDED,
    CANCELLED;

    public boolean canOperate() {
        return this == TRIAL || this == ACTIVE;
    }
}
