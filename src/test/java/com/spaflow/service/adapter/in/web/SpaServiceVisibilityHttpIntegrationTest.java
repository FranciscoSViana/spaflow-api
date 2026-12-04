
package com.spaflow.service.adapter.in.web;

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

class SpaServiceVisibilityHttpIntegrationTest extends CatalogVisibilityHttpIntegrationTestSupport {

    private static final String BASE = "/api/v1/services";

    // REST-SVC-01
    @Test
    void shouldPublishService() throws Exception {

        changeVisibility(false)
                .andExpect(status().isOk());

        assertFalse(serviceVisible(tenantA));

        changeVisibility(true)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id")
                        .value(tenantA.serviceId().toString()))
                .andExpect(jsonPath("$.publicVisible").value(true))
                .andExpect(jsonPath("$.status").value("ACTIVE"));

        assertTrue(serviceVisible(tenantA));
    }

    // REST-SVC-02
    @Test
    void shouldUnpublishService() throws Exception {

        assertTrue(serviceVisible(tenantA));

        changeVisibility(false)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.publicVisible").value(false))
                .andExpect(jsonPath("$.status").value("ACTIVE"));

        assertFalse(serviceVisible(tenantA));
    }

    // REST-SVC-03
    @Test
    void repeatedPublicationMustPreserveUpdatedAt()
            throws Exception {

        Instant before = updatedAt();

        changeVisibility(true)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.publicVisible").value(true));

        assertEquals(before, updatedAt());
        assertTrue(serviceVisible(tenantA));
    }

    // REST-SVC-04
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
        assertFalse(serviceVisible(tenantA));
    }

    // REST-SVC-05
    @Test
    void shouldRejectMissingVisibility() throws Exception {

        assertInvalidBody("{}");
    }

    // REST-SVC-06
    @Test
    void shouldRejectNullVisibility() throws Exception {

        assertInvalidBody("""
                {"publicVisible": null}
                """);
    }

    // REST-SVC-07
    @Test
    void shouldRejectMalformedJson() throws Exception {

        assertInvalidBody("""
                {"publicVisible":
                """);
    }

    // REST-SVC-08
    @Test
    void shouldRejectUnauthenticatedRequest()
            throws Exception {

        mvc.perform(
                        patch(BASE + "/{id}/visibility",
                                tenantA.serviceId())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"publicVisible": false}
                                        """)
                )
                .andExpect(status().isUnauthorized());

        assertTrue(serviceVisible(tenantA));
    }

    // REST-SVC-09
    @Test
    void readerMustNotChangeVisibility()
            throws Exception {

        mvc.perform(
                        patch(BASE + "/{id}/visibility",
                                tenantA.serviceId())
                                .with(readerIdentity())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"publicVisible": false}
                                        """)
                )
                .andExpect(status().isForbidden());

        assertTrue(serviceVisible(tenantA));
    }

    // REST-SVC-10
    @Test
    void shouldReturn404ForUnknownService()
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

    // REST-SVC-11
    @Test
    void managerMustNotChangeForeignService()
            throws Exception {

        mvc.perform(
                        patch(BASE + "/{id}/visibility",
                                tenantB.serviceId())
                                .with(managerIdentity())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"publicVisible": false}
                                        """)
                )
                .andExpect(status().isNotFound());

        assertTrue(serviceVisible(tenantA));
        assertTrue(serviceVisible(tenantB));
    }

    // REST-SVC-12
    @Test
    void getMustReturnPersistedVisibility()
            throws Exception {

        changeVisibility(false)
                .andExpect(status().isOk());

        mvc.perform(
                        get(BASE + "/{id}",
                                tenantA.serviceId())
                                .with(readerIdentity())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.publicVisible").value(false));
    }

    // REST-SVC-13
    @Test
    void listMustReturnOwnServiceAndVisibility()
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
                        .value(tenantA.serviceId().toString()))
                .andExpect(jsonPath("$.content[0].publicVisible")
                        .value(false));
    }

    // REST-SVC-14
    @Test
    void newServiceMustBeUnpublished()
            throws Exception {

        String response = mvc.perform(
                        post(BASE)
                                .with(managerIdentity())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(serviceBody(
                                        "Novo Tratamento Corporal"
                                ))
                )
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.publicVisible").value(false))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.durationMinutes").value(90))
                .andExpect(jsonPath("$.bufferBeforeMinutes").value(15))
                .andExpect(jsonPath("$.bufferAfterMinutes").value(20))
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
                        FROM spa_services
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                Boolean.class,
                tenantA.tenantId(),
                id
        );

        assertEquals(Boolean.FALSE, visible);
    }

    // REST-SVC-15
    @Test
    void commercialUpdateMustPreserveVisibility()
            throws Exception {

        mvc.perform(
                        put(BASE + "/{id}",
                                tenantA.serviceId())
                                .with(managerIdentity())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(serviceBody(
                                        "Massagem Atualizada"
                                ))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name")
                        .value("Massagem Atualizada"))
                .andExpect(jsonPath("$.durationMinutes").value(90))
                .andExpect(jsonPath("$.bufferBeforeMinutes").value(15))
                .andExpect(jsonPath("$.bufferAfterMinutes").value(20))
                .andExpect(jsonPath("$.price").value(250.00))
                .andExpect(jsonPath("$.publicVisible").value(true));

        assertTrue(serviceVisible(tenantA));

        mvc.perform(
                        get(BASE + "/{id}", tenantA.serviceId())
                                .with(readerIdentity())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.durationMinutes").value(90))
                .andExpect(jsonPath("$.bufferBeforeMinutes").value(15))
                .andExpect(jsonPath("$.bufferAfterMinutes").value(20))
                .andExpect(jsonPath("$.price").value(250.00))
                .andExpect(jsonPath("$.publicVisible").value(true));
    }

    // REST-SVC-16
    @Test
    void statusChangeMustPreserveVisibility()
            throws Exception {

        mvc.perform(
                        patch(BASE + "/{id}/status",
                                tenantA.serviceId())
                                .with(managerIdentity())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"status": "INACTIVE"}
                                        """)
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("INACTIVE"))
                .andExpect(jsonPath("$.publicVisible").value(true));

        assertTrue(serviceVisible(tenantA));
    }

    // REST-SVC-17
    @Test
    void shouldRejectStringAsVisibility() throws Exception {

        assertInvalidBody("""
                {"publicVisible": "true"}
                """);

        assertInvalidBody("""
                {"publicVisible": "false"}
                """);
    }

    // REST-SVC-18
    @Test
    void shouldRejectNumericOneAsVisibility() throws Exception {

        assertInvalidBody("""
                {"publicVisible": 1}
                """);
    }

    // REST-SVC-19
    @Test
    void shouldRejectNumericZeroAsVisibility() throws Exception {

        assertInvalidBody("""
                {"publicVisible": 0}
                """);
    }

    // REST-SVC-20
    @Test
    void shouldRejectObjectAsVisibility()
            throws Exception {

        assertInvalidBody("""
                {"publicVisible": {"value": false}}
                """);
    }

    // REST-SVC-21
    @Test
    void shouldRejectArrayAsVisibility()
            throws Exception {

        assertInvalidBody("""
                {"publicVisible": [false]}
                """);
    }

    // REST-SVC-22
    @Test
    void shouldRejectInvalidServiceId()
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

    // REST-SVC-23
    @Test
    void bodyTenantIdMustNotOverrideAuthenticatedTenant()
            throws Exception {

        int responseStatus = mvc.perform(
                        patch(BASE + "/{id}/visibility",
                                tenantB.serviceId())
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

        assertTrue(serviceVisible(tenantA));
        assertTrue(serviceVisible(tenantB));
    }

    // REST-SVC-24
    @Test
    void shouldRejectMissingRequestBody()
            throws Exception {

        mvc.perform(
                        patch(BASE + "/{id}/visibility",
                                tenantA.serviceId())
                                .with(managerIdentity())
                                .contentType(MediaType.APPLICATION_JSON)
                )
                .andExpect(status().isBadRequest());

        assertTrue(serviceVisible(tenantA));
    }

    private ResultActions changeVisibility(boolean visible)
            throws Exception {

        return mvc.perform(
                patch(BASE + "/{id}/visibility",
                        tenantA.serviceId())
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
                                tenantA.serviceId())
                                .with(managerIdentity())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body)
                )
                .andExpect(status().isBadRequest());

        assertTrue(serviceVisible(tenantA));
        assertEquals(before, updatedAt());
    }

    private Instant updatedAt() {

        return jdbc.queryForObject("""
                        SELECT updated_at
                        FROM spa_services
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                (rs, rowNum) ->
                        rs.getTimestamp("updated_at").toInstant(),
                tenantA.tenantId(),
                tenantA.serviceId()
        );
    }

    private UUID categoryId() {

        return jdbc.queryForObject("""
                        SELECT category_id
                        FROM spa_services
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                UUID.class,
                tenantA.tenantId(),
                tenantA.serviceId()
        );
    }

    private String serviceBody(String name) {

        return """
                {
                  "categoryId": "%s",
                  "name": "%s",
                  "description": "Tratamento corporal de homologacao",
                  "durationMinutes": 90,
                  "bufferBeforeMinutes": 15,
                  "bufferAfterMinutes": 20,
                  "price": 250.00
                }
                """.formatted(categoryId(), name);
    }
}
