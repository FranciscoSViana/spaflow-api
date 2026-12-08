package com.spaflow.notification.integration;

import com.spaflow.notification.application.port.in.NotificationPreferenceUseCase;
import com.spaflow.notification.application.port.in.NotificationTemplateUseCase;
import com.spaflow.notification.application.service.NotificationAdministrationService;
import com.spaflow.notification.support.NotificationSecurityIntegrationTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request
        .SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request
        .MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class NotificationAdminAuditIntegrationTest
        extends NotificationSecurityIntegrationTestSupport {

    @Autowired
    private NotificationAdministrationService administration;

    @Test
    void shouldRecordPreferenceCreationWithAuthenticatedActor()
            throws Exception {

        String response = mvc.perform(
                        put(PREFERENCES_URL)
                                .with(managerAIdentity())
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(preferenceRequest(true))
                )
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();

        UUID preferenceId = UUID.fromString(
                mapper.readTree(response)
                        .get("id")
                        .stringValue()
        );

        Map<String, Object> audit = findAudit(
                tenantA.tenantId(),
                preferenceId,
                "PREFERENCE_SAVED"
        );

        assertThat(audit.get("tenant_id"))
                .isEqualTo(tenantA.tenantId());

        assertThat(audit.get("actor_id"))
                .isEqualTo(managerA);

        assertThat(audit.get("resource_id"))
                .isEqualTo(preferenceId);

        assertThat(audit.get("event_type"))
                .isEqualTo("BOOKING_CONFIRMED");

        assertThat(audit.get("channel"))
                .isEqualTo("EMAIL");

        assertThat(audit.get("enabled"))
                .isEqualTo(true);

        assertThat(audit.get("occurred_at"))
                .isNotNull();
    }

    @Test
    void shouldRecordPreferenceUpdateWithNewVersion()
            throws Exception {

        var initial = administration.savePreference(
                managerA,
                preferenceCommand(true, null)
        );

        String body = """
                {
                    "eventType": "BOOKING_CONFIRMED",
                    "channel": "EMAIL",
                    "enabled": false,
                    "expectedVersion": %d
                }
                """.formatted(initial.version());

        mvc.perform(
                        put(PREFERENCES_URL)
                                .with(managerAIdentity())
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body)
                )
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.enabled")
                                .value(false)
                )
                .andExpect(
                        jsonPath("$.version")
                                .value(initial.version() + 1)
                );

        Map<String, Object> audit = findAudit(
                tenantA.tenantId(),
                initial.id(),
                "PREFERENCE_SAVED"
        );

        assertThat(
                ((Number) audit.get("resource_version"))
                        .longValue()
        ).isEqualTo(initial.version() + 1);

        assertThat(audit.get("enabled"))
                .isEqualTo(false);

        assertThat(
                countAuditEntries(
                        tenantA.tenantId()
                )
        ).isEqualTo(2);
    }

    @Test
    void shouldNotRecordAuditForVersionConflict()
            throws Exception {

        var initial = administration.savePreference(
                managerA,
                preferenceCommand(true, null)
        );

        String body = """
                {
                    "eventType": "BOOKING_CONFIRMED",
                    "channel": "EMAIL",
                    "enabled": false,
                    "expectedVersion": %d
                }
                """.formatted(initial.version() + 10);

        mvc.perform(
                put(PREFERENCES_URL)
                        .with(managerAIdentity())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body)
        ).andExpect(
                status().isConflict()
        );

        assertThat(
                preferences.get(
                        tenantA.tenantId(),
                        initial.id()
                ).enabled()
        ).isTrue();

        assertThat(
                countAuditEntries(
                        tenantA.tenantId()
                )
        ).isEqualTo(1);
    }

    @Test
    void shouldRecordTemplateCreationWithAuthenticatedActor()
            throws Exception {

        String response = mvc.perform(
                        post(TEMPLATES_URL)
                                .with(managerAIdentity())
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(templateRequest())
                )
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();

        UUID templateId = UUID.fromString(
                mapper.readTree(response)
                        .get("id")
                        .stringValue()
        );

        Map<String, Object> audit = findAudit(
                tenantA.tenantId(),
                templateId,
                "TEMPLATE_CREATED"
        );

        assertThat(audit.get("actor_id"))
                .isEqualTo(managerA);

        assertThat(audit.get("resource_id"))
                .isEqualTo(templateId);

        assertThat(audit.get("enabled"))
                .isEqualTo(false);

        assertThat(
                ((Number) audit.get("resource_version"))
                        .longValue()
        ).isEqualTo(1L);
    }

    @Test
    void shouldRecordTemplateActivation()
            throws Exception {

        var template = administration.createTemplate(
                managerA,
                templateCommand()
        );

        mvc.perform(
                        patch(
                                TEMPLATES_URL + "/{id}/activate",
                                template.id()
                        )
                                .with(managerAIdentity())
                                .with(csrf())
                )
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.active")
                                .value(true)
                );

        Map<String, Object> audit = findAudit(
                tenantA.tenantId(),
                template.id(),
                "TEMPLATE_ACTIVATED"
        );

        assertThat(audit.get("actor_id"))
                .isEqualTo(managerA);

        assertThat(audit.get("enabled"))
                .isEqualTo(true);

        assertThat(
                countAuditEntries(
                        tenantA.tenantId()
                )
        ).isEqualTo(2);
    }

    @Test
    void shouldRecordTemplateDeactivation()
            throws Exception {

        var template = administration.createTemplate(
                managerA,
                templateCommand()
        );

        administration.activateTemplate(
                tenantA.tenantId(),
                managerA,
                template.id()
        );

        mvc.perform(
                        patch(
                                TEMPLATES_URL + "/{id}/deactivate",
                                template.id()
                        )
                                .with(managerAIdentity())
                                .with(csrf())
                )
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.active")
                                .value(false)
                );

        Map<String, Object> audit = findAudit(
                tenantA.tenantId(),
                template.id(),
                "TEMPLATE_DEACTIVATED"
        );

        assertThat(audit.get("actor_id"))
                .isEqualTo(managerA);

        assertThat(audit.get("enabled"))
                .isEqualTo(false);

        assertThat(
                countAuditEntries(
                        tenantA.tenantId()
                )
        ).isEqualTo(3);
    }

    @Test
    void shouldNotRecordAuditForUnauthorizedMutation()
            throws Exception {

        mvc.perform(
                put(PREFERENCES_URL)
                        .with(readerAIdentity())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(preferenceRequest(true))
        ).andExpect(
                status().isForbidden()
        );

        assertThat(
                countAuditEntries(
                        tenantA.tenantId()
                )
        ).isZero();
    }

    @Test
    void shouldNotRecordAuditForCrossTenantMutation()
            throws Exception {

        var template = administration.createTemplate(
                managerA,
                templateCommand()
        );

        mvc.perform(
                patch(
                        TEMPLATES_URL + "/{id}/activate",
                        template.id()
                )
                        .with(managerBIdentity())
                        .with(csrf())
        ).andExpect(
                status().isNotFound()
        );

        assertThat(
                countAuditEntries(
                        tenantA.tenantId()
                )
        ).isEqualTo(1);

        assertThat(
                countAuditEntries(
                        tenantB.tenantId()
                )
        ).isZero();
    }

    @Test
    void shouldRollbackPreferenceAndAuditTogether() {

        transactions.executeWithoutResult(status -> {

            administration.savePreference(
                    managerA,
                    preferenceCommand(true, null)
            );

            assertThat(
                    countAuditEntries(
                            tenantA.tenantId()
                    )
            ).isEqualTo(1);

            assertThat(
                    preferences.findAll(
                            tenantA.tenantId()
                    )
            ).hasSize(1);

            status.setRollbackOnly();
        });

        assertThat(
                preferences.findAll(
                        tenantA.tenantId()
                )
        ).isEmpty();

        assertThat(
                countAuditEntries(
                        tenantA.tenantId()
                )
        ).isZero();
    }

    @Test
    void shouldRollbackTemplateAndAuditTogether() {

        transactions.executeWithoutResult(status -> {

            administration.createTemplate(
                    managerA,
                    templateCommand()
            );

            assertThat(
                    countTemplates(
                            tenantA.tenantId()
                    )
            ).isEqualTo(1);

            assertThat(
                    countAuditEntries(
                            tenantA.tenantId()
                    )
            ).isEqualTo(1);

            status.setRollbackOnly();
        });

        assertThat(
                countTemplates(
                        tenantA.tenantId()
                )
        ).isZero();

        assertThat(
                countAuditEntries(
                        tenantA.tenantId()
                )
        ).isZero();
    }

    @Test
    void shouldRollbackPreferenceWhenAuditPersistenceFails() {

        String constraint = installAuditFailureConstraint(
                tenantA.tenantId()
        );

        try {

            assertThatThrownBy(() ->
                    administration.savePreference(
                            managerA,
                            preferenceCommand(true, null)
                    )
            ).isInstanceOf(
                    RuntimeException.class
            );

            assertThat(
                    preferences.findAll(
                            tenantA.tenantId()
                    )
            ).isEmpty();

            assertThat(
                    countAuditEntries(
                            tenantA.tenantId()
                    )
            ).isZero();

        } finally {

            removeAuditFailureConstraint(
                    constraint
            );
        }
    }

    @Test
    void shouldRollbackTemplateWhenAuditPersistenceFails() {

        String constraint = installAuditFailureConstraint(
                tenantA.tenantId()
        );

        try {

            assertThatThrownBy(() ->
                    administration.createTemplate(
                            managerA,
                            templateCommand()
                    )
            ).isInstanceOf(
                    RuntimeException.class
            );

            assertThat(
                    countTemplates(
                            tenantA.tenantId()
                    )
            ).isZero();

            assertThat(
                    countAuditEntries(
                            tenantA.tenantId()
                    )
            ).isZero();

        } finally {

            removeAuditFailureConstraint(
                    constraint
            );
        }
    }

    @Test
    void shouldRollbackActivationWhenAuditPersistenceFails() {

        var template = administration.createTemplate(
                managerA,
                templateCommand()
        );

        String constraint = installAuditFailureConstraint(
                tenantA.tenantId()
        );

        try {

            assertThatThrownBy(() ->
                    administration.activateTemplate(
                            tenantA.tenantId(),
                            managerA,
                            template.id()
                    )
            ).isInstanceOf(
                    RuntimeException.class
            );

            assertThat(
                    templates.get(
                            tenantA.tenantId(),
                            template.id()
                    ).active()
            ).isFalse();

            assertThat(
                    countAuditEntries(
                            tenantA.tenantId()
                    )
            ).isEqualTo(1);

        } finally {

            removeAuditFailureConstraint(
                    constraint
            );
        }
    }

    @Test
    void shouldRollbackDeactivationWhenAuditPersistenceFails() {

        var template = administration.createTemplate(
                managerA,
                templateCommand()
        );

        administration.activateTemplate(
                tenantA.tenantId(),
                managerA,
                template.id()
        );

        String constraint = installAuditFailureConstraint(
                tenantA.tenantId()
        );

        try {

            assertThatThrownBy(() ->
                    administration.deactivateTemplate(
                            tenantA.tenantId(),
                            managerA,
                            template.id()
                    )
            ).isInstanceOf(
                    RuntimeException.class
            );

            assertThat(
                    templates.get(
                            tenantA.tenantId(),
                            template.id()
                    ).active()
            ).isTrue();

            assertThat(
                    countAuditEntries(
                            tenantA.tenantId()
                    )
            ).isEqualTo(2);

        } finally {

            removeAuditFailureConstraint(
                    constraint
            );
        }
    }

    private NotificationPreferenceUseCase.SavePreferenceCommand
    preferenceCommand(
            boolean enabled,
            Long expectedVersion
    ) {

        return new NotificationPreferenceUseCase
                .SavePreferenceCommand(
                tenantA.tenantId(),
                CONFIRMED,
                EMAIL,
                enabled,
                null,
                expectedVersion
        );
    }

    private NotificationTemplateUseCase.CreateTemplateCommand
    templateCommand() {

        return new NotificationTemplateUseCase
                .CreateTemplateCommand(
                tenantA.tenantId(),
                CONFIRMED,
                EMAIL,
                "Agendamento confirmado",
                "Olá, {{customerName}}!"
        );
    }

    private Map<String, Object> findAudit(
            UUID tenantId,
            UUID resourceId,
            String action
    ) {

        return jdbc.queryForMap(
                """
                        SELECT
                            tenant_id,
                            actor_id,
                            resource_id,
                            action,
                            event_type,
                            channel,
                            resource_version,
                            enabled,
                            occurred_at
                        FROM notification_admin_audit
                        WHERE tenant_id = ?
                          AND resource_id = ?
                          AND action = ?
                        ORDER BY
                            resource_version DESC,
                            occurred_at DESC
                        LIMIT 1
                        """,
                tenantId,
                resourceId,
                action
        );
    }

    private long countTemplates(
            UUID tenantId
    ) {

        Long count = jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                        FROM notification_templates
                        WHERE tenant_id = ?
                        """,
                Long.class,
                tenantId
        );

        return count == null ? 0L : count;
    }

    private String installAuditFailureConstraint(
            UUID tenantId
    ) {

        String constraintName =
                "test_audit_failure_"
                        + UUID.randomUUID()
                        .toString()
                        .replace("-", "");

        jdbc.execute(
                """
                        ALTER TABLE notification_admin_audit
                        ADD CONSTRAINT %s
                        CHECK (
                            tenant_id <> '%s'::uuid
                        )
                        NOT VALID
                        """.formatted(
                        constraintName,
                        tenantId
                )
        );

        return constraintName;
    }

    private void removeAuditFailureConstraint(
            String constraintName
    ) {

        jdbc.execute(
                """
                        ALTER TABLE notification_admin_audit
                        DROP CONSTRAINT IF EXISTS %s
                        """.formatted(
                        constraintName
                )
        );
    }
}
