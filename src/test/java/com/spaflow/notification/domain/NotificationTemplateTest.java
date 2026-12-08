package com.spaflow.notification.domain;

import com.spaflow.notification.domain.exception.NotificationDomainException;
import com.spaflow.notification.domain.model.NotificationChannel;
import com.spaflow.notification.domain.model.NotificationEventType;
import com.spaflow.notification.domain.model.NotificationTemplate;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class NotificationTemplateTest {

    private static final Instant NOW = Instant.parse("2026-12-07T15:00:00Z");

    private final UUID tenantId = UUID.randomUUID();

    @Test
    void shouldCreateInactiveTemplate() {

        var template = createEmailTemplate();

        assertThat(template.active()).isFalse();

        assertThat(template.templateVersion())
                .isEqualTo(1);
    }

    @Test
    void shouldRequireEmailSubject() {

        assertThatThrownBy(() ->
                createTemplate(
                        NotificationChannel.EMAIL,
                        null,
                        "Mensagem"
                )
        ).isInstanceOf(NotificationDomainException.class);
    }

    @Test
    void shouldRejectSmsSubject() {

        assertThatThrownBy(() ->
                createTemplate(
                        NotificationChannel.SMS,
                        "Assunto",
                        "Mensagem"
                )
        ).isInstanceOf(NotificationDomainException.class);
    }

    @Test
    void shouldCreateSmsTemplateWithoutSubject() {

        var template = createTemplate(
                NotificationChannel.SMS,
                null,
                "Agendamento confirmado"
        );

        assertThat(template.subject()).isNull();
    }

    @Test
    void shouldRejectHeaderInjection() {

        assertThatThrownBy(() ->
                createTemplate(
                        NotificationChannel.EMAIL,
                        "Assunto\r\nBcc: test@example.com",
                        "Mensagem"
                )
        ).isInstanceOf(NotificationDomainException.class);
    }

    @Test
    void shouldRejectEmptyBody() {

        assertThatThrownBy(() ->
                createTemplate(
                        NotificationChannel.EMAIL,
                        "Assunto",
                        " "
                )
        ).isInstanceOf(NotificationDomainException.class);
    }

    @Test
    void shouldCreateNewVersionWithNewId() {

        var original = createEmailTemplate();

        var updated = original.nextVersion(
                "Novo assunto",
                "Novo conteúdo",
                NOW.plusSeconds(1)
        );

        assertThat(updated.id())
                .isNotEqualTo(original.id());

        assertThat(updated.templateVersion())
                .isEqualTo(2);

        assertThat(updated.tenantId())
                .isEqualTo(original.tenantId());

        assertThat(updated.active()).isFalse();

        assertThat(original.body())
                .isEqualTo("Conteúdo original");
    }

    @Test
    void shouldActivateTemplate() {

        var template = createEmailTemplate();

        var activated = template.activate(
                NOW.plusSeconds(1)
        );

        assertThat(activated.active()).isTrue();

        assertThat(activated.id())
                .isEqualTo(template.id());
    }

    @Test
    void shouldDeactivateTemplate() {

        var template = createEmailTemplate()
                .activate(NOW.plusSeconds(1));

        var deactivated = template.deactivate(
                NOW.plusSeconds(2)
        );

        assertThat(deactivated.active()).isFalse();
    }

    @Test
    void shouldNotExposeTemplateContentInToString() {

        var template = createEmailTemplate();

        assertThat(template.toString())
                .doesNotContain(
                        template.subject(),
                        template.body()
                );
    }

    private NotificationTemplate createEmailTemplate() {

        return createTemplate(
                NotificationChannel.EMAIL,
                "Assunto original",
                "Conteúdo original"
        );
    }

    private NotificationTemplate createTemplate(
            NotificationChannel channel,
            String subject,
            String body
    ) {

        return NotificationTemplate.create(
                tenantId,
                NotificationEventType.BOOKING_CONFIRMED,
                channel,
                1,
                subject,
                body,
                NOW
        );
    }
}
