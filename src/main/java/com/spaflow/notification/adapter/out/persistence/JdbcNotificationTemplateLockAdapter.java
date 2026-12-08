package com.spaflow.notification.adapter.out.persistence;

import com.spaflow.notification.application.port.out.NotificationTemplateLockPort;
import com.spaflow.notification.domain.model.NotificationChannel;
import com.spaflow.notification.domain.model.NotificationEventType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;
import java.util.UUID;

@Repository
public class JdbcNotificationTemplateLockAdapter implements NotificationTemplateLockPort {

    private final JdbcTemplate jdbc;

    public JdbcNotificationTemplateLockAdapter(
            JdbcTemplate jdbc
    ) {

        this.jdbc = jdbc;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void lock(
            UUID tenantId,
            NotificationEventType eventType,
            NotificationChannel channel
    ) {

        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(eventType);
        Objects.requireNonNull(channel);

        String key = "spaflow:notification:template:"
                + tenantId
                + ":"
                + eventType.name()
                + ":"
                + channel.name();

        jdbc.query(
                """
                        SELECT pg_advisory_xact_lock(
                            hashtextextended(
                                CAST(? AS TEXT),
                                CAST(0 AS BIGINT)
                            )
                        )
                        """,
                rs -> {
                    if (!rs.next()) {

                        throw new IllegalStateException(
                                "Notification lock was not acquired"
                        );
                    }

                    return Boolean.TRUE;
                },
                key
        );
    }
}
