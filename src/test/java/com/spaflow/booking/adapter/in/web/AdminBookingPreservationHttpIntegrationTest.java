package com.spaflow.booking.adapter.in.web;

import com.spaflow.shared.support.CatalogVisibilityHttpIntegrationTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AdminBookingPreservationHttpIntegrationTest extends CatalogVisibilityHttpIntegrationTestSupport {

    private static final String BASE = "/api/v1/bookings";

    private enum CancellationCatalogMutation {

        SERVICE_DEACTIVATION,

        PROFESSIONAL_DEACTIVATION,

        ASSOCIATION_REMOVAL
    }

    @BeforeEach
    void initializeBookingPermissions() {

        grantPermission(
                managerA,
                tenantA.tenantId(),
                "tenant.bookings.read"
        );

        grantPermission(
                managerA,
                tenantA.tenantId(),
                "tenant.bookings.manage"
        );

        grantPermission(
                managerB,
                tenantB.tenantId(),
                "tenant.bookings.read"
        );

        grantPermission(
                managerB,
                tenantB.tenantId(),
                "tenant.bookings.manage"
        );

        grantPermission(
                readerA,
                tenantA.tenantId(),
                "tenant.bookings.read"
        );
    }

    // GER-01
    @Test
    void shouldReadPendingBookingAfterUnpublication()
            throws Exception {

        UUID bookingId = createBooking(false);

        unpublishBoth();

        Map<String, Object> before = bookingRow(bookingId);

        mvc.perform(
                        get(BASE + "/{id}", bookingId)
                                .with(managerIdentity())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id")
                        .value(bookingId.toString()))
                .andExpect(jsonPath("$.status")
                        .value("PENDING_CONFIRMATION"));

        assertThat(bookingRow(bookingId))
                .isEqualTo(before);
    }

    // GER-02
    @Test
    void shouldReadConfirmedBookingAfterUnpublication()
            throws Exception {

        UUID bookingId = createBooking(true);

        unpublishBoth();

        Map<String, Object> before = bookingRow(bookingId);

        mvc.perform(
                        get(BASE + "/{id}", bookingId)
                                .with(managerIdentity())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id")
                        .value(bookingId.toString()))
                .andExpect(jsonPath("$.status")
                        .value("CONFIRMED"));

        assertThat(bookingRow(bookingId))
                .isEqualTo(before);
    }

    // GER-03
    @Test
    void shouldListBookingAfterUnpublication()
            throws Exception {

        UUID bookingId = createBooking(true);

        unpublishBoth();

        mvc.perform(
                        get(BASE)
                                .with(managerIdentity())
                                .param(
                                        "professionalId",
                                        tenantA.professionalId()
                                                .toString()
                                )
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id")
                        .value(bookingId.toString()))
                .andExpect(jsonPath("$[0].status")
                        .value("CONFIRMED"));
    }

    // GER-04
    @Test
    void shouldConfirmBookingWithUnpublishedService()
            throws Exception {

        UUID bookingId = createBooking(false);

        unpublishService();

        assertTransition(
                bookingId,
                "confirm",
                "CONFIRMED"
        );
    }

    // GER-05
    @Test
    void shouldConfirmBookingWithUnpublishedProfessional()
            throws Exception {

        UUID bookingId = createBooking(false);

        unpublishProfessional();

        assertTransition(
                bookingId,
                "confirm",
                "CONFIRMED"
        );
    }

    // GER-06
    @Test
    void shouldConfirmBookingWithBothResourcesUnpublished()
            throws Exception {

        UUID bookingId = createBooking(false);

        unpublishBoth();

        assertTransition(
                bookingId,
                "confirm",
                "CONFIRMED"
        );
    }

    // GER-07
    @Test
    void shouldCancelPendingBookingAfterUnpublication()
            throws Exception {

        UUID bookingId = createBooking(false);

        unpublishBoth();

        assertTransition(
                bookingId,
                "cancel",
                "CANCELLED"
        );
    }

    // GER-08
    @Test
    void shouldCancelConfirmedBookingAfterUnpublication()
            throws Exception {

        UUID bookingId = createBooking(true);

        unpublishBoth();

        assertTransition(
                bookingId,
                "cancel",
                "CANCELLED"
        );
    }

    // GER-09
    @Test
    void shouldCompleteBookingAfterUnpublication()
            throws Exception {

        UUID bookingId = createBooking(true);

        moveBookingToPast(bookingId, 65);

        unpublishBoth();

        assertTransition(
                bookingId,
                "complete",
                "COMPLETED"
        );
    }

    // GER-10
    @Test
    void shouldMarkNoShowAfterUnpublication()
            throws Exception {

        UUID bookingId = createBooking(true);

        moveBookingToPast(bookingId, 30);

        unpublishBoth();

        assertTransition(
                bookingId,
                "no-show",
                "NO_SHOW"
        );
    }

    // GER-11
    @Test
    void mustRejectEarlyCompletionAfterUnpublication()
            throws Exception {

        UUID bookingId = createBooking(true);

        unpublishBoth();

        assertRejectedTransition(
                bookingId,
                "complete"
        );
    }

    // GER-12
    @Test
    void mustRejectEarlyNoShowAfterUnpublication()
            throws Exception {

        UUID bookingId = createBooking(true);

        unpublishBoth();

        assertRejectedTransition(
                bookingId,
                "no-show"
        );
    }

    // GER-13
    @Test
    void readerMustNotManageUnpublishedBooking()
            throws Exception {

        UUID bookingId = createBooking(false);

        unpublishBoth();

        Map<String, Object> before = bookingRow(bookingId);

        long historyBefore = historyCount(bookingId);

        // Controle positivo: usuário pode consultar.
        mvc.perform(
                        get(BASE + "/{id}", bookingId)
                                .with(readerIdentity())
                )
                .andExpect(status().isOk());

        // Mas não pode confirmar.
        mvc.perform(
                        patch(BASE + "/{id}/confirm", bookingId)
                                .with(readerIdentity())
                )
                .andExpect(status().isForbidden());

        assertThat(bookingRow(bookingId))
                .isEqualTo(before);

        assertThat(historyCount(bookingId))
                .isEqualTo(historyBefore);
    }

    // GER-14
    @Test
    void foreignManagerMustNotManageUnpublishedBooking()
            throws Exception {

        UUID bookingId = createBooking(false);

        unpublishBoth();

        Map<String, Object> before = bookingRow(bookingId);

        long historyBefore = historyCount(bookingId);

        mvc.perform(
                        patch(BASE + "/{id}/confirm", bookingId)
                                .with(identity(
                                        managerB,
                                        tenantB.tenantId()
                                ))
                )
                .andExpect(status().isNotFound());

        assertThat(bookingRow(bookingId))
                .isEqualTo(before);

        assertThat(historyCount(bookingId))
                .isEqualTo(historyBefore);
    }

    @ParameterizedTest
    @CsvSource({
            "false, SERVICE_DEACTIVATION",
            "false, PROFESSIONAL_DEACTIVATION",
            "false, ASSOCIATION_REMOVAL",
            "true, SERVICE_DEACTIVATION",
            "true, PROFESSIONAL_DEACTIVATION",
            "true, ASSOCIATION_REMOVAL"
    })
    void shouldCancelBookingAfterOperationalEligibilityLoss(
            boolean confirmed,
            CancellationCatalogMutation mutation
    ) throws Exception {

        UUID bookingId = createBooking(confirmed);

        assertThat(
                cancellationPhysicalOccupancyCount(bookingId)
        ).isEqualTo(1L);

        assertThat(
                cancellationLogicalOccupancyCount(bookingId)
        ).isEqualTo(1L);

        Map<String, Object> beforeMutation =
                bookingRow(bookingId);

        long historyBeforeMutation =
                historyCount(bookingId);

        applyCancellationCatalogMutation(mutation);

        assertCancellationCatalogMutation(mutation);

        assertThat(bookingRow(bookingId))
                .isEqualTo(beforeMutation);

        assertThat(historyCount(bookingId))
                .isEqualTo(historyBeforeMutation);

        assertThat(
                cancellationPhysicalOccupancyCount(bookingId)
        ).isEqualTo(1L);

        assertThat(
                cancellationLogicalOccupancyCount(bookingId)
        ).isEqualTo(1L);

        assertTransition(
                bookingId,
                "cancel",
                "CANCELLED"
        );

        assertThat(
                cancellationPhysicalOccupancyCount(bookingId)
        ).isZero();

        assertThat(
                cancellationLogicalOccupancyCount(bookingId)
        ).isZero();

        assertCancellationCatalogMutation(mutation);

        assertThat(historyCount(bookingId))
                .isEqualTo(historyBeforeMutation + 1);
    }

    // =====================================================
    // CRIAÇÃO E TRANSIÇÕES
    // =====================================================

    private UUID createBooking(boolean confirmed)
            throws Exception {

        UUID bookingId = createPublicBooking(tenantA)
                .bookingId();

        if (confirmed) {

            transition(bookingId, "confirm")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status")
                            .value("CONFIRMED"));
        }

        return bookingId;
    }

    private ResultActions transition(
            UUID bookingId,
            String operation
    ) throws Exception {

        return mvc.perform(
                patch(
                        BASE + "/{id}/" + operation,
                        bookingId
                ).with(managerIdentity())
        );
    }

    private void assertTransition(
            UUID bookingId,
            String operation,
            String expectedStatus
    ) throws Exception {

        Map<String, Object> before =
                bookingRow(bookingId);

        Map<String, Object> snapshotBefore =
                commercialSnapshot(bookingId);

        long historyBefore =
                historyCount(bookingId);

        transition(bookingId, operation)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id")
                        .value(bookingId.toString()))
                .andExpect(jsonPath("$.status")
                        .value(expectedStatus));

        Map<String, Object> after =
                bookingRow(bookingId);

        assertThat(after.get("status"))
                .isEqualTo(expectedStatus);

        assertThat(after.get("start_at"))
                .isEqualTo(before.get("start_at"));

        assertThat(after.get("end_at"))
                .isEqualTo(before.get("end_at"));

        assertThat(after.get("occupied_start_at"))
                .isEqualTo(before.get("occupied_start_at"));

        assertThat(after.get("occupied_end_at"))
                .isEqualTo(before.get("occupied_end_at"));

        assertThat(after.get("schedule_revision"))
                .isEqualTo(before.get("schedule_revision"));

        assertThat(commercialSnapshot(bookingId))
                .isEqualTo(snapshotBefore);

        assertThat(historyCount(bookingId))
                .isEqualTo(historyBefore + 1);

        assertLastHistory(
                bookingId,
                before.get("status").toString(),
                expectedStatus
        );
    }

    private void assertRejectedTransition(
            UUID bookingId,
            String operation
    ) throws Exception {

        Map<String, Object> before =
                bookingRow(bookingId);

        long historyBefore =
                historyCount(bookingId);

        transition(bookingId, operation)
                .andExpect(status().isConflict());

        assertThat(bookingRow(bookingId))
                .isEqualTo(before);

        assertThat(historyCount(bookingId))
                .isEqualTo(historyBefore);
    }

    // =====================================================
    // PUBLICAÇÃO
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
                .andExpect(jsonPath("$.publicVisible")
                        .value(false));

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
                .andExpect(jsonPath("$.publicVisible")
                        .value(false));

        assertThat(professionalVisible(tenantA))
                .isFalse();
    }

    private void unpublishBoth()
            throws Exception {

        unpublishService();
        unpublishProfessional();
    }

    // =====================================================
    // PREPARAÇÃO TEMPORAL
    // =====================================================

    private void moveBookingToPast(
            UUID bookingId,
            int minutesSinceStart
    ) {

        Map<String, Object> current =
                bookingRow(bookingId);

        assertThat(current.get("status"))
                .isEqualTo("CONFIRMED");

        int duration = ((Number) current.get(
                "duration_minutes_snapshot"
        )).intValue();

        int bufferBefore = ((Number) current.get(
                "buffer_before_minutes_snapshot"
        )).intValue();

        int bufferAfter = ((Number) current.get(
                "buffer_after_minutes_snapshot"
        )).intValue();

        Instant now = jdbc.queryForObject(
                "SELECT clock_timestamp()",
                Timestamp.class
        ).toInstant().truncatedTo(ChronoUnit.MICROS);

        Instant start = now.minus(
                minutesSinceStart,
                ChronoUnit.MINUTES
        );

        Instant end = start.plus(
                duration,
                ChronoUnit.MINUTES
        );

        Instant occupiedStart = start.minus(
                bufferBefore,
                ChronoUnit.MINUTES
        );

        Instant occupiedEnd = end.plus(
                bufferAfter,
                ChronoUnit.MINUTES
        );

        int updated = jdbc.update("""
                        UPDATE appointments
                           SET start_at = ?,
                               end_at = ?,
                               occupied_start_at = ?,
                               occupied_end_at = ?,
                               updated_at = clock_timestamp()
                         WHERE tenant_id = ?
                           AND id = ?
                           AND status = 'CONFIRMED'
                        """,
                Timestamp.from(start),
                Timestamp.from(end),
                Timestamp.from(occupiedStart),
                Timestamp.from(occupiedEnd),
                tenantA.tenantId(),
                bookingId
        );

        assertThat(updated).isEqualTo(1);
    }

    // =====================================================
    // CONSULTAS DE INTEGRIDADE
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
                            price_snapshot
                        FROM appointments
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                tenantA.tenantId(),
                bookingId
        );
    }

    private long historyCount(UUID bookingId) {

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

    private void assertLastHistory(
            UUID bookingId,
            String previousStatus,
            String newStatus
    ) {

        Map<String, Object> history =
                jdbc.queryForMap("""
                                SELECT
                                    previous_status,
                                    new_status,
                                    changed_by,
                                    actor_type,
                                    actor_customer_id
                                FROM appointment_status_history
                                WHERE tenant_id = ?
                                  AND appointment_id = ?
                                ORDER BY changed_at DESC, id DESC
                                LIMIT 1
                                """,
                        tenantA.tenantId(),
                        bookingId
                );

        assertThat(history.get("previous_status"))
                .isEqualTo(previousStatus);

        assertThat(history.get("new_status"))
                .isEqualTo(newStatus);

        assertThat(history.get("changed_by"))
                .isEqualTo(managerA);

        assertThat(history.get("actor_type"))
                .isEqualTo("ADMIN_USER");

        assertThat(history.get("actor_customer_id"))
                .isNull();
    }

    private void applyCancellationCatalogMutation(
            CancellationCatalogMutation mutation
    ) throws Exception {

        switch (mutation) {

            case SERVICE_DEACTIVATION -> {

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

            case PROFESSIONAL_DEACTIVATION -> {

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

            case ASSOCIATION_REMOVAL -> {

                mvc.perform(
                                org.springframework.test.web.servlet
                                        .request.MockMvcRequestBuilders.delete(
                                                "/api/v1/professionals/{id}/services/{serviceId}",
                                                tenantA.professionalId(),
                                                tenantA.serviceId()
                                        )
                                        .with(managerIdentity())
                        )
                        .andExpect(status().is2xxSuccessful());
            }
        }
    }

    private void assertCancellationCatalogMutation(
            CancellationCatalogMutation mutation
    ) {

        switch (mutation) {

            case SERVICE_DEACTIVATION -> {

                String serviceStatus = jdbc.queryForObject(
                        """
                        SELECT status
                        FROM spa_services
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                        String.class,
                        tenantA.tenantId(),
                        tenantA.serviceId()
                );

                assertThat(serviceStatus)
                        .isEqualTo("INACTIVE");
            }

            case PROFESSIONAL_DEACTIVATION -> {

                String professionalStatus = jdbc.queryForObject(
                        """
                        SELECT status
                        FROM professionals
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                        String.class,
                        tenantA.tenantId(),
                        tenantA.professionalId()
                );

                assertThat(professionalStatus)
                        .isEqualTo("INACTIVE");
            }

            case ASSOCIATION_REMOVAL -> {

                Long associations = jdbc.queryForObject(
                        """
                        SELECT COUNT(*)
                        FROM professional_services
                        WHERE tenant_id = ?
                          AND professional_id = ?
                          AND service_id = ?
                        """,
                        Long.class,
                        tenantA.tenantId(),
                        tenantA.professionalId(),
                        tenantA.serviceId()
                );

                assertThat(associations)
                        .isZero();
            }
        }
    }

    private long cancellationPhysicalOccupancyCount(
            UUID bookingId
    ) {

        Long count = jdbc.queryForObject(
                """
                SELECT COUNT(*)
                FROM appointments
                WHERE tenant_id = ?
                  AND id = ?
                  AND status IN (
                      'PENDING_CONFIRMATION',
                      'CONFIRMED',
                      'COMPLETED'
                  )
                """,
                Long.class,
                tenantA.tenantId(),
                bookingId
        );

        return java.util.Objects.requireNonNull(count);
    }

    private long cancellationLogicalOccupancyCount(
            UUID bookingId
    ) {

        Long count = jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                        FROM appointments
                        WHERE tenant_id = ?
                          AND id = ?
                          AND (
                              status IN (
                                  'CONFIRMED',
                                  'COMPLETED'
                              )
                              OR (
                                  status = 'PENDING_CONFIRMATION'
                                  AND expires_at > statement_timestamp()
                              )
                          )
                        """,
                Long.class,
                tenantA.tenantId(),
                bookingId
        );

        return java.util.Objects.requireNonNull(count);
    }
}
