
package com.spaflow.booking.adapter.in.web;

import com.spaflow.shared.support.CatalogVisibilityHttpIntegrationTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AdminBookingVisibilityHttpIntegrationTest extends CatalogVisibilityHttpIntegrationTestSupport {

    private static final String BASE = "/api/v1/bookings";

    private UUID customerA;
    private UUID customerB;

    @BeforeEach
    void initializeBookingSecurity() {

        grantPermission(
                managerA,
                tenantA.tenantId(),
                "tenant.bookings.create"
        );

        grantPermission(
                managerB,
                tenantB.tenantId(),
                "tenant.bookings.create"
        );

        customerA = createCustomer(tenantA);
        customerB = createCustomer(tenantB);
    }

    // ADM-01

    @Test
    void shouldCreateBookingWithPublishedResources()
            throws Exception {

        assertTrue(serviceVisible(tenantA));
        assertTrue(professionalVisible(tenantA));

        createBooking()
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNotEmpty());

        assertCounts(tenantA, 1);
    }

    // ADM-02

    @Test
    void shouldCreateBookingWithUnpublishedService()
            throws Exception {

        changeServiceVisibility(false);

        createBooking()
                .andExpect(status().isCreated());

        assertFalse(serviceVisible(tenantA));
        assertCounts(tenantA, 1);
    }

    // ADM-03

    @Test
    void shouldCreateBookingWithUnpublishedProfessional()
            throws Exception {

        changeProfessionalVisibility(false);

        createBooking()
                .andExpect(status().isCreated());

        assertFalse(professionalVisible(tenantA));
        assertCounts(tenantA, 1);
    }

    // ADM-04

    @Test
    void shouldCreateBookingWithBothResourcesUnpublished()
            throws Exception {

        unpublishBoth();

        createBooking()
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status")
                        .value("PENDING_CONFIRMATION"));

        assertFalse(serviceVisible(tenantA));
        assertFalse(professionalVisible(tenantA));

        assertCounts(tenantA, 1);
    }

    // ADM-05

    @Test
    void shouldRejectInactivePublishedService()
            throws Exception {

        changeServiceStatus("INACTIVE");

        assertTrue(serviceVisible(tenantA));

        assertRejectedBooking(
                customerA,
                tenantA.professionalId(),
                tenantA.serviceId()
        );
    }

    // ADM-06

    @Test
    void shouldRejectInactiveUnpublishedService()
            throws Exception {

        changeServiceVisibility(false);
        changeServiceStatus("INACTIVE");

        assertFalse(serviceVisible(tenantA));

        assertRejectedBooking(
                customerA,
                tenantA.professionalId(),
                tenantA.serviceId()
        );
    }

    // ADM-07

    @Test
    void shouldRejectInactivePublishedProfessional()
            throws Exception {

        changeProfessionalStatus("INACTIVE");

        assertTrue(professionalVisible(tenantA));

        assertRejectedBooking(
                customerA,
                tenantA.professionalId(),
                tenantA.serviceId()
        );
    }

    // ADM-08

    @Test
    void shouldRejectInactiveUnpublishedProfessional()
            throws Exception {

        changeProfessionalVisibility(false);
        changeProfessionalStatus("INACTIVE");

        assertFalse(professionalVisible(tenantA));

        assertRejectedBooking(
                customerA,
                tenantA.professionalId(),
                tenantA.serviceId()
        );
    }

    // ADM-09

    @Test
    void shouldRejectMissingProfessionalServiceAssociation()
            throws Exception {

        jdbc.update("""
                        DELETE FROM professional_services
                        WHERE tenant_id = ?
                          AND professional_id = ?
                          AND service_id = ?
                        """,
                tenantA.tenantId(),
                tenantA.professionalId(),
                tenantA.serviceId()
        );

        assertRejectedBooking(
                customerA,
                tenantA.professionalId(),
                tenantA.serviceId()
        );
    }

    // ADM-10

    @Test
    void shouldRejectServiceFromAnotherTenant()
            throws Exception {

        assertRejectedBooking(
                customerA,
                tenantA.professionalId(),
                tenantB.serviceId()
        );
    }

    // ADM-11

    @Test
    void shouldRejectProfessionalFromAnotherTenant()
            throws Exception {

        assertRejectedBooking(
                customerA,
                tenantB.professionalId(),
                tenantA.serviceId()
        );
    }

    // ADM-12

    @Test
    void shouldRejectCustomerFromAnotherTenant()
            throws Exception {

        assertRejectedBooking(
                customerB,
                tenantA.professionalId(),
                tenantA.serviceId()
        );
    }

    // ADM-13

    @Test
    void shouldRejectUnauthenticatedBooking()
            throws Exception {

        mvc.perform(
                        bookingRequest(
                                customerA,
                                tenantA.professionalId(),
                                tenantA.serviceId(),
                                UUID.randomUUID().toString()
                        )
                )
                .andExpect(status().isUnauthorized());

        assertCounts(tenantA, 0);
        assertCounts(tenantB, 0);
    }

    // ADM-14

    @Test
    void shouldRejectUserWithoutCreatePermission()
            throws Exception {

        mvc.perform(
                        bookingRequest(
                                customerA,
                                tenantA.professionalId(),
                                tenantA.serviceId(),
                                UUID.randomUUID().toString()
                        ).with(readerIdentity())
                )
                .andExpect(status().isForbidden());

        assertCounts(tenantA, 0);
        assertCounts(tenantB, 0);
    }

    // ADM-15

    @Test
    void shouldRejectOccupiedSlotWithUnpublishedResources()
            throws Exception {

        unpublishBoth();

        createBooking()
                .andExpect(status().isCreated());

        // Uma nova chave impede que o segundo POST
        // seja interpretado como replay idempotente.
        createBooking()
                .andExpect(status().isConflict());

        assertCounts(tenantA, 1);
    }

    // ADM-16

    @Test
    void shouldRejectBlockedSlotWithUnpublishedResources()
            throws Exception {

        unpublishBoth();

        jdbc.update("""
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
                UUID.randomUUID(),
                tenantA.tenantId(),
                tenantA.professionalId(),
                Timestamp.from(tenantA.start()),
                Timestamp.from(
                        tenantA.start().plusSeconds(3600)
                ),
                "Bloqueio de homologacao"
        );

        createBooking()
                .andExpect(status().isConflict());

        assertCounts(tenantA, 0);
    }

    // ADM-17

    @Test
    void shouldReplayBookingWithUnpublishedResources()
            throws Exception {

        unpublishBoth();

        String key = UUID.randomUUID().toString();

        String first = createBooking(key)
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();

        String replay = createBooking(key)
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();

        assertEquals(
                mapper.readTree(first).get("id"),
                mapper.readTree(replay).get("id")
        );

        assertCounts(tenantA, 1);
    }

    // ADM-18

    @Test
    void administrativeBookingMustNotRepublishService()
            throws Exception {

        changeServiceVisibility(false);

        Instant updatedAtBefore = serviceUpdatedAt();

        createBooking()
                .andExpect(status().isCreated());

        assertFalse(serviceVisible(tenantA));

        assertEquals(
                updatedAtBefore,
                serviceUpdatedAt()
        );

        assertCounts(tenantA, 1);
    }

    // ADM-19

    @Test
    void administrativeBookingMustNotRepublishProfessional()
            throws Exception {

        changeProfessionalVisibility(false);

        Instant updatedAtBefore = professionalUpdatedAt();

        createBooking()
                .andExpect(status().isCreated());

        assertFalse(professionalVisible(tenantA));

        assertEquals(
                updatedAtBefore,
                professionalUpdatedAt()
        );

        assertCounts(tenantA, 1);
    }

    // ADM-20

    @Test
    void shouldPersistOccupancyWithUnpublishedResources()
            throws Exception {

        unpublishBoth();

        String response = createBooking()
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();

        UUID bookingId = UUID.fromString(
                mapper.readTree(response)
                        .get("id")
                        .stringValue()
        );

        jdbc.queryForObject("""
                        SELECT
                            customer_id,
                            professional_id,
                            service_id,
                            start_at,
                            end_at,
                            occupied_start_at,
                            occupied_end_at,
                            status,
                            duration_minutes_snapshot,
                            buffer_before_minutes_snapshot,
                            buffer_after_minutes_snapshot,
                            price_snapshot,
                            schedule_revision
                        FROM appointments
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                (rs, rowNum) -> {

                    assertEquals(
                            customerA,
                            rs.getObject(
                                    "customer_id",
                                    UUID.class
                            )
                    );

                    assertEquals(
                            tenantA.professionalId(),
                            rs.getObject(
                                    "professional_id",
                                    UUID.class
                            )
                    );

                    assertEquals(
                            tenantA.serviceId(),
                            rs.getObject(
                                    "service_id",
                                    UUID.class
                            )
                    );

                    assertEquals(
                            tenantA.start(),
                            rs.getTimestamp("start_at")
                                    .toInstant()
                    );

                    assertEquals(
                            tenantA.start().plusSeconds(3600),
                            rs.getTimestamp("end_at")
                                    .toInstant()
                    );

                    assertEquals(
                            tenantA.start(),
                            rs.getTimestamp("occupied_start_at")
                                    .toInstant()
                    );

                    assertEquals(
                            tenantA.start().plusSeconds(3600),
                            rs.getTimestamp("occupied_end_at")
                                    .toInstant()
                    );

                    assertEquals(
                            "PENDING_CONFIRMATION",
                            rs.getString("status")
                    );

                    assertEquals(
                            60,
                            rs.getInt(
                                    "duration_minutes_snapshot"
                            )
                    );

                    assertEquals(
                            0,
                            rs.getInt(
                                    "buffer_before_minutes_snapshot"
                            )
                    );

                    assertEquals(
                            0,
                            rs.getInt(
                                    "buffer_after_minutes_snapshot"
                            )
                    );

                    assertEquals(
                            0,
                            rs.getBigDecimal("price_snapshot")
                                    .compareTo(
                                            new java.math.BigDecimal(
                                                    "150.00"
                                            )
                                    )
                    );

                    assertEquals(
                            0L,
                            rs.getLong("schedule_revision")
                    );

                    return true;
                },
                tenantA.tenantId(),
                bookingId
        );

        assertCounts(tenantA, 1);

        assertFalse(serviceVisible(tenantA));
        assertFalse(professionalVisible(tenantA));
    }

    // =====================================================
    // HELPERS
    // =====================================================

    private UUID createCustomer(Fixture fixture) {

        UUID customerId = UUID.randomUUID();

        jdbc.update("""
                        INSERT INTO customers (
                            id,
                            tenant_id,
                            full_name,
                            email,
                            phone,
                            created_at,
                            updated_at
                        )
                        VALUES (?, ?, ?, ?, ?, ?, ?)
                        """,
                customerId,
                fixture.tenantId(),
                "Cliente Administrativo",
                customerId + "@example.test",
                "+5511999999999",
                Timestamp.from(Instant.now()),
                Timestamp.from(Instant.now())
        );

        return customerId;
    }

    private MockHttpServletRequestBuilder bookingRequest(
            UUID customerId,
            UUID professionalId,
            UUID serviceId,
            String key
    ) throws Exception {

        String body = mapper.writeValueAsString(
                Map.of(
                        "customerId", customerId,
                        "professionalId", professionalId,
                        "serviceId", serviceId,
                        "start", tenantA.start().toString(),
                        "customerMessage",
                        "Agendamento administrativo de teste"
                )
        );

        return post(BASE)
                .header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
    }

    private ResultActions createBooking()
            throws Exception {

        return createBooking(
                UUID.randomUUID().toString()
        );
    }

    private ResultActions createBooking(String key)
            throws Exception {

        return mvc.perform(
                bookingRequest(
                        customerA,
                        tenantA.professionalId(),
                        tenantA.serviceId(),
                        key
                ).with(managerIdentity())
        );
    }

    private void assertRejectedBooking(
            UUID customerId,
            UUID professionalId,
            UUID serviceId
    ) throws Exception {

        mvc.perform(
                        bookingRequest(
                                customerId,
                                professionalId,
                                serviceId,
                                UUID.randomUUID().toString()
                        ).with(managerIdentity())
                )
                .andExpect(status().isBadRequest());

        assertCounts(tenantA, 0);
        assertCounts(tenantB, 0);
    }

    private void changeServiceVisibility(boolean visible)
            throws Exception {

        mvc.perform(
                        patch(
                                "/api/v1/services/{id}/visibility",
                                tenantA.serviceId()
                        )
                                .with(managerIdentity())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(
                                        mapper.writeValueAsString(
                                                Map.of(
                                                        "publicVisible",
                                                        visible
                                                )
                                        )
                                )
                )
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.publicVisible")
                                .value(visible)
                );
    }

    private void changeProfessionalVisibility(
            boolean visible
    ) throws Exception {

        mvc.perform(
                        patch(
                                "/api/v1/professionals/{id}/visibility",
                                tenantA.professionalId()
                        )
                                .with(managerIdentity())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(
                                        mapper.writeValueAsString(
                                                Map.of(
                                                        "publicVisible",
                                                        visible
                                                )
                                        )
                                )
                )
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.publicVisible")
                                .value(visible)
                );
    }

    private void changeServiceStatus(String newStatus)
            throws Exception {

        mvc.perform(
                        patch(
                                "/api/v1/services/{id}/status",
                                tenantA.serviceId()
                        )
                                .with(managerIdentity())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(
                                        mapper.writeValueAsString(
                                                Map.of(
                                                        "status",
                                                        newStatus
                                                )
                                        )
                                )
                )
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.status").value(newStatus)
                );
    }

    private void changeProfessionalStatus(String newStatus)
            throws Exception {

        mvc.perform(
                        patch(
                                "/api/v1/professionals/{id}/status",
                                tenantA.professionalId()
                        )
                                .with(managerIdentity())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(
                                        mapper.writeValueAsString(
                                                Map.of(
                                                        "status",
                                                        newStatus
                                                )
                                        )
                                )
                )
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.status").value(newStatus)
                );
    }

    private void unpublishBoth() throws Exception {

        changeServiceVisibility(false);
        changeProfessionalVisibility(false);

        assertFalse(serviceVisible(tenantA));
        assertFalse(professionalVisible(tenantA));
    }

    private Instant serviceUpdatedAt() {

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

    private Instant professionalUpdatedAt() {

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

    private void assertCounts(
            Fixture fixture,
            int expected
    ) {

        assertEquals(
                expected,
                count("appointments", fixture)
        );

        assertEquals(
                expected,
                count("appointment_status_history", fixture)
        );

        assertEquals(
                expected,
                count("booking_idempotency", fixture)
        );
    }

    private int count(
            String table,
            Fixture fixture
    ) {

        // Nomes de tabelas internos e constantes.
        Integer result = jdbc.queryForObject(
                "SELECT COUNT(*) FROM " + table
                        + " WHERE tenant_id = ?",
                Integer.class,
                fixture.tenantId()
        );

        return result == null ? 0 : result;
    }
}
