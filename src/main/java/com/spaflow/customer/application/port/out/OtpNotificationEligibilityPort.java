package com.spaflow.customer.application.port.out;

import com.spaflow.customer.domain.model.VerificationChannel;

import java.util.UUID;

public interface OtpNotificationEligibilityPort {

    boolean isEligible(
            UUID notificationId,
            UUID tenantId,
            UUID verificationId,
            UUID claimToken,
            VerificationChannel channel,
            String codeHash,
            String destination
    );
}
