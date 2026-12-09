package com.spaflow.availability.adapter.in.web;

import com.spaflow.availability.application.usecase.AvailabilityApplicationService;
import com.spaflow.availability.application.usecase.TimeBlockManagementService;
import com.spaflow.availability.domain.model.TimeBlock;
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

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class TimeBlockManagementHttpIntegrationTest
        extends PublicBookingIntegrationTestSupport {

    private static final String BASE =
            "/api/v1/availability/blocks";

    @Autowired
    private AvailabilityApplicationService availability;

    @Autowired
    private TimeBlockManagementService management;

    private Fixture fixture;

    private UUID ownerId;

    private TimeBlock original;

    @BeforeEach
    void setUpBlock() {

        fixture = createFixture();

        ownerId = createUser(
                fixture.tenantId(),
                "TENANT_OWNER"
        );

        original = availability.addBlock(
                fixture.tenantId(),
                fixture.professionalId(),
                fixture.start().plusSeconds(7200),
                fixture.start().plusSeconds(10800),
                "Folga de integração"
        );
    }

    @Test
    void shouldFindBlock() throws Exception {

        mvc.perform(get(BASE + "/{id}", original.id())
                        .with(owner()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id")
                        .value(original.id().toString()))
                .andExpect(jsonPath("$.tenantId")
                        .value(fixture.tenantId().toString()))
                .andExpect(jsonPath("$.professionalId")
                        .value(fixture.professionalId().toString()));
    }

    @Test
    void shouldUpdateBlock() throws Exception {

        Instant start = fixture.start().plusSeconds(14400);
        Instant end = start.plusSeconds(3600);

        mvc.perform(put(BASE + "/{id}", original.id())
                        .with(owner())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(start, end)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id")
                        .value(original.id().toString()))
                .andExpect(jsonPath("$.professionalId")
                        .value(fixture.professionalId().toString()));

        TimeBlock updated = management.find(
                fixture.tenantId(),
                original.id()
        );

        assertThat(updated.start()).isEqualTo(start);
        assertThat(updated.end()).isEqualTo(end);
        assertThat(updated.reason()).isEqualTo("Alterado");
        assertThat(updated.isCancelled()).isFalse();
    }

    @Test
    void shouldCancelWithoutDeletingRecord() throws Exception {

        mvc.perform(delete(BASE + "/{id}", original.id())
                        .with(owner()))
                .andExpect(status().isNoContent());

        TimeBlock cancelled = management.find(
                fixture.tenantId(),
                original.id()
        );

        assertThat(cancelled.isCancelled()).isTrue();
        assertThat(cancelled.cancelledBy()).isEqualTo(ownerId);
        assertThat(cancelled.cancelledAt()).isNotNull();

        assertThat(cancelled.start())
                .isEqualTo(original.start());

        assertThat(cancelled.end())
                .isEqualTo(original.end());

        Integer rows = jdbc.queryForObject(
                """
                        SELECT count(*)
                        FROM availability_blocks
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                Integer.class,
                fixture.tenantId(),
                original.id()
        );

        assertThat(rows).isEqualTo(1);
    }

    @Test
    void shouldExcludeCancelledBlockFromAvailability()
            throws Exception {

        assertThat(availability.blocks(
                fixture.tenantId(),
                fixture.professionalId(),
                original.start(),
                original.end()
        )).contains(original);

        mvc.perform(delete(BASE + "/{id}", original.id())
                        .with(owner()))
                .andExpect(status().isNoContent());

        assertThat(availability.blocks(
                fixture.tenantId(),
                fixture.professionalId(),
                original.start(),
                original.end()
        )).isEmpty();
    }

    @Test
    void shouldAllowConsultingCancelledBlock()
            throws Exception {

        mvc.perform(delete(BASE + "/{id}", original.id())
                        .with(owner()))
                .andExpect(status().isNoContent());

        mvc.perform(get(BASE + "/{id}", original.id())
                        .with(owner()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cancelledAt").exists())
                .andExpect(jsonPath("$.cancelledBy")
                        .value(ownerId.toString()));
    }

    @Test
    void shouldPreserveFirstCancellationOnRetry()
            throws Exception {

        mvc.perform(delete(BASE + "/{id}", original.id())
                        .with(owner()))
                .andExpect(status().isNoContent());

        TimeBlock first = management.find(
                fixture.tenantId(),
                original.id()
        );

        UUID anotherOwner = createUser(
                fixture.tenantId(),
                "TENANT_OWNER"
        );

        mvc.perform(delete(BASE + "/{id}", original.id())
                        .with(authentication(
                                fixture.tenantId(),
                                anotherOwner,
                                "TENANT_OWNER"
                        )))
                .andExpect(status().isNoContent());

        assertThat(management.find(
                fixture.tenantId(),
                original.id()
        )).isEqualTo(first);
    }

    @Test
    void shouldRejectUpdateAfterCancellation()
            throws Exception {

        mvc.perform(delete(BASE + "/{id}", original.id())
                        .with(owner()))
                .andExpect(status().isNoContent());

        mvc.perform(put(BASE + "/{id}", original.id())
                        .with(owner())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validBody()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code")
                        .value("TIME_BLOCK_ALREADY_CANCELLED"));
    }

    @Test
    void shouldRejectUpdateConflictingWithBooking()
            throws Exception {

        createPublicBooking(fixture);

        mvc.perform(put(BASE + "/{id}", original.id())
                        .with(owner())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(
                                fixture.start(),
                                fixture.start().plusSeconds(3600)
                        )))
                .andExpect(status().isConflict());

        assertOriginalPreserved();
    }

    @ParameterizedTest
    @ValueSource(strings = {"GET", "PUT", "DELETE"})
    void shouldRejectAnonymousRequests(String method)
            throws Exception {

        mvc.perform(request(
                        HttpMethod.valueOf(method),
                        BASE + "/{id}",
                        original.id()
                ).contentType(MediaType.APPLICATION_JSON)
                        .content(validBody()))
                .andExpect(status().isUnauthorized());

        assertOriginalPreserved();
    }

    @ParameterizedTest
    @ValueSource(strings = {"GET", "PUT", "DELETE"})
    void shouldRejectUnknownBlock(String method)
            throws Exception {

        mvc.perform(request(
                        HttpMethod.valueOf(method),
                        BASE + "/{id}",
                        UUID.randomUUID()
                ).with(owner())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validBody()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code")
                        .value("TIME_BLOCK_NOT_FOUND"));

        assertOriginalPreserved();
    }

    @ParameterizedTest
    @ValueSource(strings = {"GET", "PUT", "DELETE"})
    void shouldRejectForeignTenant(String method)
            throws Exception {

        Fixture foreign = createFixture();

        UUID foreignOwner = createUser(
                foreign.tenantId(),
                "TENANT_OWNER"
        );

        mvc.perform(request(
                        HttpMethod.valueOf(method),
                        BASE + "/{id}",
                        original.id()
                ).with(authentication(
                                foreign.tenantId(),
                                foreignOwner,
                                "TENANT_OWNER"
                        )).contentType(MediaType.APPLICATION_JSON)
                        .content(validBody()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code")
                        .value("TIME_BLOCK_NOT_FOUND"));

        assertOriginalPreserved();
    }

    @ParameterizedTest
    @ValueSource(strings = {"GET", "PUT", "DELETE"})
    void shouldRejectStaffWithoutPermissions(String method)
            throws Exception {

        UUID staff = createUser(
                fixture.tenantId(),
                "TENANT_STAFF"
        );

        mvc.perform(request(
                        HttpMethod.valueOf(method),
                        BASE + "/{id}",
                        original.id()
                ).with(authentication(
                                fixture.tenantId(),
                                staff,
                                "TENANT_STAFF"
                        )).contentType(MediaType.APPLICATION_JSON)
                        .content(validBody()))
                .andExpect(status().isForbidden());

        assertOriginalPreserved();
    }

    @Test
    void shouldRejectInvalidUpdateBody() throws Exception {

        mvc.perform(put(BASE + "/{id}", original.id())
                        .with(owner())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());

        assertOriginalPreserved();
    }

    @Test
    void shouldRejectCancellationOfEndedBlock()
            throws Exception {

        Instant end = Instant.now().minusSeconds(3600);
        Instant start = end.minusSeconds(3600);

        UUID blockId = UUID.randomUUID();

        jdbc.update(
                """
                        INSERT INTO availability_blocks (
                            id,
                            tenant_id,
                            professional_id,
                            starts_at,
                            ends_at,
                            reason
                        )
                        VALUES (?, ?, ?, ?, ?, ?)
                        """,
                blockId,
                fixture.tenantId(),
                fixture.professionalId(),
                java.sql.Timestamp.from(start),
                java.sql.Timestamp.from(end),
                "Bloqueio histórico"
        );

        mvc.perform(delete(BASE + "/{id}", blockId)
                        .with(owner()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code")
                        .value("TIME_BLOCK_ALREADY_ENDED"));

        assertThat(management.find(
                fixture.tenantId(),
                blockId
        ).isCancelled()).isFalse();
    }

    private void assertOriginalPreserved() {

        assertThat(management.find(
                fixture.tenantId(),
                original.id()
        )).isEqualTo(original);
    }

    private String validBody() {

        Instant start = original.start().plusSeconds(3600);

        return body(
                start,
                start.plusSeconds(3600)
        );
    }

    private String body(
            Instant start,
            Instant end
    ) {

        return """
                {
                    "start": "%s",
                    "end": "%s",
                    "reason": "Alterado"
                }
                """.formatted(start, end);
    }

    private RequestPostProcessor owner() {

        return authentication(
                fixture.tenantId(),
                ownerId,
                "TENANT_OWNER"
        );
    }

    private RequestPostProcessor authentication(
            UUID tenantId,
            UUID userId,
            String role
    ) {

        return jwt()
                .jwt(token -> token
                        .subject(userId.toString())
                        .claim(
                                "tenant_id",
                                tenantId.toString()
                        ))
                .authorities(
                        new SimpleGrantedAuthority(
                                "ROLE_" + role
                        )
                );
    }

    private UUID createUser(
            UUID tenantId,
            String role
    ) {

        UUID userId = UUID.randomUUID();

        jdbc.update(
                """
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
                "Usuário de integração"
        );

        jdbc.update(
                """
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
}
