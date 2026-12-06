package com.spaflow.identity.application.usecase;

import com.spaflow.identity.application.port.in.SecurityRequestContext;
import com.spaflow.identity.application.port.out.SecurityAuditPort;
import com.spaflow.identity.domain.model.SecurityAuditEvent;
import com.spaflow.identity.domain.model.SecurityAuditEventType;
import com.spaflow.identity.domain.model.SecurityAuditOutcome;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SecurityAuditApplicationServiceTest {

    private final SecurityAuditPort auditPort = mock(SecurityAuditPort.class);

    private final SecurityAuditOutboxApplicationService outbox =
            mock(SecurityAuditOutboxApplicationService.class);

    private final SecurityAuditApplicationService service =
            new SecurityAuditApplicationService(
                    auditPort,
                    outbox
            );

    private final UUID userId = UUID.randomUUID();

    private final UUID tenantId = UUID.randomUUID();

    private final SecurityRequestContext context =
            new SecurityRequestContext(
                    "192.0.2.10",
                    "SpaFlow-Security-Audit-Test"
            );

    @ParameterizedTest
    @EnumSource(
            value = SecurityAuditEventType.class,
            names = {
                    "LOGIN_SUCCESS",
                    "LOGIN_FAILURE",
                    "REFRESH_SUCCESS",
                    "REFRESH_FAILURE",
                    "REFRESH_SESSION_EXPIRED",
                    "REFRESH_FAMILY_EXPIRED"
            }
    )
    void shouldPersistOrdinaryEventsSynchronously(
            SecurityAuditEventType eventType
    ) {

        SecurityAuditOutcome outcome =
                switch (eventType) {

                    case LOGIN_SUCCESS, REFRESH_SUCCESS -> SecurityAuditOutcome.SUCCESS;

                    default -> SecurityAuditOutcome.FAILURE;
                };

        service.recordInCurrentTransaction(
                userId,
                tenantId,
                eventType,
                outcome,
                context
        );

        ArgumentCaptor<SecurityAuditEvent> captor =
                ArgumentCaptor.forClass(
                        SecurityAuditEvent.class
                );

        verify(auditPort).record(captor.capture());

        verifyNoInteractions(outbox);

        assertEvent(
                captor.getValue(),
                eventType,
                outcome
        );
    }

    @ParameterizedTest
    @EnumSource(
            value = SecurityAuditEventType.class,
            names = {
                    "SESSION_FAMILY_REVOKED",
                    "LOGOUT_SUCCESS",
                    "REFRESH_REUSE_DETECTED"
            }
    )
    void shouldEnqueueRevocationEvents(
            SecurityAuditEventType eventType
    ) {

        SecurityAuditOutcome outcome =
                eventType ==
                        SecurityAuditEventType.REFRESH_REUSE_DETECTED

                        ? SecurityAuditOutcome.FAILURE
                        : SecurityAuditOutcome.SUCCESS;

        service.recordInCurrentTransaction(
                userId,
                tenantId,
                eventType,
                outcome,
                context
        );

        ArgumentCaptor<SecurityAuditEvent> captor =
                ArgumentCaptor.forClass(
                        SecurityAuditEvent.class
                );

        verify(outbox).enqueue(captor.capture());

        verifyNoInteractions(auditPort);

        assertEvent(
                captor.getValue(),
                eventType,
                outcome
        );
    }

    @ParameterizedTest
    @EnumSource(
            value = SecurityAuditEventType.class,
            names = {
                    "LOGIN_FAILURE",
                    "REFRESH_FAILURE"
            }
    )
    void shouldPersistIndependentAnonymousFailures(
            SecurityAuditEventType eventType
    ) {

        service.recordIndependentFailure(
                eventType,
                context
        );

        ArgumentCaptor<SecurityAuditEvent> captor =
                ArgumentCaptor.forClass(
                        SecurityAuditEvent.class
                );

        verify(auditPort).record(captor.capture());

        verifyNoInteractions(outbox);

        SecurityAuditEvent event = captor.getValue();

        assertNotNull(event.id());

        assertNull(event.userId());

        assertNull(event.tenantId());

        assertEquals(eventType, event.eventType());

        assertEquals(
                SecurityAuditOutcome.FAILURE,
                event.outcome()
        );

        assertEquals(
                context.ipAddress(),
                event.ipAddress()
        );

        assertEquals(
                context.userAgent(),
                event.userAgent()
        );
    }

    @ParameterizedTest
    @EnumSource(
            value = SecurityAuditEventType.class,
            names = {
                    "SESSION_FAMILY_REVOKED",
                    "LOGOUT_SUCCESS",
                    "REFRESH_REUSE_DETECTED"
            }
    )
    void shouldRejectIndependentRevocationEvents(
            SecurityAuditEventType eventType
    ) {

        assertThrows(
                IllegalArgumentException.class,
                () -> service.recordIndependentFailure(
                        eventType,
                        context
                )
        );

        verifyNoInteractions(auditPort, outbox);
    }

    @Test
    void shouldPropagateOutboxPersistenceFailure() {

        IllegalStateException failure =
                new IllegalStateException(
                        "Simulated outbox failure"
                );

        doThrow(failure)
                .when(outbox)
                .enqueue(any(SecurityAuditEvent.class));

        assertSame(
                failure,
                assertThrows(
                        IllegalStateException.class,
                        () -> service.recordInCurrentTransaction(
                                userId,
                                tenantId,
                                SecurityAuditEventType.LOGOUT_SUCCESS,
                                SecurityAuditOutcome.SUCCESS,
                                context
                        )
                )
        );

        verifyNoInteractions(auditPort);
    }

    @Test
    void shouldPropagateSynchronousPersistenceFailure() {

        IllegalStateException failure =
                new IllegalStateException(
                        "Simulated audit failure"
                );

        doThrow(failure)
                .when(auditPort)
                .record(any(SecurityAuditEvent.class));

        assertSame(
                failure,
                assertThrows(
                        IllegalStateException.class,
                        () -> service.recordInCurrentTransaction(
                                userId,
                                tenantId,
                                SecurityAuditEventType.LOGIN_SUCCESS,
                                SecurityAuditOutcome.SUCCESS,
                                context
                        )
                )
        );

        verifyNoInteractions(outbox);
    }

    @Test
    void shouldRejectInvalidEventOutcome() {

        assertThrows(
                IllegalArgumentException.class,
                () -> service.recordInCurrentTransaction(
                        userId,
                        tenantId,
                        SecurityAuditEventType.LOGOUT_SUCCESS,
                        SecurityAuditOutcome.FAILURE,
                        context
                )
        );

        verifyNoInteractions(auditPort, outbox);
    }

    @Test
    void shouldRejectNullRequestContext() {

        assertThrows(
                NullPointerException.class,
                () -> service.recordInCurrentTransaction(
                        userId,
                        tenantId,
                        SecurityAuditEventType.LOGIN_SUCCESS,
                        SecurityAuditOutcome.SUCCESS,
                        null
                )
        );

        verifyNoInteractions(auditPort, outbox);
    }

    private void assertEvent(
            SecurityAuditEvent event,
            SecurityAuditEventType eventType,
            SecurityAuditOutcome outcome
    ) {

        assertNotNull(event.id());

        assertEquals(userId, event.userId());

        assertEquals(tenantId, event.tenantId());

        assertEquals(eventType, event.eventType());

        assertEquals(outcome, event.outcome());

        assertEquals(
                context.ipAddress(),
                event.ipAddress()
        );

        assertEquals(
                context.userAgent(),
                event.userAgent()
        );
    }
}
