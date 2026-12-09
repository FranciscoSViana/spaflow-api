package com.spaflow.availability.adapter.in.web;

import com.spaflow.availability.application.usecase.AvailabilityApplicationService;
import com.spaflow.availability.domain.model.WeeklyHours;
import com.spaflow.booking.support.PublicBookingIntegrationTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.LocalTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AvailabilityWeeklyHoursHttpIntegrationTest
        extends PublicBookingIntegrationTestSupport {

    private static final String BASE =
            "/api/v1/availability/weekly-hours";

    @Autowired
    private AvailabilityApplicationService service;

    private Fixture fixture;
    private WeeklyHours original;
    private UUID ownerId;

    @BeforeEach
    void prepare() {

        fixture = createFixture();

        ownerId = createUser(
                fixture.tenantId(),
                "TENANT_OWNER"
        );

        original = service.hours(
                fixture.tenantId(),
                fixture.professionalId()
        ).getFirst();
    }

    @Test
    void shouldListWeeklyHoursWithoutDayFilter() throws Exception {

        mvc.perform(
                        get(BASE)
                                .param(
                                        "professionalId",
                                        fixture.professionalId().toString()
                                )
                                .with(owner())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id")
                        .value(original.id().toString()));
    }

    @Test
    void shouldPreserveDayFilter() throws Exception {

        mvc.perform(
                        get(BASE)
                                .param(
                                        "professionalId",
                                        fixture.professionalId().toString()
                                )
                                .param(
                                        "dayOfWeek",
                                        original.dayOfWeek().name()
                                )
                                .with(owner())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void shouldListSpaHoursWithoutProfessional() throws Exception {

        mvc.perform(
                        get(BASE)
                                .with(owner())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].tenantId")
                        .value(fixture.tenantId().toString()));
    }

    @Test
    void shouldFindHoursById() throws Exception {

        mvc.perform(
                        get(BASE + "/{id}", original.id())
                                .with(owner())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id")
                        .value(original.id().toString()))
                .andExpect(jsonPath("$.tenantId")
                        .value(fixture.tenantId().toString()))
                .andExpect(jsonPath("$.professionalId")
                        .value(fixture.professionalId().toString()));
    }

    @Test
    void shouldUpdateHoursAndPreserveIdentity() throws Exception {

        mvc.perform(
                        put(BASE + "/{id}", original.id())
                                .with(owner())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(updateBody("09:00", "18:00"))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id")
                        .value(original.id().toString()))
                .andExpect(jsonPath("$.tenantId")
                        .value(fixture.tenantId().toString()))
                .andExpect(jsonPath("$.professionalId")
                        .value(fixture.professionalId().toString()));

        WeeklyHours updated = service.findHours(
                fixture.tenantId(),
                original.id()
        );

        assertThat(updated.start())
                .isEqualTo(LocalTime.of(9, 0));

        assertThat(updated.end())
                .isEqualTo(LocalTime.of(18, 0));

        assertThat(updated.professionalId())
                .isEqualTo(original.professionalId());
    }

    @Test
    void shouldDeleteHoursWithoutBookings() throws Exception {

        mvc.perform(
                        delete(BASE + "/{id}", original.id())
                                .with(owner())
                )
                .andExpect(status().isNoContent());

        mvc.perform(
                        get(BASE + "/{id}", original.id())
                                .with(owner())
                )
                .andExpect(status().isNotFound());

        assertThat(service.hours(
                fixture.tenantId(),
                fixture.professionalId()
        )).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"GET", "PUT", "DELETE"})
    void shouldRejectAnonymousRequests(String method)
            throws Exception {

        mvc.perform(
                        request(
                                HttpMethod.valueOf(method),
                                BASE + "/{id}",
                                original.id()
                        )
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(updateBody("09:00", "18:00"))
                )
                .andExpect(status().isUnauthorized());

        assertOriginalPreserved();
    }

    @ParameterizedTest
    @ValueSource(strings = {"GET", "PUT", "DELETE"})
    void shouldRejectUnknownHours(String method)
            throws Exception {

        mvc.perform(
                        request(
                                HttpMethod.valueOf(method),
                                BASE + "/{id}",
                                UUID.randomUUID()
                        )
                                .with(owner())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(updateBody("09:00", "18:00"))
                )
                .andExpect(status().isNotFound());

        assertOriginalPreserved();
    }

    @ParameterizedTest
    @ValueSource(strings = {"GET", "PUT", "DELETE"})
    void shouldRejectHoursFromAnotherTenant(String method)
            throws Exception {

        Fixture foreign = createFixture();

        UUID foreignOwner = createUser(
                foreign.tenantId(),
                "TENANT_OWNER"
        );

        mvc.perform(
                        request(
                                HttpMethod.valueOf(method),
                                BASE + "/{id}",
                                original.id()
                        )
                                .with(authentication(
                                        foreignOwner,
                                        foreign.tenantId(),
                                        "TENANT_OWNER"
                                ))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(updateBody("09:00", "18:00"))
                )
                .andExpect(status().isNotFound());

        assertOriginalPreserved();
    }

    @ParameterizedTest
    @ValueSource(strings = {"GET", "PUT", "DELETE"})
    void shouldRejectStaffWithoutPermissions(String method)
            throws Exception {

        UUID staffId = createUser(
                fixture.tenantId(),
                "TENANT_STAFF"
        );

        mvc.perform(
                        request(
                                HttpMethod.valueOf(method),
                                BASE + "/{id}",
                                original.id()
                        )
                                .with(authentication(
                                        staffId,
                                        fixture.tenantId(),
                                        "TENANT_STAFF"
                                ))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(updateBody("09:00", "18:00"))
                )
                .andExpect(status().isForbidden());

        assertOriginalPreserved();
    }

    @Test
    void shouldAllowReadPermissionWithoutAllowingMutation()
            throws Exception {

        UUID staffId = createUser(
                fixture.tenantId(),
                "TENANT_STAFF"
        );

        grantPermission(
                staffId,
                "tenant.availability.read"
        );

        mvc.perform(
                        get(BASE + "/{id}", original.id())
                                .with(authentication(
                                        staffId,
                                        fixture.tenantId(),
                                        "TENANT_STAFF"
                                ))
                )
                .andExpect(status().isOk());

        mvc.perform(
                        put(BASE + "/{id}", original.id())
                                .with(authentication(
                                        staffId,
                                        fixture.tenantId(),
                                        "TENANT_STAFF"
                                ))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(updateBody("09:00", "18:00"))
                )
                .andExpect(status().isForbidden());

        mvc.perform(
                        delete(BASE + "/{id}", original.id())
                                .with(authentication(
                                        staffId,
                                        fixture.tenantId(),
                                        "TENANT_STAFF"
                                ))
                )
                .andExpect(status().isForbidden());

        assertOriginalPreserved();
    }

    @Test
    void shouldAllowStaffWithManagePermission()
            throws Exception {

        UUID staffId = createUser(
                fixture.tenantId(),
                "TENANT_STAFF"
        );

        grantPermission(
                staffId,
                "tenant.availability.manage"
        );

        mvc.perform(
                        put(BASE + "/{id}", original.id())
                                .with(authentication(
                                        staffId,
                                        fixture.tenantId(),
                                        "TENANT_STAFF"
                                ))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(updateBody("09:00", "18:00"))
                )
                .andExpect(status().isOk());

        assertThat(service.findHours(
                fixture.tenantId(),
                original.id()
        ).start()).isEqualTo(LocalTime.of(9, 0));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{}",
            "{\"dayOfWeek\":\"INVALID\",\"start\":\"09:00\",\"end\":\"18:00\"}",
            "{\"dayOfWeek\":\"MONDAY\",\"start\":\"18:00\",\"end\":\"09:00\"}",
            "{\"dayOfWeek\":\"MONDAY\",\"start\":\"09:00\",\"end\":\"09:00\"}"
    })
    void shouldRejectInvalidRequestBody(String body)
            throws Exception {

        mvc.perform(
                        put(BASE + "/{id}", original.id())
                                .with(owner())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body)
                )
                .andExpect(status().isBadRequest());

        assertOriginalPreserved();
    }

    @Test
    void shouldRejectUpdateAffectingExistingBooking()
            throws Exception {

        createPublicBooking(fixture);

        mvc.perform(
                        put(BASE + "/{id}", original.id())
                                .with(owner())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(updateBody("08:00", "12:00"))
                )
                .andExpect(status().isConflict());

        assertOriginalPreserved();
    }

    @Test
    void shouldRejectDeletionAffectingExistingBooking()
            throws Exception {

        createPublicBooking(fixture);

        mvc.perform(
                        delete(BASE + "/{id}", original.id())
                                .with(owner())
                )
                .andExpect(status().isConflict());

        assertOriginalPreserved();
    }

    @Test
    void shouldAllowRepeatedIdenticalUpdate()
            throws Exception {

        String body = updateBody("09:00", "18:00");

        for (int i = 0; i < 2; i++) {

            mvc.perform(
                            put(BASE + "/{id}", original.id())
                                    .with(owner())
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content(body)
                    )
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.id")
                            .value(original.id().toString()));
        }

        assertThat(service.hours(
                fixture.tenantId(),
                fixture.professionalId()
        )).hasSize(1);
    }

    private UUID createUser(
            UUID tenantId,
            String role
    ) {

        UUID userId = UUID.randomUUID();

        jdbc.update("""
                        INSERT INTO users (
                            id,
                            email,
                            password_hash,
                            full_name,
                            status,
                            email_verified_at
                        )
                        VALUES (?, ?, ?, ?, 'ACTIVE', now())
                        """,
                userId,
                userId + "@example.test",
                "synthetic-test-password-hash",
                "Usuario de integracao"
        );

        jdbc.update("""
                        INSERT INTO tenant_memberships (
                            tenant_id,
                            user_id,
                            role,
                            status
                        )
                        VALUES (?, ?, ?, 'ACTIVE')
                        """,
                tenantId,
                userId,
                role
        );

        return userId;
    }

    private void grantPermission(
            UUID userId,
            String permission
    ) {

        jdbc.update("""
                        INSERT INTO access_user_overrides (
                            user_id,
                            tenant_id,
                            permission_code,
                            effect,
                            granted_by
                        )
                        VALUES (?, ?, ?, 'ALLOW', ?)
                        """,
                userId,
                fixture.tenantId(),
                permission,
                ownerId
        );
    }

    private RequestPostProcessor owner() {

        return authentication(
                ownerId,
                fixture.tenantId(),
                "TENANT_OWNER"
        );
    }

    private RequestPostProcessor authentication(
            UUID userId,
            UUID tenantId,
            String role
    ) {

        return jwt()
                .jwt(token -> token
                        .subject(userId.toString())
                        .claim("tenant_id", tenantId.toString())
                )
                .authorities(
                        new SimpleGrantedAuthority("ROLE_" + role)
                );
    }

    private String updateBody(
            String start,
            String end
    ) {

        return """
                {
                    "dayOfWeek": "%s",
                    "start": "%s",
                    "end": "%s"
                }
                """.formatted(
                original.dayOfWeek().name(),
                start,
                end
        );
    }

    private void assertOriginalPreserved() {

        assertThat(service.findHours(
                fixture.tenantId(),
                original.id()
        )).isEqualTo(original);
    }
}
