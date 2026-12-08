package com.spaflow.notification.application;

import com.spaflow.notification.application.port.in.NotificationTemplateUseCase.CreateTemplateCommand;
import com.spaflow.notification.application.port.out.NotificationTemplateLockPort;
import com.spaflow.notification.application.port.out.NotificationTemplateRepositoryPort;
import com.spaflow.notification.application.usecase.NotificationTemplateApplicationService;
import com.spaflow.notification.domain.exception.NotificationDomainException;
import com.spaflow.notification.domain.model.NotificationChannel;
import com.spaflow.notification.domain.model.NotificationEventType;
import com.spaflow.notification.domain.model.NotificationTemplate;
import com.spaflow.shared.application.port.out.DatabaseTimePort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class NotificationTemplateApplicationServiceTest {

    private static final UUID TENANT_ID =
            UUID.randomUUID();

    private static final UUID OTHER_TENANT_ID =
            UUID.randomUUID();

    private static final Instant NOW =
            Instant.parse("2026-12-08T15:00:00Z");

    private static final NotificationEventType EVENT =
            NotificationEventType.BOOKING_REMINDER;

    private static final NotificationChannel CHANNEL =
            NotificationChannel.EMAIL;

    private static final String SUBJECT =
            "Lembrete de atendimento";

    private static final String BODY =
            "Olá, {{customerName}}! Seu atendimento será em {{bookingDate}}.";

    private NotificationTemplateRepositoryPort repository;

    private NotificationTemplateLockPort lock;

    private DatabaseTimePort databaseTime;

    private NotificationTemplateApplicationService service;

    @BeforeEach
    void setUp() {

        repository =
                mock(NotificationTemplateRepositoryPort.class);

        lock =
                mock(NotificationTemplateLockPort.class);

        databaseTime =
                mock(DatabaseTimePort.class);

        when(databaseTime.now())
                .thenReturn(NOW);

        service =
                new NotificationTemplateApplicationService(
                        repository,
                        lock,
                        databaseTime
                );
    }

    @Test
    void shouldCreateFirstVersionInactive() {

        when(repository.findLatest(
                TENANT_ID,
                EVENT,
                CHANNEL
        )).thenReturn(Optional.empty());

        var result = service.createVersion(command());

        assertEquals(TENANT_ID, result.tenantId());
        assertEquals(1, result.templateVersion());
        assertFalse(result.active());

        verify(repository).insert(result);
    }

    @Test
    void shouldCreateNextVersion() {

        var previous = template(1, true);

        when(repository.findLatest(
                TENANT_ID,
                EVENT,
                CHANNEL
        )).thenReturn(Optional.of(previous));

        var result = service.createVersion(command());

        assertEquals(2, result.templateVersion());
        assertFalse(result.active());
        assertNotEquals(previous.id(), result.id());

        verify(repository).insert(result);
    }

    @Test
    void shouldAcquireLockBeforeCreatingVersion() {

        when(repository.findLatest(
                TENANT_ID,
                EVENT,
                CHANNEL
        )).thenReturn(Optional.empty());

        var result = service.createVersion(command());

        var order = inOrder(lock, repository);

        order.verify(lock).lock(
                TENANT_ID,
                EVENT,
                CHANNEL
        );

        order.verify(repository).findLatest(
                TENANT_ID,
                EVENT,
                CHANNEL
        );

        order.verify(repository).insert(result);
    }

    @Test
    void shouldRejectUnknownTemplateVariable() {

        var invalid = new CreateTemplateCommand(
                TENANT_ID,
                EVENT,
                CHANNEL,
                SUBJECT,
                "Olá, {{unknownVariable}}"
        );

        assertThrows(
                NotificationDomainException.class,
                () -> service.createVersion(invalid)
        );

        verifyNoInteractions(
                repository,
                lock
        );
    }

    @Test
    void shouldActivateTemplate() {

        var current = template(1, false);

        registerTemplate(current);

        when(repository.findActive(
                TENANT_ID,
                EVENT,
                CHANNEL
        )).thenReturn(Optional.empty());

        when(repository.updateActiveStatus(any()))
                .thenReturn(true);

        var result = service.activate(
                TENANT_ID,
                current.id()
        );

        assertTrue(result.active());

        verify(repository)
                .updateActiveStatus(result);
    }

    @Test
    void shouldDeactivatePreviousVersionBeforeActivatingNext() {

        var previous = template(1, true);

        var current = template(2, false);

        registerTemplate(current);

        when(repository.findActive(
                TENANT_ID,
                EVENT,
                CHANNEL
        )).thenReturn(Optional.of(previous));

        when(repository.updateActiveStatus(any()))
                .thenReturn(true);

        var result = service.activate(
                TENANT_ID,
                current.id()
        );

        assertTrue(result.active());

        var order = inOrder(repository);

        order.verify(repository).updateActiveStatus(
                previous.deactivate(NOW)
        );

        order.verify(repository).updateActiveStatus(
                result
        );
    }

    @Test
    void shouldNotUpdateAlreadyActiveTemplate() {

        var current = template(1, true);

        registerTemplate(current);

        var result = service.activate(
                TENANT_ID,
                current.id()
        );

        assertEquals(current, result);

        verify(repository, never())
                .updateActiveStatus(any());
    }

    @Test
    void shouldDeactivateActiveTemplate() {

        var current = template(1, true);

        registerTemplate(current);

        when(repository.updateActiveStatus(any()))
                .thenReturn(true);

        var result = service.deactivate(
                TENANT_ID,
                current.id()
        );

        assertFalse(result.active());

        verify(repository)
                .updateActiveStatus(result);
    }

    @Test
    void shouldNotUpdateAlreadyInactiveTemplate() {

        var current = template(1, false);

        registerTemplate(current);

        var result = service.deactivate(
                TENANT_ID,
                current.id()
        );

        assertEquals(current, result);

        verify(repository, never())
                .updateActiveStatus(any());
    }

    @Test
    void shouldRejectConcurrentTemplateModification() {

        var current = template(1, true);

        registerTemplate(current);

        when(repository.updateActiveStatus(any()))
                .thenReturn(false);

        assertThrows(
                NotificationDomainException.class,
                () -> service.deactivate(
                        TENANT_ID,
                        current.id()
                )
        );
    }

    @Test
    void shouldRejectTemplateFromAnotherTenant() {

        var current = template(1, true);

        when(repository.findById(
                OTHER_TENANT_ID,
                current.id()
        )).thenReturn(Optional.empty());

        assertThrows(
                NotificationDomainException.class,
                () -> service.get(
                        OTHER_TENANT_ID,
                        current.id()
                )
        );

        verifyNoInteractions(lock);
    }

    @Test
    void shouldRejectActivationFromAnotherTenant() {

        var current = template(1, false);

        when(repository.findById(
                OTHER_TENANT_ID,
                current.id()
        )).thenReturn(Optional.empty());

        assertThrows(
                NotificationDomainException.class,
                () -> service.activate(
                        OTHER_TENANT_ID,
                        current.id()
                )
        );

        verifyNoInteractions(lock);

        verify(repository, never())
                .updateActiveStatus(any());
    }

    @Test
    void shouldReturnTemplateFromCurrentTenant() {

        var current = template(1, true);

        registerTemplate(current);

        assertEquals(
                current,
                service.get(
                        TENANT_ID,
                        current.id()
                )
        );
    }

    @Test
    void shouldReturnPageWithNextVersionPage() {

        var third = template(3, true);

        var second = template(2, false);

        var first = template(1, false);

        when(repository.findVersions(
                TENANT_ID,
                EVENT,
                CHANNEL,
                3,
                0L
        )).thenReturn(
                List.of(third, second, first)
        );

        var result = service.findVersions(
                TENANT_ID,
                EVENT,
                CHANNEL,
                0,
                2
        );

        assertEquals(
                List.of(third, second),
                result.content()
        );

        assertTrue(result.hasNext());
    }

    @Test
    void shouldReturnFullLastPageWithoutContinuation() {

        var second = template(2, false);

        var first = template(1, false);

        when(repository.findVersions(
                TENANT_ID,
                EVENT,
                CHANNEL,
                3,
                2L
        )).thenReturn(
                List.of(second, first)
        );

        var result = service.findVersions(
                TENANT_ID,
                EVENT,
                CHANNEL,
                1,
                2
        );

        assertEquals(2, result.content().size());

        assertFalse(result.hasNext());
    }

    @Test
    void shouldRejectInvalidPagination() {

        assertThrows(
                IllegalArgumentException.class,
                () -> service.findVersions(
                        TENANT_ID,
                        EVENT,
                        CHANNEL,
                        -1,
                        20
                )
        );

        verifyNoInteractions(repository);
    }

    @Test
    void shouldPropagatePersistenceFailure() {

        when(repository.findLatest(
                TENANT_ID,
                EVENT,
                CHANNEL
        )).thenReturn(Optional.empty());

        doThrow(
                new IllegalStateException(
                        "Persistence failure"
                )
        ).when(repository).insert(any());

        assertThrows(
                IllegalStateException.class,
                () -> service.createVersion(command())
        );
    }

    private CreateTemplateCommand command() {

        return new CreateTemplateCommand(
                TENANT_ID,
                EVENT,
                CHANNEL,
                SUBJECT,
                BODY
        );
    }

    private NotificationTemplate template(
            int version,
            boolean active
    ) {

        Instant createdAt =
                NOW.minusSeconds(120);

        var result = NotificationTemplate.create(
                TENANT_ID,
                EVENT,
                CHANNEL,
                version,
                SUBJECT,
                BODY,
                createdAt
        );

        return active
                ? result.activate(NOW.minusSeconds(60))
                : result;
    }

    private void registerTemplate(
            NotificationTemplate template
    ) {

        when(repository.findById(
                template.tenantId(),
                template.id()
        )).thenReturn(Optional.of(template));
    }
}
