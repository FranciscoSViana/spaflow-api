package com.spaflow.identity.domain.model;

public enum SecurityAuditOutboxStatus {

    PENDING,
    RETRY,
    PROCESSED,
    FAILED
}
