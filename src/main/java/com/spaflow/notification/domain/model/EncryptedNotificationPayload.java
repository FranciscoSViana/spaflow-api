package com.spaflow.notification.domain.model;

public record EncryptedNotificationPayload(

        String ciphertext,
        String keyVersion

) {

    public static final int MAX_CIPHERTEXT_LENGTH = 65536;

    public static final int MAX_KEY_VERSION_LENGTH = 32;

    public EncryptedNotificationPayload {

        NotificationValidation.requiredText(
                ciphertext,
                MAX_CIPHERTEXT_LENGTH,
                "encrypted notification payload"
        );

        NotificationValidation.requiredText(
                keyVersion,
                MAX_KEY_VERSION_LENGTH,
                "encryption key version"
        );
    }

    @Override
    public String toString() {

        return "EncryptedNotificationPayload[REDACTED]";
    }
}
