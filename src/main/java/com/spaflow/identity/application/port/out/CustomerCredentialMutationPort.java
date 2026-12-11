package com.spaflow.identity.application.port.out;

import java.time.Instant;
import java.util.UUID;

public interface CustomerCredentialMutationPort {

    boolean replacePassword(
            UUID userId,
            String expectedPasswordHash,
            String newPasswordHash,
            Instant updatedAt
    );

    boolean verifyEmailAndSetPassword(
            UUID userId,
            String expectedEmail,
            String expectedPasswordHash,
            String newPasswordHash,
            Instant verifiedAt
    );
}
