package com.spaflow.identity.domain.model;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class SecurityAuditOutboxEventTest {

    private static final Instant NOW = Instant.parse("2026-12-05T12:00:00Z");

    private final SecurityAuditEvent event =
            new SecurityAuditEvent(
                    UUID.randomUUID(),
                    UUID.randomUUID(),
                    UUID.randomUUID(),
                    SecurityAuditEventType.LOGOUT_SUCCESS,
                    SecurityAuditOutcome.SUCCESS,
                    "192.0.2.10",
                    "SpaFlow-Test-Agent"
            );

    @ParameterizedTest
    @EnumSource(
            value = SecurityAuditEventType.class,
            names = {
                    "REFRESH_REUSE_DETECTED",
                    "SESSION_FAMILY_REVOKED",
                    "LOGOUT_SUCCESS"
            }
    )
    void shouldSupportCriticalEvents(
            SecurityAuditEventType type
    ) {

        assertTrue(
                SecurityAuditOutboxEvent.supports(type)
        );
    }

    @ParameterizedTest
    @EnumSource(
            value = SecurityAuditEventType.class,
            names = {
                    "REFRESH_REUSE_DETECTED",
                    "SESSION_FAMILY_REVOKED",
                    "LOGOUT_SUCCESS"
            },
            mode = EnumSource.Mode.EXCLUDE
    )
    void shouldRejectNonCriticalEvents(
            SecurityAuditEventType type
    ) {

        assertFalse(
                SecurityAuditOutboxEvent.supports(type)
        );
    }

    @Test
    void shouldPreserveOriginalEventId() {

        assertEquals(
                event.id(),
                pending().id()
        );
    }

    @Test
    void shouldProcessPendingEventAtDueTime() {

        assertTrue(
                pending().canProcessAt(NOW)
        );
    }

    @Test
    void shouldNotProcessEventBeforeDueTime() {

        assertFalse(
                pending().canProcessAt(
                        NOW.minusSeconds(1)
                )
        );
    }

    @Test
    void shouldRejectPendingEventWithAttempts() {

        assertThrows(
                IllegalArgumentException.class,
                () -> create(
                        SecurityAuditOutboxStatus.PENDING,
                        1,
                        NOW,
                        null,
                        null
                )
        );
    }

    @Test
    void shouldRejectPendingWithoutNextAttempt() {

        assertThrows(
                IllegalArgumentException.class,
                () -> create(
                        SecurityAuditOutboxStatus.PENDING,
                        0,
                        null,
                        null,
                        null
                )
        );
    }

    @Test
    void shouldAcceptValidRetryState() {

        SecurityAuditOutboxEvent retry = create(
                SecurityAuditOutboxStatus.RETRY,
                1,
                NOW.plusSeconds(5),
                null,
                "AUDIT_PERSISTENCE_FAILURE"
        );

        assertFalse(retry.canProcessAt(NOW));

        assertTrue(
                retry.canProcessAt(
                        NOW.plusSeconds(5)
                )
        );
    }

    @Test
    void shouldRejectRetryAtMaximumAttempts() {

        assertThrows(
                IllegalArgumentException.class,
                () -> create(
                        SecurityAuditOutboxStatus.RETRY,
                        10,
                        NOW.plusSeconds(5),
                        null,
                        "AUDIT_PERSISTENCE_FAILURE"
                )
        );
    }

    @Test
    void shouldRejectRetryWithoutErrorCode() {

        assertThrows(
                IllegalArgumentException.class,
                () -> create(
                        SecurityAuditOutboxStatus.RETRY,
                        1,
                        NOW.plusSeconds(5),
                        null,
                        null
                )
        );
    }

    @Test
    void shouldNotProcessCompletedEvent() {

        SecurityAuditOutboxEvent processed = create(
                SecurityAuditOutboxStatus.PROCESSED,
                1,
                null,
                NOW.plusSeconds(1),
                null
        );

        assertFalse(
                processed.canProcessAt(
                        NOW.plusSeconds(10)
                )
        );
    }

    @Test
    void shouldRejectProcessedWithoutTimestamp() {

        assertThrows(
                IllegalArgumentException.class,
                () -> create(
                        SecurityAuditOutboxStatus.PROCESSED,
                        1,
                        null,
                        null,
                        null
                )
        );
    }

    @Test
    void shouldNotProcessFailedEvent() {

        SecurityAuditOutboxEvent failed = create(
                SecurityAuditOutboxStatus.FAILED,
                10,
                null,
                null,
                "AUDIT_PERSISTENCE_FAILURE"
        );

        assertFalse(
                failed.canProcessAt(
                        NOW.plusSeconds(100)
                )
        );
    }

    @Test
    void shouldRejectFailedBeforeMaximumAttempts() {

        assertThrows(
                IllegalArgumentException.class,
                () -> create(
                        SecurityAuditOutboxStatus.FAILED,
                        9,
                        null,
                        null,
                        "AUDIT_PERSISTENCE_FAILURE"
                )
        );
    }

    @Test
    void shouldRejectUnsafeErrorCode() {

        assertThrows(
                IllegalArgumentException.class,
                () -> create(
                        SecurityAuditOutboxStatus.RETRY,
                        1,
                        NOW.plusSeconds(5),
                        null,
                        "SQL exception: invalid data"
                )
        );
    }

    @Test
    void shouldNotExposeHttpMetadataInToString() {

        String value = pending().toString();

        assertFalse(value.contains("192.0.2.10"));

        assertFalse(value.contains("SpaFlow-Test-Agent"));
    }

    private SecurityAuditOutboxEvent pending() {

        return create(
                SecurityAuditOutboxStatus.PENDING,
                0,
                NOW,
                null,
                null
        );
    }

    private SecurityAuditOutboxEvent create(
            SecurityAuditOutboxStatus status,
            int attempts,
            Instant nextAttemptAt,
            Instant processedAt,
            String errorCode
    ) {

        return new SecurityAuditOutboxEvent(
                event,
                status,
                attempts,
                10,
                nextAttemptAt,
                NOW,
                NOW,
                processedAt,
                errorCode
        );
    }
}
