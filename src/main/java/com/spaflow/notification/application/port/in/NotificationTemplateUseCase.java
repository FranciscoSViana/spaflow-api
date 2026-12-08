package com.spaflow.notification.application.port.in;

import com.spaflow.notification.application.model.NotificationPage;
import com.spaflow.notification.domain.model.NotificationChannel;
import com.spaflow.notification.domain.model.NotificationEventType;
import com.spaflow.notification.domain.model.NotificationTemplate;

import java.util.UUID;

public interface NotificationTemplateUseCase {

    NotificationTemplate createVersion(
            CreateTemplateCommand command
    );

    NotificationTemplate activate(
            UUID tenantId,
            UUID templateId
    );

    NotificationTemplate deactivate(
            UUID tenantId,
            UUID templateId
    );

    NotificationTemplate get(
            UUID tenantId,
            UUID templateId
    );

    NotificationPage<NotificationTemplate> findVersions(
            UUID tenantId,
            NotificationEventType eventType,
            NotificationChannel channel,
            int page,
            int size
    );

    record CreateTemplateCommand(

            UUID tenantId,

            NotificationEventType eventType,

            NotificationChannel channel,

            String subject,

            String body

    ) {

        @Override
        public String toString() {

            return "CreateTemplateCommand["
                    + "tenantId=" + tenantId
                    + ", eventType=" + eventType
                    + ", channel=" + channel
                    + ", content=REDACTED]";
        }
    }
}
