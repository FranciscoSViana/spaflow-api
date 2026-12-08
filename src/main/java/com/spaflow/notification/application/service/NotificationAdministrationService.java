package com.spaflow.notification.application.service;

import com.spaflow.notification.application.port.in.NotificationPreferenceUseCase;
import com.spaflow.notification.application.port.in.NotificationTemplateUseCase;
import com.spaflow.notification.application.port.out.NotificationAdminAuditPort;
import com.spaflow.notification.application.port.out.NotificationAdminAuditPort.AuditEntry;
import com.spaflow.notification.domain.model.NotificationAdminAction;
import com.spaflow.notification.domain.model.NotificationPreference;
import com.spaflow.notification.domain.model.NotificationTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;
import java.util.UUID;

@Service
@Transactional(isolation = Isolation.READ_COMMITTED)
public class NotificationAdministrationService {

    private final NotificationPreferenceUseCase preferences;

    private final NotificationTemplateUseCase templates;

    private final NotificationAdminAuditPort audit;

    public NotificationAdministrationService(
            NotificationPreferenceUseCase preferences,
            NotificationTemplateUseCase templates,
            NotificationAdminAuditPort audit
    ) {

        this.preferences =
                Objects.requireNonNull(preferences);

        this.templates =
                Objects.requireNonNull(templates);

        this.audit =
                Objects.requireNonNull(audit);
    }

    public NotificationPreference savePreference(
            UUID actorId,
            NotificationPreferenceUseCase.SavePreferenceCommand command
    ) {

        Objects.requireNonNull(actorId);
        Objects.requireNonNull(command);

        NotificationPreference result =
                preferences.save(command);

        validateTenant(
                command.tenantId(),
                result.tenantId()
        );

        audit.record(
                new AuditEntry(
                        result.tenantId(),
                        actorId,
                        result.id(),
                        NotificationAdminAction.PREFERENCE_SAVED,
                        result.eventType(),
                        result.channel(),
                        result.version(),
                        result.enabled()
                )
        );

        return result;
    }

    public NotificationTemplate createTemplate(
            UUID actorId,
            NotificationTemplateUseCase.CreateTemplateCommand command
    ) {

        Objects.requireNonNull(actorId);
        Objects.requireNonNull(command);

        NotificationTemplate result =
                templates.createVersion(command);

        recordTemplate(
                command.tenantId(),
                actorId,
                result,
                NotificationAdminAction.TEMPLATE_CREATED
        );

        return result;
    }

    public NotificationTemplate activateTemplate(
            UUID tenantId,
            UUID actorId,
            UUID templateId
    ) {

        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(actorId);
        Objects.requireNonNull(templateId);

        NotificationTemplate result =
                templates.activate(
                        tenantId,
                        templateId
                );

        recordTemplate(
                tenantId,
                actorId,
                result,
                NotificationAdminAction.TEMPLATE_ACTIVATED
        );

        return result;
    }

    public NotificationTemplate deactivateTemplate(
            UUID tenantId,
            UUID actorId,
            UUID templateId
    ) {

        Objects.requireNonNull(tenantId);
        Objects.requireNonNull(actorId);
        Objects.requireNonNull(templateId);

        NotificationTemplate result =
                templates.deactivate(
                        tenantId,
                        templateId
                );

        recordTemplate(
                tenantId,
                actorId,
                result,
                NotificationAdminAction.TEMPLATE_DEACTIVATED
        );

        return result;
    }

    private void recordTemplate(
            UUID tenantId,
            UUID actorId,
            NotificationTemplate template,
            NotificationAdminAction action
    ) {

        validateTenant(
                tenantId,
                template.tenantId()
        );

        audit.record(
                new AuditEntry(
                        template.tenantId(),
                        actorId,
                        template.id(),
                        action,
                        template.eventType(),
                        template.channel(),
                        template.templateVersion(),
                        template.active()
                )
        );
    }

    private void validateTenant(
            UUID expectedTenantId,
            UUID actualTenantId
    ) {

        if (!Objects.equals(
                expectedTenantId,
                actualTenantId
        )) {

            throw new IllegalStateException(
                    "Notification tenant mismatch"
            );
        }
    }
}
