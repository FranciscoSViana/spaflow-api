package com.spaflow.identity.application.port.out;

import com.spaflow.identity.domain.model.CustomerAccountTokenPurpose;

import java.time.Instant;
import java.util.UUID;

public interface CustomerAccountNotificationPort {

    void enqueue(
            UUID userId,
            String email,
            CustomerAccountTokenPurpose purpose,
            String rawToken,
            Instant expiresAt
    );
}
