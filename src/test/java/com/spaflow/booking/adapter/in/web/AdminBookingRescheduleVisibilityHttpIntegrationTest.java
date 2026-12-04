package com.spaflow.booking.adapter.in.web;

import com.spaflow.shared.support.CatalogVisibilityHttpIntegrationTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AdminBookingRescheduleVisibilityHttpIntegrationTest extends CatalogVisibilityHttpIntegrationTestSupport {

    private static final String BASE = "/api/v1/bookings";

    private static final String REASON = "Reagendamento administrativo de homologação";

    @BeforeEach
    void initializeBookingPermissions() {

        grantPermission(
                managerA,
                tenantA.tenantId(),
                "tenant.bookings.manage"
        );

        grantPermission(
                managerA,
                tenantA.tenantId(),
                "tenant.bookings.read"
        );
    }

    // =====================================================
    // RAD-01 — SERVIÇO DESPUBLICADO
    // =====================================================

    @Test
    void shouldRescheduleBookingWhenServiceIsUnpublished()
            throws Exception {

        UUID bookingId = createConfirmedBooking();

        unpublishService();

        assertSuccessfulReschedule(
                bookingId,
                destination()
        );

        assertThat(serviceVisible(tenantA))
                .isFalse();
    }

    // =====================================================
    // RAD-02 — PROFISSIONAL DESPUBLICADO
    // =====================================================

    @Test
    void shouldRescheduleBookingWhenProfessionalIsUnpublished()
            throws Exception {

        UUID bookingId = createConfirmedBooking();

        unpublishProfessional();

        assertSuccessfulReschedule(
                bookingId,
                destination()
        );

        assertThat(professionalVisible(tenantA))
                .isFalse();
    }

    // =====================================================
    // RAD-03 — AMBOS DESPUBLICADOS
    // =====================================================

    @Test
    void shouldRescheduleBookingWhenBothResourcesAreUnpublished()
            throws Exception {

        UUID bookingId = createConfirmedBooking();

        unpublishBoth();

        assertSuccessfulReschedule(
                bookingId,
                destination()
        );

        assertThat(serviceVisible(tenantA))
                .isFalse();

        assertThat(professionalVisible(tenantA))
                .isFalse();
    }

    // =====================================================
    // RAD-04 — PRESERVAÇÃO COMERCIAL
    // =====================================================

    @Test
    void shouldPreserveOriginalCommercialSnapshot()
            throws Exception {

        UUID bookingId = createConfirmedBooking();

        Map<String, Object> snapshotBefore =
                commercialSnapshot(bookingId);

        int updated = jdbc.update("""
                        UPDATE spa_services
                           SET name = ?,
                               duration_minutes = ?,
                               buffer_before_minutes = ?,
                               buffer_after_minutes = ?,
                               price = ?
                         WHERE tenant_id = ?
                           AND id = ?
                        """,
                "Serviço alterado após contratação",
                90,
                15,
                20,
                new java.math.BigDecimal("350.00"),
                tenantA.tenantId(),
                tenantA.serviceId()
        );

        assertThat(updated).isEqualTo(1);

        unpublishBoth();

        assertSuccessfulReschedule(
                bookingId,
                destination()
        );

        assertThat(commercialSnapshot(bookingId))
                .isEqualTo(snapshotBefore);
    }

    // =====================================================
    // RAD-05 — REVISÃO DA AGENDA
    // =====================================================

    @Test
    void shouldIncrementScheduleRevisionExactlyOnce()
            throws Exception {

        UUID bookingId = createConfirmedBooking();

        unpublishBoth();

        long revisionBefore =
                scheduleRevision(bookingId);

        assertSuccessfulReschedule(
                bookingId,
                destination()
        );

        assertThat(scheduleRevision(bookingId))
                .isEqualTo(revisionBefore + 1);
    }

    // =====================================================
    // RAD-06 — AUDITORIA ADMINISTRATIVA
    // =====================================================

    @Test
    void shouldRecordAdministrativeRescheduleHistory()
            throws Exception {

        UUID bookingId = createConfirmedBooking();

        unpublishBoth();

        Map<String, Object> before =
                bookingRow(bookingId);

        Instant requestedStart = destination();

        long historyBefore =
                rescheduleHistoryCount(bookingId);

        assertSuccessfulReschedule(
                bookingId,
                requestedStart
        );

        assertThat(rescheduleHistoryCount(bookingId))
                .isEqualTo(historyBefore + 1);

        Map<String, Object> history =
                jdbc.queryForMap("""
                                SELECT *
                                FROM appointment_reschedule_history
                                WHERE tenant_id = ?
                                  AND appointment_id = ?
                                ORDER BY changed_at DESC, id DESC
                                LIMIT 1
                                """,
                        tenantA.tenantId(),
                        bookingId
                );

        assertThat(history.get("actor_type"))
                .isEqualTo("ADMIN_USER");

        assertThat(history.get("changed_by"))
                .isEqualTo(managerA);

        assertThat(history.get("actor_customer_id"))
                .isNull();

        assertThat(history.get("reason"))
                .isEqualTo(REASON);

        assertThat(history.get("previous_start_at"))
                .isEqualTo(before.get("start_at"));

        assertThat(history.get("previous_end_at"))
                .isEqualTo(before.get("end_at"));

        assertThat(history.get("new_start_at"))
                .isEqualTo(Timestamp.from(requestedStart));

        assertThat(history.get("new_end_at"))
                .isEqualTo(
                        bookingRow(bookingId).get("end_at")
                );
    }

    // =====================================================
    // RAD-07 — DESTINO OCUPADO
    // =====================================================

    @Test
    void shouldRejectOccupiedDestinationAfterUnpublication()
            throws Exception {

        UUID bookingId = createConfirmedBooking();

        Instant requestedStart = destination();

        Fixture destinationFixture = new Fixture(
                tenantA.tenantId(),
                tenantA.slug(),
                tenantA.serviceId(),
                tenantA.professionalId(),
                requestedStart
        );

        UUID conflictingBookingId =
                createPublicBooking(destinationFixture)
                        .bookingId();

        assertThat(conflictingBookingId)
                .isNotEqualTo(bookingId);

        unpublishBoth();

        Map<String, Object> conflictingBefore =
                bookingRow(conflictingBookingId);

        assertRejectedReschedule(
                bookingId,
                requestedStart
        );

        assertThat(bookingRow(conflictingBookingId))
                .isEqualTo(conflictingBefore);
    }

    // =====================================================
    // RAD-08 — DESTINO BLOQUEADO
    // =====================================================

    @Test
    void shouldRejectBlockedDestinationAfterUnpublication()
            throws Exception {

        UUID bookingId = createConfirmedBooking();

        Instant requestedStart = destination();

        int inserted = jdbc.update("""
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
                Timestamp.from(requestedStart),
                Timestamp.from(
                        requestedStart.plus(
                                60,
                                ChronoUnit.MINUTES
                        )
                ),
                "Bloqueio de homologação"
        );

        assertThat(inserted).isEqualTo(1);

        unpublishBoth();

        assertRejectedReschedule(
                bookingId,
                requestedStart
        );
    }

    // ELO-01
    @Test
    void mustRejectRescheduleWhenServiceIsInactive()
            throws Exception {

        UUID bookingId = createConfirmedBooking();

        deactivateService();

        assertRejectedReschedule(
                bookingId,
                destination()
        );
    }

    // ELO-02
    @Test
    void mustRejectRescheduleWhenProfessionalIsInactive()
            throws Exception {

        UUID bookingId = createConfirmedBooking();

        deactivateProfessional();

        assertRejectedReschedule(
                bookingId,
                destination()
        );
    }

    // ELO-03
    @Test
    void mustRejectRescheduleWhenAssociationWasRemoved()
            throws Exception {

        UUID bookingId = createConfirmedBooking();

        removeAssociation();

        assertRejectedReschedule(
                bookingId,
                destination()
        );
    }

    // =====================================================
    // HELPERS — AGENDAMENTO
    // =====================================================

    private UUID createConfirmedBooking()
            throws Exception {

        UUID bookingId =
                createPublicBooking(tenantA)
                        .bookingId();

        mvc.perform(
                        patch(
                                BASE + "/{id}/confirm",
                                bookingId
                        )
                                .with(managerIdentity())
                )
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.status")
                                .value("CONFIRMED")
                );

        return bookingId;
    }

    private Instant destination() {

        return tenantA.start()
                .plus(2, ChronoUnit.HOURS);
    }

    private ResultActions reschedule(
            UUID bookingId,
            Instant requestedStart
    ) throws Exception {

        return mvc.perform(
                patch(
                        BASE + "/{id}/reschedule",
                        bookingId
                )
                        .with(managerIdentity())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(
                                mapper.writeValueAsString(
                                        Map.of(
                                                "start",
                                                requestedStart.toString(),
                                                "reason",
                                                REASON
                                        )
                                )
                        )
        );
    }

    private void assertSuccessfulReschedule(
            UUID bookingId,
            Instant requestedStart
    ) throws Exception {

        Map<String, Object> before =
                bookingRow(bookingId);

        Map<String, Object> snapshotBefore =
                commercialSnapshot(bookingId);

        long revisionBefore =
                scheduleRevision(bookingId);

        long historyBefore =
                rescheduleHistoryCount(bookingId);

        long statusHistoryBefore =
                statusHistoryCount(bookingId);

        int duration = ((Number) before.get(
                "duration_minutes_snapshot"
        )).intValue();

        int bufferBefore = ((Number) before.get(
                "buffer_before_minutes_snapshot"
        )).intValue();

        int bufferAfter = ((Number) before.get(
                "buffer_after_minutes_snapshot"
        )).intValue();

        Instant expectedEnd =
                requestedStart.plus(
                        duration,
                        ChronoUnit.MINUTES
                );

        Instant expectedOccupiedStart =
                requestedStart.minus(
                        bufferBefore,
                        ChronoUnit.MINUTES
                );

        Instant expectedOccupiedEnd =
                expectedEnd.plus(
                        bufferAfter,
                        ChronoUnit.MINUTES
                );

        reschedule(bookingId, requestedStart)
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.id")
                                .value(bookingId.toString())
                )
                .andExpect(
                        jsonPath("$.status")
                                .value("CONFIRMED")
                )
                .andExpect(
                        jsonPath("$.scheduleRevision")
                                .value(revisionBefore + 1)
                );

        Map<String, Object> after =
                bookingRow(bookingId);

        assertThat(after.get("start_at"))
                .isEqualTo(Timestamp.from(requestedStart));

        assertThat(after.get("end_at"))
                .isEqualTo(Timestamp.from(expectedEnd));

        assertThat(after.get("occupied_start_at"))
                .isEqualTo(
                        Timestamp.from(expectedOccupiedStart)
                );

        assertThat(after.get("occupied_end_at"))
                .isEqualTo(
                        Timestamp.from(expectedOccupiedEnd)
                );

        assertThat(after.get("status"))
                .isEqualTo(before.get("status"));

        assertThat(after.get("created_at"))
                .isEqualTo(before.get("created_at"));

        assertThat(after.get("expires_at"))
                .isEqualTo(before.get("expires_at"));

        assertThat(commercialSnapshot(bookingId))
                .isEqualTo(snapshotBefore);

        assertThat(scheduleRevision(bookingId))
                .isEqualTo(revisionBefore + 1);

        assertThat(rescheduleHistoryCount(bookingId))
                .isEqualTo(historyBefore + 1);

        assertThat(statusHistoryCount(bookingId))
                .isEqualTo(statusHistoryBefore);
    }

    private void assertRejectedReschedule(
            UUID bookingId,
            Instant requestedStart
    ) throws Exception {

        Map<String, Object> before =
                bookingRow(bookingId);

        long historyBefore =
                rescheduleHistoryCount(bookingId);

        long statusHistoryBefore =
                statusHistoryCount(bookingId);

        reschedule(bookingId, requestedStart)
                .andExpect(status().isConflict());

        assertThat(bookingRow(bookingId))
                .isEqualTo(before);

        assertThat(rescheduleHistoryCount(bookingId))
                .isEqualTo(historyBefore);

        assertThat(statusHistoryCount(bookingId))
                .isEqualTo(statusHistoryBefore);
    }

    // =====================================================
    // HELPERS — PUBLICAÇÃO
    // =====================================================

    private void unpublishService()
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
                                .content("""
                                        {
                                            "publicVisible": false
                                        }
                                        """)
                )
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.publicVisible")
                                .value(false)
                );

        assertThat(serviceVisible(tenantA))
                .isFalse();
    }

    private void unpublishProfessional()
            throws Exception {

        mvc.perform(
                        patch(
                                "/api/v1/professionals/{id}/visibility",
                                tenantA.professionalId()
                        )
                                .with(managerIdentity())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content("""
                                        {
                                            "publicVisible": false
                                        }
                                        """)
                )
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.publicVisible")
                                .value(false)
                );

        assertThat(professionalVisible(tenantA))
                .isFalse();
    }

    private void unpublishBoth()
            throws Exception {

        unpublishService();
        unpublishProfessional();
    }

    // =====================================================
    // HELPERS — PERSISTÊNCIA
    // =====================================================

    private Map<String, Object> bookingRow(
            UUID bookingId
    ) {

        return jdbc.queryForMap("""
                        SELECT *
                        FROM appointments
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                tenantA.tenantId(),
                bookingId
        );
    }

    private Map<String, Object> commercialSnapshot(
            UUID bookingId
    ) {

        return jdbc.queryForMap("""
                        SELECT
                            customer_id,
                            professional_id,
                            service_id,
                            service_name_snapshot,
                            duration_minutes_snapshot,
                            buffer_before_minutes_snapshot,
                            buffer_after_minutes_snapshot,
                            price_snapshot,
                            customer_message
                        FROM appointments
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                tenantA.tenantId(),
                bookingId
        );
    }

    private long scheduleRevision(
            UUID bookingId
    ) {

        return jdbc.queryForObject("""
                        SELECT schedule_revision
                        FROM appointments
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                Long.class,
                tenantA.tenantId(),
                bookingId
        );
    }

    private long rescheduleHistoryCount(
            UUID bookingId
    ) {

        return jdbc.queryForObject("""
                        SELECT COUNT(*)
                        FROM appointment_reschedule_history
                        WHERE tenant_id = ?
                          AND appointment_id = ?
                        """,
                Long.class,
                tenantA.tenantId(),
                bookingId
        );
    }

    private long statusHistoryCount(
            UUID bookingId
    ) {

        return jdbc.queryForObject("""
                        SELECT COUNT(*)
                        FROM appointment_status_history
                        WHERE tenant_id = ?
                          AND appointment_id = ?
                        """,
                Long.class,
                tenantA.tenantId(),
                bookingId
        );
    }

    private void deactivateService() throws Exception {

        mvc.perform(
                        patch(
                                "/api/v1/services/{id}/status",
                                tenantA.serviceId()
                        )
                                .with(managerIdentity())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content("""
                                        {
                                            "status": "INACTIVE"
                                        }
                                        """)
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status")
                        .value("INACTIVE"));
    }

    private void deactivateProfessional() throws Exception {

        mvc.perform(
                        patch(
                                "/api/v1/professionals/{id}/status",
                                tenantA.professionalId()
                        )
                                .with(managerIdentity())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content("""
                                        {
                                            "status": "INACTIVE"
                                        }
                                        """)
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status")
                        .value("INACTIVE"));
    }

    private void removeAssociation() {

        int removed = jdbc.update("""
                        DELETE FROM professional_services
                        WHERE tenant_id = ?
                          AND professional_id = ?
                          AND service_id = ?
                        """,
                tenantA.tenantId(),
                tenantA.professionalId(),
                tenantA.serviceId()
        );

        assertThat(removed).isEqualTo(1);
    }
}
