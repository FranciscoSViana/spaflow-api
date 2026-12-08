package com.spaflow.notification.adapter.out.persistence;

import com.spaflow.notification.domain.model.*;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

final class NotificationJdbcMapper {

    private NotificationJdbcMapper() {
    }

    static NotificationPreference preference(
            ResultSet rs,
            int rowNum
    ) throws SQLException {

        return new NotificationPreference(
                uuid(rs, "id"),
                uuid(rs, "tenant_id"),
                NotificationEventType.valueOf(
                        rs.getString("event_type")
                ),
                NotificationChannel.valueOf(
                        rs.getString("channel")
                ),
                rs.getBoolean("enabled"),
                rs.getObject(
                        "reminder_offset_minutes",
                        Integer.class
                ),
                rs.getLong("version"),
                instant(rs, "created_at"),
                instant(rs, "updated_at")
        );
    }

    static NotificationTemplate template(
            ResultSet rs,
            int rowNum
    ) throws SQLException {

        return new NotificationTemplate(
                uuid(rs, "id"),
                uuid(rs, "tenant_id"),
                NotificationEventType.valueOf(
                        rs.getString("event_type")
                ),
                NotificationChannel.valueOf(
                        rs.getString("channel")
                ),
                rs.getInt("template_version"),
                rs.getString("subject"),
                rs.getString("body"),
                rs.getBoolean("active"),
                instant(rs, "created_at"),
                instant(rs, "updated_at")
        );
    }

    static NotificationOutbox outbox(
            ResultSet rs,
            int rowNum
    ) throws SQLException {

        var reference = new NotificationReference(
                NotificationReferenceType.valueOf(
                        rs.getString("reference_type")
                ),
                uuid(rs, "reference_id"),
                rs.getObject(
                        "reference_revision",
                        Long.class
                )
        );

        var payload = new EncryptedNotificationPayload(
                rs.getString("encrypted_payload"),
                rs.getString("encryption_key_version")
        );

        return new NotificationOutbox(
                uuid(rs, "id"),
                uuid(rs, "tenant_id"),
                NotificationEventType.valueOf(
                        rs.getString("event_type")
                ),
                NotificationChannel.valueOf(
                        rs.getString("channel")
                ),
                reference,
                uuid(rs, "template_id"),
                rs.getString("idempotency_key"),
                payload,
                NotificationStatus.valueOf(
                        rs.getString("status")
                ),
                rs.getInt("attempts"),
                rs.getInt("max_attempts"),
                instant(rs, "scheduled_at"),
                instant(rs, "next_attempt_at"),
                instant(rs, "expires_at"),
                uuid(rs, "claim_token"),
                instant(rs, "locked_until"),
                instant(rs, "sent_at"),
                instant(rs, "finished_at"),
                rs.getString("last_error_code"),
                instant(rs, "created_at"),
                instant(rs, "updated_at")
        );
    }

    static NotificationAttempt attempt(
            ResultSet rs,
            int rowNum
    ) throws SQLException {

        return new NotificationAttempt(
                uuid(rs, "id"),
                uuid(rs, "tenant_id"),
                uuid(rs, "notification_id"),
                rs.getInt("attempt_number"),
                uuid(rs, "claim_token"),
                NotificationAttemptOutcome.valueOf(
                        rs.getString("outcome")
                ),
                rs.getString("error_code"),
                instant(rs, "started_at"),
                instant(rs, "finished_at")
        );
    }

    static Timestamp timestamp(Instant value) {

        return value == null
                ? null
                : Timestamp.from(value);
    }

    static String enumName(Enum<?> value) {

        return value == null
                ? null
                : value.name();
    }

    static void validatePagination(
            int limit,
            long offset
    ) {

        if (limit < 1
                || limit > 101
                || offset < 0
                || offset > 100000) {

            throw new IllegalArgumentException(
                    "Invalid notification pagination"
            );
        }
    }

    private static UUID uuid(
            ResultSet rs,
            String column
    ) throws SQLException {

        return rs.getObject(column, UUID.class);
    }

    private static Instant instant(
            ResultSet rs,
            String column
    ) throws SQLException {

        Timestamp value = rs.getTimestamp(column);

        return value == null
                ? null
                : value.toInstant();
    }
}
