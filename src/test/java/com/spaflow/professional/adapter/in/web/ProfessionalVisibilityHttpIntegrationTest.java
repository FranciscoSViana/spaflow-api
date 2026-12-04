
package com.spaflow.professional.adapter.in.web;

import com.spaflow.shared.support.CatalogVisibilityHttpIntegrationTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ProfessionalVisibilityHttpIntegrationTest extends CatalogVisibilityHttpIntegrationTestSupport {

    private static final String BASE = "/api/v1/professionals";

    // REST-01
    @Test
    void shouldPublishProfessional() throws Exception {

        changeVisibility(false)
                .andExpect(status().isOk());

        assertFalse(professionalVisible(tenantA));

        changeVisibility(true)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id")
                        .value(tenantA.professionalId().toString()))
                .andExpect(jsonPath("$.publicVisible").value(true))
                .andExpect(jsonPath("$.status").value("ACTIVE"));

        assertTrue(professionalVisible(tenantA));
    }

    // REST-02
    @Test
    void shouldUnpublishProfessional() throws Exception {

        assertTrue(professionalVisible(tenantA));

        changeVisibility(false)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.publicVisible").value(false))
                .andExpect(jsonPath("$.status").value("ACTIVE"));

        assertFalse(professionalVisible(tenantA));
    }

    // REST-03
    @Test
    void repeatedPublicationMustPreserveUpdatedAt()
            throws Exception {

        Instant before = updatedAt();

        changeVisibility(true)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.publicVisible").value(true));

        assertEquals(before, updatedAt());
        assertTrue(professionalVisible(tenantA));
    }

    // REST-04
    @Test
    void repeatedUnpublicationMustPreserveUpdatedAt()
            throws Exception {

        changeVisibility(false)
                .andExpect(status().isOk());

        Instant before = updatedAt();

        changeVisibility(false)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.publicVisible").value(false));

        assertEquals(before, updatedAt());
        assertFalse(professionalVisible(tenantA));
    }

    // REST-05
    @Test
    void shouldRejectMissingVisibility() throws Exception {

        assertInvalidBody("{}");
    }

    // REST-06
    @Test
    void shouldRejectNullVisibility() throws Exception {

        assertInvalidBody("""
                {"publicVisible": null}
                """);
    }

    // REST-07
    @Test
    void shouldRejectMalformedJson() throws Exception {

        assertInvalidBody("""
                {"publicVisible":
                """);
    }

    // REST-08
    @Test
    void shouldRejectUnauthenticatedRequest()
            throws Exception {

        mvc.perform(
                        patch(BASE + "/{id}/visibility",
                                tenantA.professionalId())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"publicVisible": false}
                                        """)
                )
                .andExpect(status().isUnauthorized());

        assertTrue(professionalVisible(tenantA));
    }

    // REST-09
    @Test
    void readerMustNotChangeVisibility()
            throws Exception {

        mvc.perform(
                        patch(BASE + "/{id}/visibility",
                                tenantA.professionalId())
                                .with(readerIdentity())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"publicVisible": false}
                                        """)
                )
                .andExpect(status().isForbidden());

        assertTrue(professionalVisible(tenantA));
    }

    // REST-10
    @Test
    void shouldReturn404ForUnknownProfessional()
            throws Exception {

        mvc.perform(
                        patch(BASE + "/{id}/visibility",
                                UUID.randomUUID())
                                .with(managerIdentity())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"publicVisible": false}
                                        """)
                )
                .andExpect(status().isNotFound());
    }

    // REST-11
    @Test
    void managerMustNotChangeForeignProfessional()
            throws Exception {

        mvc.perform(
                        patch(BASE + "/{id}/visibility",
                                tenantB.professionalId())
                                .with(managerIdentity())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"publicVisible": false}
                                        """)
                )
                .andExpect(status().isNotFound());

        assertTrue(professionalVisible(tenantA));
        assertTrue(professionalVisible(tenantB));
    }

    // REST-12
    @Test
    void getMustReturnPersistedVisibility()
            throws Exception {

        changeVisibility(false)
                .andExpect(status().isOk());

        mvc.perform(
                        get(BASE + "/{id}",
                                tenantA.professionalId())
                                .with(readerIdentity())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.publicVisible").value(false));
    }

    // REST-13
    @Test
    void listMustReturnOwnProfessionalAndVisibility()
            throws Exception {

        changeVisibility(false)
                .andExpect(status().isOk());

        mvc.perform(
                        get(BASE)
                                .with(readerIdentity())
                                .param("page", "0")
                                .param("size", "20")
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].id")
                        .value(tenantA.professionalId().toString()))
                .andExpect(jsonPath("$.content[0].publicVisible")
                        .value(false));
    }

    // REST-14
    @Test
    void newProfessionalMustBeUnpublished()
            throws Exception {

        String response = mvc.perform(
                        post(BASE)
                                .with(managerIdentity())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {
                                          "fullName": "Nova Profissional",
                                          "email": "nova@example.test",
                                          "phone": "+5511999999999",
                                          "biography": "Massoterapeuta"
                                        }
                                        """)
                )
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.publicVisible").value(false))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andReturn()
                .getResponse()
                .getContentAsString();

        UUID id = UUID.fromString(
                mapper.readTree(response)
                        .get("id")
                        .stringValue()
        );

        Boolean visible = jdbc.queryForObject("""
                        SELECT public_visible
                        FROM professionals
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                Boolean.class,
                tenantA.tenantId(),
                id
        );

        assertEquals(Boolean.FALSE, visible);
    }

    // REST-15
    @Test
    void profileUpdateMustPreserveVisibility()
            throws Exception {

        mvc.perform(
                        put(BASE + "/{id}",
                                tenantA.professionalId())
                                .with(managerIdentity())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {
                                          "fullName": "Profissional Atualizada",
                                          "email": "atualizada@example.test",
                                          "phone": "+5511999999999",
                                          "biography": "Biografia atualizada"
                                        }
                                        """)
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fullName")
                        .value("Profissional Atualizada"))
                .andExpect(jsonPath("$.publicVisible").value(true));

        assertTrue(professionalVisible(tenantA));
    }

    // REST-16
    @Test
    void statusChangeMustPreserveVisibility()
            throws Exception {

        mvc.perform(
                        patch(BASE + "/{id}/status",
                                tenantA.professionalId())
                                .with(managerIdentity())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"status": "INACTIVE"}
                                        """)
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("INACTIVE"))
                .andExpect(jsonPath("$.publicVisible").value(true));

        assertTrue(professionalVisible(tenantA));
    }

    // REST-17
    @Test
    void shouldRejectStringAsVisibility() throws Exception {

        assertInvalidBody("""
            {"publicVisible": "true"}
            """);

        assertInvalidBody("""
            {"publicVisible": "false"}
            """);
    }

    // REST-18
    @Test
    void shouldRejectNumericOneAsVisibility() throws Exception {

        assertInvalidBody("""
            {"publicVisible": 1}
            """);
    }

    // REST-19
    @Test
    void shouldRejectNumericZeroAsVisibility() throws Exception {

        assertInvalidBody("""
            {"publicVisible": 0}
            """);
    }

    // REST-20
    @Test
    void shouldRejectObjectAsVisibility()
            throws Exception {

        assertInvalidBody("""
                {"publicVisible": {"value": false}}
                """);
    }

    // REST-21
    @Test
    void shouldRejectArrayAsVisibility()
            throws Exception {

        assertInvalidBody("""
                {"publicVisible": [false]}
                """);
    }

    // REST-22
    @Test
    void shouldRejectInvalidProfessionalId()
            throws Exception {

        mvc.perform(
                        patch(BASE + "/{id}/visibility",
                                "invalid-uuid")
                                .with(managerIdentity())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"publicVisible": false}
                                        """)
                )
                .andExpect(status().isBadRequest());
    }

    // REST-23
    @Test
    void bodyTenantIdMustNotOverrideAuthenticatedTenant()
            throws Exception {

        int responseStatus = mvc.perform(
                        patch(BASE + "/{id}/visibility",
                                tenantB.professionalId())
                                .with(managerIdentity())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {
                                          "publicVisible": false,
                                          "tenantId": "%s"
                                        }
                                        """.formatted(tenantB.tenantId()))
                )
                .andReturn()
                .getResponse()
                .getStatus();

        assertTrue(
                responseStatus == 400 || responseStatus == 404,
                "Unexpected HTTP status: " + responseStatus
        );

        assertTrue(professionalVisible(tenantA));
        assertTrue(professionalVisible(tenantB));
    }

    // REST-24
    @Test
    void shouldRejectMissingRequestBody()
            throws Exception {

        mvc.perform(
                        patch(BASE + "/{id}/visibility",
                                tenantA.professionalId())
                                .with(managerIdentity())
                                .contentType(MediaType.APPLICATION_JSON)
                )
                .andExpect(status().isBadRequest());

        assertTrue(professionalVisible(tenantA));
    }

    private ResultActions changeVisibility(boolean visible)
            throws Exception {

        return mvc.perform(
                patch(BASE + "/{id}/visibility",
                        tenantA.professionalId())
                        .with(managerIdentity())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"publicVisible": %s}
                                """.formatted(visible))
        );
    }

    private void assertInvalidBody(String body)
            throws Exception {

        Instant before = updatedAt();

        mvc.perform(
                        patch(BASE + "/{id}/visibility",
                                tenantA.professionalId())
                                .with(managerIdentity())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body)
                )
                .andExpect(status().isBadRequest());

        assertTrue(professionalVisible(tenantA));
        assertEquals(before, updatedAt());
    }

    private Instant updatedAt() {

        return jdbc.queryForObject("""
                        SELECT updated_at
                        FROM professionals
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                (rs, rowNum) ->
                        rs.getTimestamp("updated_at").toInstant(),
                tenantA.tenantId(),
                tenantA.professionalId()
        );
    }
}
