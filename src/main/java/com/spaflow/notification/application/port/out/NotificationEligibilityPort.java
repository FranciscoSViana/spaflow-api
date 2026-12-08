package com.spaflow.notification.application.port.out;

import com.spaflow.notification.domain.model.NotificationMessage;
import com.spaflow.notification.domain.model.NotificationOutbox;

import java.time.Instant;

public interface NotificationEligibilityPort {

    boolean isEligible(
            NotificationOutbox notification,
            Instant now
    );

    boolean isEligible(
            NotificationOutbox notification,
            NotificationMessage message,
            Instant now
    );
}
