package com.spaflow.identity.domain.model;

import java.time.Duration;

public enum CustomerAccountTokenPurpose {

    EMAIL_VERIFICATION(Duration.ofMinutes(30)),
    PASSWORD_RESET(Duration.ofMinutes(15));

    private final Duration ttl;

    CustomerAccountTokenPurpose(Duration ttl) {
        this.ttl = ttl;
    }

    public Duration ttl() {
        return ttl;
    }
}
