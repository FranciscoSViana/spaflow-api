package com.spaflow.notification.integration;

import com.spaflow.notification.application.port.in.NotificationEnqueueUseCase;
import com.spaflow.notification.support.NotificationSecurityIntegrationTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class NotificationHttpIntegrationTest extends NotificationSecurityIntegrationTestSupport {

    @Test
    void shouldRejectAnonymousPreferenceAccess() throws Exception {

        mvc.perform(
                get(PREFERENCES_URL)
        ).andExpect(
                status().isUnauthorized()
        );
    }

    @Test
    void shouldRejectAnonymousTemplateAccess()
            throws Exception {

        mvc.perform(
                get(TEMPLATES_URL)
                        .param(
                                "eventType",
                                "BOOKING_CONFIRMED"
                        )
                        .param("channel", "EMAIL")
        ).andExpect(
                status().isUnauthorized()
        );
    }

    @Test
    void shouldRejectAnonymousOutboxAccess()
            throws Exception {

        mvc.perform(
                get(BASE_URL)
        ).andExpect(
                status().isUnauthorized()
        );
    }

    @Test
    void shouldRejectPreferenceReadWithoutPermission()
            throws Exception {

        mvc.perform(
                get(PREFERENCES_URL)
                        .with(restrictedIdentity())
        ).andExpect(
                status().isForbidden()
        );
    }

    @Test
    void shouldRejectTemplateReadWithoutPermission()
            throws Exception {

        mvc.perform(
                get(TEMPLATES_URL)
                        .with(restrictedIdentity())
                        .param(
                                "eventType",
                                "BOOKING_CONFIRMED"
                        )
                        .param("channel", "EMAIL")
        ).andExpect(
                status().isForbidden()
        );
    }

    @Test
    void shouldRejectOutboxReadWithoutPermission()
            throws Exception {

        mvc.perform(
                get(BASE_URL)
                        .with(restrictedIdentity())
        ).andExpect(
                status().isForbidden()
        );
    }

    @Test
    void shouldAllowPreferenceReadForAuthorizedReader()
            throws Exception {

        var preference = configurePreference(
                tenantA.tenantId(),
                CONFIRMED,
                EMAIL,
                true
        );

        mvc.perform(
                        get(PREFERENCES_URL + "/{id}",
                                preference.id())
                                .with(readerAIdentity())
                )
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.id")
                                .value(
                                        preference.id().toString()
                                )
                )
                .andExpect(
                        jsonPath("$.enabled")
                                .value(true)
                )
                .andExpect(
                        header().string(
                                "Cache-Control",
                                containsString("no-store")
                        )
                );
    }

    @Test
    void shouldAllowManagerToCreatePreference()
            throws Exception {

        mvc.perform(
                        put(PREFERENCES_URL)
                                .with(managerAIdentity())
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(preferenceRequest(true))
                )
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.eventType")
                                .value("BOOKING_CONFIRMED")
                )
                .andExpect(
                        jsonPath("$.channel")
                                .value("EMAIL")
                )
                .andExpect(
                        jsonPath("$.enabled")
                                .value(true)
                );

        assertThat(
                preferences.findAll(
                        tenantA.tenantId()
                )
        ).hasSize(1);

        assertThat(
                countAuditEntries(
                        tenantA.tenantId()
                )
        ).isEqualTo(1);
    }

    @Test
    void shouldRejectPreferenceMutationForReader()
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
    void shouldRejectPreferenceReadFromAnotherTenant()
            throws Exception {

        var preference = configurePreference(
                tenantA.tenantId(),
                CONFIRMED,
                EMAIL,
                true
        );

        mvc.perform(
                get(PREFERENCES_URL + "/{id}",
                        preference.id())
                        .with(managerBIdentity())
        ).andExpect(
                status().isNotFound()
        );
    }

    @Test
    void shouldListOnlyPreferencesFromAuthenticatedTenant()
            throws Exception {

        var preferenceA = configurePreference(
                tenantA.tenantId(),
                CONFIRMED,
                EMAIL,
                true
        );

        var preferenceB = configurePreference(
                tenantB.tenantId(),
                CONFIRMED,
                EMAIL,
                false
        );

        mvc.perform(
                        get(PREFERENCES_URL)
                                .with(readerAIdentity())
                )
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.length()")
                                .value(1)
                )
                .andExpect(
                        jsonPath("$[0].id")
                                .value(
                                        preferenceA.id().toString()
                                )
                );

        mvc.perform(
                        get(PREFERENCES_URL)
                                .with(readerBIdentity())
                )
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.length()")
                                .value(1)
                )
                .andExpect(
                        jsonPath("$[0].id")
                                .value(
                                        preferenceB.id().toString()
                                )
                );
    }

    @Test
    void shouldAllowManagerToCreateTemplate()
            throws Exception {

        mvc.perform(
                        post(TEMPLATES_URL)
                                .with(managerAIdentity())
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(templateRequest())
                )
                .andExpect(status().isCreated())
                .andExpect(
                        jsonPath("$.templateVersion")
                                .value(1)
                )
                .andExpect(
                        jsonPath("$.active")
                                .value(false)
                );

        assertThat(
                countAuditEntries(
                        tenantA.tenantId()
                )
        ).isEqualTo(1);
    }

    @Test
    void shouldRejectTemplateCreationForReader()
            throws Exception {

        mvc.perform(
                post(TEMPLATES_URL)
                        .with(readerAIdentity())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(templateRequest())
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
    void shouldAllowAuthorizedTemplateRead()
            throws Exception {

        var template = configureTemplate(
                tenantA.tenantId(),
                CONFIRMED,
                EMAIL
        );

        mvc.perform(
                        get(TEMPLATES_URL + "/{id}",
                                template.id())
                                .with(readerAIdentity())
                )
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.id")
                                .value(
                                        template.id().toString()
                                )
                )
                .andExpect(
                        jsonPath("$.active")
                                .value(true)
                );
    }

    @Test
    void shouldRejectTemplateReadFromAnotherTenant()
            throws Exception {

        var template = configureTemplate(
                tenantA.tenantId(),
                CONFIRMED,
                EMAIL
        );

        mvc.perform(
                get(TEMPLATES_URL + "/{id}",
                        template.id())
                        .with(managerBIdentity())
        ).andExpect(
                status().isNotFound()
        );
    }

    @Test
    void shouldRejectTemplateActivationFromAnotherTenant()
            throws Exception {

        var template = configureTemplate(
                tenantA.tenantId(),
                CONFIRMED,
                EMAIL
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
                        tenantB.tenantId()
                )
        ).isZero();
    }

    @Test
    void shouldRejectTemplateDeactivationFromAnotherTenant()
            throws Exception {

        var template = configureTemplate(
                tenantA.tenantId(),
                CONFIRMED,
                EMAIL
        );

        mvc.perform(
                patch(
                        TEMPLATES_URL + "/{id}/deactivate",
                        template.id()
                )
                        .with(managerBIdentity())
                        .with(csrf())
        ).andExpect(
                status().isNotFound()
        );

        assertThat(
                templates.get(
                        tenantA.tenantId(),
                        template.id()
                ).active()
        ).isTrue();
    }

    @Test
    void shouldRejectTemplateActivationForReader()
            throws Exception {

        var template = configureTemplate(
                tenantA.tenantId(),
                CONFIRMED,
                EMAIL
        );

        mvc.perform(
                patch(
                        TEMPLATES_URL + "/{id}/activate",
                        template.id()
                )
                        .with(readerAIdentity())
                        .with(csrf())
        ).andExpect(
                status().isForbidden()
        );
    }

    @Test
    void shouldRejectTemplateDeactivationForReader()
            throws Exception {

        var template = configureTemplate(
                tenantA.tenantId(),
                CONFIRMED,
                EMAIL
        );

        mvc.perform(
                patch(
                        TEMPLATES_URL + "/{id}/deactivate",
                        template.id()
                )
                        .with(readerAIdentity())
                        .with(csrf())
        ).andExpect(
                status().isForbidden()
        );

        assertThat(
                templates.get(
                        tenantA.tenantId(),
                        template.id()
                ).active()
        ).isTrue();
    }

    @Test
    void shouldAllowOutboxReadWithoutExposingSensitivePayload()
            throws Exception {

        NotificationFixture fixture =
                createNotification(tenantA);

        mvc.perform(
                        get(
                                BASE_URL + "/{id}",
                                fixture.notificationId()
                        )
                                .with(readerAIdentity())
                )
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.id")
                                .value(
                                        fixture.notificationId()
                                                .toString()
                                )
                )
                .andExpect(
                        jsonPath("$.status")
                                .value("PENDING")
                )
                .andExpect(
                        jsonPath("$.payload")
                                .doesNotExist()
                )
                .andExpect(
                        jsonPath("$.ciphertext")
                                .doesNotExist()
                )
                .andExpect(
                        jsonPath("$.destination")
                                .doesNotExist()
                )
                .andExpect(
                        jsonPath("$.claimToken")
                                .doesNotExist()
                )
                .andExpect(
                        jsonPath("$.lockedUntil")
                                .doesNotExist()
                )
                .andExpect(
                        jsonPath("$.idempotencyKey")
                                .doesNotExist()
                )
                .andExpect(
                        jsonPath("$.keyVersion")
                                .doesNotExist()
                )
                .andExpect(
                        jsonPath("$.tenantId")
                                .doesNotExist()
                )
                .andExpect(
                        header().string(
                                "Cache-Control",
                                containsString("no-store")
                        )
                );
    }

    @Test
    void shouldExposeReferenceRecordNumberOnlyWithComplementaryPermission() throws Exception {
        NotificationFixture fixture = createNotification(tenantA);
        denyNotificationPermission(readerA, tenantA.tenantId(), "tenant.bookings.read");
        mvc.perform(get(BASE_URL + "/{id}", fixture.notificationId()).with(readerAIdentity()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.referenceRecordNumber").value(org.hamcrest.Matchers.nullValue()));

        grantNotificationPermission(readerA, tenantA.tenantId(), "tenant.bookings.read");
        String number = jdbc.queryForObject(
                "SELECT record_number::text FROM appointments WHERE id = ? AND tenant_id = ?",
                String.class, fixture.bookingId(), tenantA.tenantId());
        mvc.perform(get(BASE_URL + "/{id}", fixture.notificationId()).with(readerAIdentity()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.referenceRecordNumber").value(number));
        mvc.perform(get(BASE_URL).with(readerAIdentity()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].referenceRecordNumber").value(number));
        mvc.perform(get(BASE_URL + "/references/BOOKING/{id}", fixture.bookingId()).with(readerAIdentity()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].referenceRecordNumber").value(number));
    }

    @Test
    void shouldResolveCustomerIdentityOnlyWithinItsTenant() throws Exception {
        NotificationFixture fixture = createNotification(tenantA);
        UUID customerId = jdbc.queryForObject(
                "SELECT customer_id FROM appointments WHERE id = ? AND tenant_id = ?",
                UUID.class, fixture.bookingId(), tenantA.tenantId());
        var adapter = new com.spaflow.shared.adapter.out.persistence.JdbcRecordIdentityQueryAdapter(jdbc);
        var identity = adapter.tenantCustomers(tenantA.tenantId(), java.util.List.of(customerId)).get(customerId);
        assertThat(identity).isNotNull();
        assertThat(identity.recordNumber()).isEqualTo(jdbc.queryForObject(
                "SELECT record_number::text FROM customers WHERE id = ?", String.class, customerId));
        assertThat(identity.name()).isEqualTo(jdbc.queryForObject(
                "SELECT full_name FROM customers WHERE id = ?", String.class, customerId));
        assertThat(adapter.tenantCustomers(tenantB.tenantId(), java.util.List.of(customerId))).isEmpty();
    }

    @Test
    void shouldRejectOutboxReadFromAnotherTenant()
            throws Exception {

        NotificationFixture fixture =
                createNotification(tenantA);

        mvc.perform(
                get(
                        BASE_URL + "/{id}",
                        fixture.notificationId()
                )
                        .with(managerBIdentity())
        ).andExpect(
                status().isNotFound()
        );
    }

    @Test
    void shouldListOnlyOutboxFromAuthenticatedTenant()
            throws Exception {

        NotificationFixture notificationA =
                createNotification(tenantA);

        NotificationFixture notificationB =
                createNotification(tenantB);

        mvc.perform(
                        get(BASE_URL)
                                .with(readerAIdentity())
                )
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.content.length()")
                                .value(1)
                )
                .andExpect(
                        jsonPath("$.content[0].id")
                                .value(
                                        notificationA.notificationId()
                                                .toString()
                                )
                );

        mvc.perform(
                        get(BASE_URL)
                                .with(readerBIdentity())
                )
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.content.length()")
                                .value(1)
                )
                .andExpect(
                        jsonPath("$.content[0].id")
                                .value(
                                        notificationB.notificationId()
                                                .toString()
                                )
                );
    }

    @Test
    void shouldNotExposeNotificationsThroughCrossTenantReference()
            throws Exception {

        NotificationFixture fixture =
                createNotification(tenantA);

        mvc.perform(
                        get(
                                BASE_URL
                                        + "/references/BOOKING/{id}",
                                fixture.bookingId()
                        )
                                .with(managerBIdentity())
                )
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.content.length()")
                                .value(0)
                );
    }

    @Test
    void shouldAllowOwnTenantReferenceQuery()
            throws Exception {

        NotificationFixture fixture =
                createNotification(tenantA);

        mvc.perform(
                        get(
                                BASE_URL
                                        + "/references/BOOKING/{id}",
                                fixture.bookingId()
                        )
                                .with(readerAIdentity())
                )
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.content.length()")
                                .value(1)
                )
                .andExpect(
                        jsonPath("$.content[0].id")
                                .value(
                                        fixture.notificationId()
                                                .toString()
                                )
                );
    }

    @Test
    void shouldRejectCrossTenantAttemptQuery()
            throws Exception {

        NotificationFixture fixture =
                createNotification(tenantA);

        mvc.perform(
                get(
                        BASE_URL + "/{id}/attempts",
                        fixture.notificationId()
                )
                        .with(managerBIdentity())
        ).andExpect(
                status().isNotFound()
        );
    }

    @Test
    void shouldAllowOwnTenantAttemptQuery()
            throws Exception {

        NotificationFixture fixture =
                createNotification(tenantA);

        mvc.perform(
                        get(
                                BASE_URL + "/{id}/attempts",
                                fixture.notificationId()
                        )
                                .with(readerAIdentity())
                )
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.content.length()")
                                .value(0)
                );
    }

    @Test
    void shouldRejectIdentityWithoutTenantMembership()
            throws Exception {

        mvc.perform(
                get(PREFERENCES_URL)
                        .with(
                                identity(
                                        managerA,
                                        tenantB.tenantId()
                                )
                        )
        ).andExpect(
                status().isForbidden()
        );
    }

    @Test
    void shouldRejectExplicitlyDeniedPermission()
            throws Exception {

        denyNotificationPermission(
                managerA,
                tenantA.tenantId(),
                PREFERENCES_MANAGE
        );

        mvc.perform(
                put(PREFERENCES_URL)
                        .with(managerAIdentity())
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
    void shouldRejectNegativePage()
            throws Exception {

        mvc.perform(
                get(BASE_URL)
                        .with(readerAIdentity())
                        .param("page", "-1")
        ).andExpect(
                status().isBadRequest()
        );
    }

    @Test
    void shouldRejectPageSizeAboveLimit()
            throws Exception {

        mvc.perform(
                get(BASE_URL)
                        .with(readerAIdentity())
                        .param("size", "101")
        ).andExpect(
                status().isBadRequest()
        );
    }

    @Test
    void shouldRejectZeroPageSize()
            throws Exception {

        mvc.perform(
                get(BASE_URL)
                        .with(readerAIdentity())
                        .param("size", "0")
        ).andExpect(
                status().isBadRequest()
        );
    }

    @Test
    void shouldRejectExcessivePaginationOffset()
            throws Exception {

        mvc.perform(
                get(BASE_URL)
                        .with(readerAIdentity())
                        .param("page", "10001")
                        .param("size", "100")
        ).andExpect(
                status().isBadRequest()
        );
    }

    private NotificationFixture createNotification(
            Fixture tenant
    ) throws Exception {

        PublicBookingFixture booking =
                createPublicBooking(tenant);

        configureNotifications(
                tenant.tenantId(),
                CONFIRMED,
                EMAIL
        );

        Instant now = databaseNow();

        var result = enqueueNotification(
                createNotificationCommand(
                        tenant.tenantId(),
                        booking.bookingId(),
                        0L,
                        CONFIRMED,
                        now.plusSeconds(300),
                        tenant.start()
                )
        );

        assertThat(result.outcome())
                .isEqualTo(
                        NotificationEnqueueUseCase
                                .Outcome.ENQUEUED
                );

        return new NotificationFixture(
                booking.bookingId(),
                result.notificationId()
        );
    }

    private record NotificationFixture(
            UUID bookingId,
            UUID notificationId
    ) {
    }
}
