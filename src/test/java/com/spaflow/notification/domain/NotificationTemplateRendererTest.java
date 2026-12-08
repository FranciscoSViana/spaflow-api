package com.spaflow.notification.domain;

import com.spaflow.notification.domain.exception.NotificationDomainException;
import com.spaflow.notification.domain.model.NotificationChannel;
import com.spaflow.notification.domain.model.NotificationEventType;
import com.spaflow.notification.domain.model.NotificationTemplate;
import com.spaflow.notification.domain.service.NotificationTemplateRenderer;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class NotificationTemplateRendererTest {

    private final NotificationTemplateRenderer renderer = new NotificationTemplateRenderer();

    @Test
    void shouldRenderSubjectAndBody() {

        var template = template(
                "Olá, {{customerName}}",
                "Seu serviço: {{serviceName}}"
        );

        var message = renderer.render(
                template,
                "cliente@example.com",
                Map.of(
                        "customerName", "Maria",
                        "serviceName", "Massagem Relaxante"
                )
        );

        assertEquals(
                "Olá, Maria",
                message.subject()
        );

        assertEquals(
                "Seu serviço: Massagem Relaxante",
                message.body()
        );
    }

    @Test
    void shouldRejectUnsupportedVariable() {

        assertThrows(
                NotificationDomainException.class,
                () -> renderer.validate(
                        NotificationEventType.BOOKING_CONFIRMED,
                        "Confirmação",
                        "{{password}}"
                )
        );
    }

    @Test
    void shouldRejectVariableFromDifferentEvent() {

        assertThrows(
                NotificationDomainException.class,
                () -> renderer.validate(
                        NotificationEventType.BOOKING_CONFIRMED,
                        "Confirmação",
                        "{{paymentAmount}}"
                )
        );
    }

    @Test
    void shouldRejectMalformedPlaceholder() {

        assertThrows(
                NotificationDomainException.class,
                () -> renderer.validate(
                        NotificationEventType.BOOKING_CONFIRMED,
                        "Confirmação",
                        "{{customerName"
                )
        );
    }

    @Test
    void shouldRejectMissingVariable() {

        var template = template(
                "Confirmação",
                "Olá, {{customerName}}"
        );

        assertThrows(
                NotificationDomainException.class,
                () -> renderer.render(
                        template,
                        "cliente@example.com",
                        Map.of()
                )
        );
    }

    @Test
    void shouldNotInterpretReplacementAsPlaceholder() {

        var template = template(
                "Confirmação",
                "{{customerName}}"
        );

        var message = renderer.render(
                template,
                "cliente@example.com",
                Map.of(
                        "customerName", "{{tenantName}}",
                        "tenantName", "Spa da Lu"
                )
        );

        assertEquals(
                "{{tenantName}}",
                message.body()
        );
    }

    @Test
    void shouldPreserveSpecialCharacters() {

        var template = template(
                "Confirmação",
                "{{customerName}}"
        );

        var message = renderer.render(
                template,
                "cliente@example.com",
                Map.of(
                        "customerName", "Maria $1 \\ Silva"
                )
        );

        assertEquals(
                "Maria $1 \\ Silva",
                message.body()
        );
    }

    @Test
    void shouldRejectSubjectHeaderInjection() {

        var template = template(
                "{{customerName}}",
                "Agendamento confirmado"
        );

        assertThrows(
                NotificationDomainException.class,
                () -> renderer.render(
                        template,
                        "cliente@example.com",
                        Map.of(
                                "customerName",
                                "Maria\r\nBcc: outro@example.com"
                        )
                )
        );
    }

    @Test
    void shouldRejectRenderedSubjectAboveLimit() {

        var template = template(
                "{{customerName}}",
                "Agendamento confirmado"
        );

        assertThrows(
                NotificationDomainException.class,
                () -> renderer.render(
                        template,
                        "cliente@example.com",
                        Map.of(
                                "customerName",
                                "a".repeat(201)
                        )
                )
        );
    }

    @Test
    void shouldRejectRenderedBodyAboveLimit() {

        var template = template(
                "Confirmação",
                "{{customerName}}{{customerName}}"
        );

        assertThrows(
                NotificationDomainException.class,
                () -> renderer.render(
                        template,
                        "cliente@example.com",
                        Map.of(
                                "customerName",
                                "a".repeat(6000)
                        )
                )
        );
    }

    @Test
    void shouldRenderSmsWithoutSubject() {

        var template = NotificationTemplate.create(
                UUID.randomUUID(),
                NotificationEventType.BOOKING_REMINDER,
                NotificationChannel.SMS,
                1,
                null,
                "Olá, {{customerName}}",
                Instant.now()
        );

        var message = renderer.render(
                template,
                "+5511999999999",
                Map.of("customerName", "Maria")
        );

        assertNull(message.subject());

        assertEquals(
                "Olá, Maria",
                message.body()
        );
    }

    @Test
    void shouldRenderTemplateWithoutVariables() {

        var template = template(
                "Confirmação",
                "Agendamento confirmado."
        );

        var message = renderer.render(
                template,
                "cliente@example.com",
                Map.of()
        );

        assertEquals(
                "Agendamento confirmado.",
                message.body()
        );
    }

    private NotificationTemplate template(
            String subject,
            String body
    ) {

        return NotificationTemplate.create(
                UUID.randomUUID(),
                NotificationEventType.BOOKING_CONFIRMED,
                NotificationChannel.EMAIL,
                1,
                subject,
                body,
                Instant.now()
        );
    }
}
