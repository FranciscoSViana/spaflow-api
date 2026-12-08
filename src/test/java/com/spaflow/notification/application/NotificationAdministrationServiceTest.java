package com.spaflow.notification.application;

import com.spaflow.notification.application.port.in.NotificationPreferenceUseCase;
import com.spaflow.notification.application.port.in.NotificationTemplateUseCase;
import com.spaflow.notification.application.port.out.NotificationAdminAuditPort;
import com.spaflow.notification.application.port.out.NotificationAdminAuditPort.AuditEntry;
import com.spaflow.notification.application.service.NotificationAdministrationService;
import com.spaflow.notification.domain.model.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class NotificationAdministrationServiceTest {

    private static final Instant NOW =
            Instant.parse("2026-12-08T15:00:00Z");

    private static final UUID TENANT_ID =
            UUID.randomUUID();

    private static final UUID ACTOR_ID =
            UUID.randomUUID();

    private NotificationPreferenceUseCase preferences;

    private NotificationTemplateUseCase templates;

    private NotificationAdminAuditPort audit;

    private NotificationAdministrationService service;

    @BeforeEach
    void setUp() {

        preferences =
                mock(NotificationPreferenceUseCase.class);

        templates =
                mock(NotificationTemplateUseCase.class);

        audit =
                mock(NotificationAdminAuditPort.class);

        service = new NotificationAdministrationService(
                preferences,
                templates,
                audit
        );
    }

    @Test
    void shouldSavePreferenceAndRecordAudit() {

        var command = preferenceCommand();

        var preference = preference(TENANT_ID);

        when(preferences.save(command))
                .thenReturn(preference);

        var result = service.savePreference(
                ACTOR_ID,
                command
        );

        assertSame(preference, result);

        verify(audit).record(
                new AuditEntry(
                        TENANT_ID,
                        ACTOR_ID,
                        preference.id(),
                        NotificationAdminAction.PREFERENCE_SAVED,
                        preference.eventType(),
                        preference.channel(),
                        preference.version(),
                        preference.enabled()
                )
        );

        verifyNoInteractions(templates);
    }

    @Test
    void shouldPersistPreferenceBeforeAudit() {

        var command = preferenceCommand();

        var preference = preference(TENANT_ID);

        when(preferences.save(command))
                .thenReturn(preference);

        service.savePreference(
                ACTOR_ID,
                command
        );

        var order = inOrder(preferences, audit);

        order.verify(preferences).save(command);

        order.verify(audit).record(any(AuditEntry.class));
    }

    @Test
    void shouldCreateTemplateAndRecordAudit() {

        var command = templateCommand();

        var template = template(TENANT_ID);

        when(templates.createVersion(command))
                .thenReturn(template);

        var result = service.createTemplate(
                ACTOR_ID,
                command
        );

        assertSame(template, result);

        verify(audit).record(
                templateAudit(
                        template,
                        NotificationAdminAction.TEMPLATE_CREATED
                )
        );
    }

    @Test
    void shouldActivateTemplateAndRecordAudit() {

        var template = template(TENANT_ID)
                .activate(NOW.plusSeconds(1));

        when(templates.activate(
                TENANT_ID,
                template.id()
        )).thenReturn(template);

        var result = service.activateTemplate(
                TENANT_ID,
                ACTOR_ID,
                template.id()
        );

        assertTrue(result.active());

        verify(audit).record(
                templateAudit(
                        template,
                        NotificationAdminAction.TEMPLATE_ACTIVATED
                )
        );
    }

    @Test
    void shouldDeactivateTemplateAndRecordAudit() {

        var template = template(TENANT_ID)
                .activate(NOW.plusSeconds(1))
                .deactivate(NOW.plusSeconds(2));

        when(templates.deactivate(
                TENANT_ID,
                template.id()
        )).thenReturn(template);

        var result = service.deactivateTemplate(
                TENANT_ID,
                ACTOR_ID,
                template.id()
        );

        assertFalse(result.active());

        verify(audit).record(
                templateAudit(
                        template,
                        NotificationAdminAction.TEMPLATE_DEACTIVATED
                )
        );
    }

    @Test
    void shouldNotAuditWhenPreferenceSaveFails() {

        var command = preferenceCommand();

        when(preferences.save(command))
                .thenThrow(
                        new IllegalStateException(
                                "Persistence failure"
                        )
                );

        assertThrows(
                IllegalStateException.class,
                () -> service.savePreference(
                        ACTOR_ID,
                        command
                )
        );

        verifyNoInteractions(audit);
    }

    @Test
    void shouldNotAuditWhenTemplateCreationFails() {

        var command = templateCommand();

        when(templates.createVersion(command))
                .thenThrow(
                        new IllegalStateException(
                                "Persistence failure"
                        )
                );

        assertThrows(
                IllegalStateException.class,
                () -> service.createTemplate(
                        ACTOR_ID,
                        command
                )
        );

        verifyNoInteractions(audit);
    }

    @Test
    void shouldNotAuditWhenActivationFails() {

        UUID templateId = UUID.randomUUID();

        when(templates.activate(
                TENANT_ID,
                templateId
        )).thenThrow(
                new IllegalStateException(
                        "Activation failure"
                )
        );

        assertThrows(
                IllegalStateException.class,
                () -> service.activateTemplate(
                        TENANT_ID,
                        ACTOR_ID,
                        templateId
                )
        );

        verifyNoInteractions(audit);
    }

    @Test
    void shouldNotAuditWhenDeactivationFails() {

        UUID templateId = UUID.randomUUID();

        when(templates.deactivate(
                TENANT_ID,
                templateId
        )).thenThrow(
                new IllegalStateException(
                        "Deactivation failure"
                )
        );

        assertThrows(
                IllegalStateException.class,
                () -> service.deactivateTemplate(
                        TENANT_ID,
                        ACTOR_ID,
                        templateId
                )
        );

        verifyNoInteractions(audit);
    }

    @Test
    void shouldPropagatePreferenceAuditFailure() {

        var command = preferenceCommand();

        when(preferences.save(command))
                .thenReturn(preference(TENANT_ID));

        var failure =
                new IllegalStateException(
                        "Audit failure"
                );

        doThrow(failure)
                .when(audit)
                .record(any(AuditEntry.class));

        var exception = assertThrows(
                IllegalStateException.class,
                () -> service.savePreference(
                        ACTOR_ID,
                        command
                )
        );

        assertSame(failure, exception);
    }

    @Test
    void shouldPropagateTemplateAuditFailure() {

        var command = templateCommand();

        when(templates.createVersion(command))
                .thenReturn(template(TENANT_ID));

        var failure =
                new IllegalStateException(
                        "Audit failure"
                );

        doThrow(failure)
                .when(audit)
                .record(any(AuditEntry.class));

        var exception = assertThrows(
                IllegalStateException.class,
                () -> service.createTemplate(
                        ACTOR_ID,
                        command
                )
        );

        assertSame(failure, exception);
    }

    @Test
    void shouldRejectPreferenceFromAnotherTenant() {

        var command = preferenceCommand();

        when(preferences.save(command))
                .thenReturn(
                        preference(UUID.randomUUID())
                );

        assertThrows(
                IllegalStateException.class,
                () -> service.savePreference(
                        ACTOR_ID,
                        command
                )
        );

        verifyNoInteractions(audit);
    }

    @Test
    void shouldRejectTemplateFromAnotherTenant() {

        var command = templateCommand();

        when(templates.createVersion(command))
                .thenReturn(
                        template(UUID.randomUUID())
                );

        assertThrows(
                IllegalStateException.class,
                () -> service.createTemplate(
                        ACTOR_ID,
                        command
                )
        );

        verifyNoInteractions(audit);
    }

    @Test
    void shouldRejectMissingActorBeforeSavingPreference() {

        assertThrows(
                NullPointerException.class,
                () -> service.savePreference(
                        null,
                        preferenceCommand()
                )
        );

        verifyNoInteractions(
                preferences,
                templates,
                audit
        );
    }

    @Test
    void shouldRejectMissingActorBeforeCreatingTemplate() {

        assertThrows(
                NullPointerException.class,
                () -> service.createTemplate(
                        null,
                        templateCommand()
                )
        );

        verifyNoInteractions(
                preferences,
                templates,
                audit
        );
    }

    @Test
    void shouldRejectMissingActorBeforeActivatingTemplate() {

        assertThrows(
                NullPointerException.class,
                () -> service.activateTemplate(
                        TENANT_ID,
                        null,
                        UUID.randomUUID()
                )
        );

        verifyNoInteractions(
                preferences,
                templates,
                audit
        );
    }

    @Test
    void shouldRejectMissingActorBeforeDeactivatingTemplate() {

        assertThrows(
                NullPointerException.class,
                () -> service.deactivateTemplate(
                        TENANT_ID,
                        null,
                        UUID.randomUUID()
                )
        );

        verifyNoInteractions(
                preferences,
                templates,
                audit
        );
    }

    @Test
    void shouldRejectNegativeAuditVersion() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new AuditEntry(
                        TENANT_ID,
                        ACTOR_ID,
                        UUID.randomUUID(),
                        NotificationAdminAction.PREFERENCE_SAVED,
                        NotificationEventType.BOOKING_REMINDER,
                        NotificationChannel.EMAIL,
                        -1,
                        true
                )
        );
    }

    private NotificationPreferenceUseCase.SavePreferenceCommand
    preferenceCommand() {

        return new NotificationPreferenceUseCase.SavePreferenceCommand(
                TENANT_ID,
                NotificationEventType.BOOKING_REMINDER,
                NotificationChannel.EMAIL,
                true,
                1440,
                null
        );
    }

    private NotificationTemplateUseCase.CreateTemplateCommand
    templateCommand() {

        return new NotificationTemplateUseCase.CreateTemplateCommand(
                TENANT_ID,
                NotificationEventType.BOOKING_REMINDER,
                NotificationChannel.EMAIL,
                "Lembrete de agendamento",
                "Seu atendimento está próximo."
        );
    }

    private NotificationPreference preference(
            UUID tenantId
    ) {

        return NotificationPreference.create(
                tenantId,
                NotificationEventType.BOOKING_REMINDER,
                NotificationChannel.EMAIL,
                true,
                1440,
                NOW
        );
    }

    private NotificationTemplate template(
            UUID tenantId
    ) {

        return NotificationTemplate.create(
                tenantId,
                NotificationEventType.BOOKING_REMINDER,
                NotificationChannel.EMAIL,
                1,
                "Lembrete de agendamento",
                "Seu atendimento está próximo.",
                NOW
        );
    }

    private AuditEntry templateAudit(
            NotificationTemplate template,
            NotificationAdminAction action
    ) {

        return new AuditEntry(
                template.tenantId(),
                ACTOR_ID,
                template.id(),
                action,
                template.eventType(),
                template.channel(),
                template.templateVersion(),
                template.active()
        );
    }
}
