package com.spaflow.identity.application.usecase;

import com.spaflow.identity.application.exception.SecurityAuditPersistenceException;
import com.spaflow.identity.application.port.out.SecurityAuditOutboxRepositoryPort;
import com.spaflow.identity.domain.model.*;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SecurityAuditOutboxApplicationServiceTest {

    private final SecurityAuditOutboxRepositoryPort repository =
            mock(SecurityAuditOutboxRepositoryPort.class);

    private final SecurityAuditOutboxPolicy policy =
            new SecurityAuditOutboxPolicy(
                    20,
                    10,
                    Duration.ofSeconds(5),
                    Duration.ofMinutes(15)
            );

    private final SecurityAuditOutboxApplicationService service =
            new SecurityAuditOutboxApplicationService(
                    repository,
                    policy
            );

    @Test
    void shouldEnqueueLogoutEvent() {

        SecurityAuditEvent event = event(
                SecurityAuditEventType.LOGOUT_SUCCESS,
                SecurityAuditOutcome.SUCCESS
        );

        service.enqueue(event);

        verify(repository).enqueue(event, 10);

        verifyNoMoreInteractions(repository);
    }

    @Test
    void shouldEnqueueFamilyRevocationEvent() {

        SecurityAuditEvent event = event(
                SecurityAuditEventType.SESSION_FAMILY_REVOKED,
                SecurityAuditOutcome.SUCCESS
        );

        service.enqueue(event);

        verify(repository).enqueue(event, 10);
    }

    @Test
    void shouldEnqueueReuseDetectionEvent() {

        SecurityAuditEvent event = event(
                SecurityAuditEventType.REFRESH_REUSE_DETECTED,
                SecurityAuditOutcome.FAILURE
        );

        service.enqueue(event);

        verify(repository).enqueue(event, 10);
    }

    @Test
    void shouldRejectNonCriticalEvent() {

        SecurityAuditEvent event = event(
                SecurityAuditEventType.LOGIN_SUCCESS,
                SecurityAuditOutcome.SUCCESS
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> service.enqueue(event)
        );

        verifyNoInteractions(repository);
    }

    @Test
    void shouldRejectNullEvent() {

        assertThrows(
                NullPointerException.class,
                () -> service.enqueue(null)
        );

        verifyNoInteractions(repository);
    }

    @Test
    void shouldPropagatePersistenceFailure() {

        SecurityAuditEvent event = event(
                SecurityAuditEventType.LOGOUT_SUCCESS,
                SecurityAuditOutcome.SUCCESS
        );

        SecurityAuditPersistenceException failure =
                new SecurityAuditPersistenceException(
                        new IllegalStateException(
                                "Simulated persistence failure"
                        )
                );

        doThrow(failure)
                .when(repository)
                .enqueue(event, 10);

        assertSame(
                failure,
                assertThrows(
                        SecurityAuditPersistenceException.class,
                        () -> service.enqueue(event)
                )
        );
    }

    private SecurityAuditEvent event(
            SecurityAuditEventType type,
            SecurityAuditOutcome outcome
    ) {

        return new SecurityAuditEvent(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                type,
                outcome,
                "192.0.2.10",
                "SpaFlow-Test-Agent"
        );
    }
}
