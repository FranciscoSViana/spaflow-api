
package com.spaflow.booking.adapter.in.web;

import com.spaflow.booking.application.port.out.PublicBookingAccessTokenRepositoryPort;
import com.spaflow.booking.application.usecase.PublicBookingAccessTokenCryptoService;
import com.spaflow.booking.domain.model.PublicBookingAccessToken;
import com.spaflow.shared.support.CatalogVisibilityHttpIntegrationTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@TestPropertySource(properties = {
        "spaflow.security.rate-limit.policies[BOOKING_ACCESS_RESCHEDULE_IP].limit=30",
        "spaflow.security.rate-limit.policies[BOOKING_ACCESS_RESCHEDULE_IP].window=PT1H",
        "spaflow.security.rate-limit.policies[BOOKING_ACCESS_RESCHEDULE_BOOKING].limit=20",
        "spaflow.security.rate-limit.policies[BOOKING_ACCESS_RESCHEDULE_BOOKING].window=PT1H"
})
class PublicBookingRescheduleVisibilityHttpIntegrationTest extends CatalogVisibilityHttpIntegrationTestSupport {

    private static final String REASON = "Reagendamento publico apos despublicacao";

    @Autowired
    private PublicBookingAccessTokenRepositoryPort tokens;

    @Autowired
    private PublicBookingAccessTokenCryptoService crypto;

    private PublicBookingFixture booking;

    private Instant originalStart;

    private Instant destination;

    private String token;

    @BeforeEach
    void prepareBooking() throws Exception {

        grantPermission(
                managerA,
                tenantA.tenantId(),
                "tenant.bookings.manage"
        );

        booking = createPublicBooking(tenantA);

        originalStart = tenantA.start();

        destination = originalStart.plus(
                2,
                ChronoUnit.HOURS
        );

        token = issueValidToken();
    }

    // =====================================================
    // RPU-01 — SERVIÇO DESPUBLICADO
    // =====================================================

    @Test
    void shouldRescheduleWhenServiceIsUnpublished()
            throws Exception {

        confirmBooking();

        unpublishService();

        assertSuccessfulReschedule("CONFIRMED");

        assertThat(serviceVisible(tenantA))
                .isFalse();
    }

    // =====================================================
    // RPU-02 — PROFISSIONAL DESPUBLICADO
    // =====================================================

    @Test
    void shouldRescheduleWhenProfessionalIsUnpublished()
            throws Exception {

        confirmBooking();

        unpublishProfessional();

        assertSuccessfulReschedule("CONFIRMED");

        assertThat(professionalVisible(tenantA))
                .isFalse();
    }

    // =====================================================
    // RPU-03 — AMBOS DESPUBLICADOS
    // =====================================================

    @Test
    void shouldRescheduleWhenBothResourcesAreUnpublished()
            throws Exception {

        confirmBooking();

        unpublishBoth();

        assertSuccessfulReschedule("CONFIRMED");

        assertThat(serviceVisible(tenantA))
                .isFalse();

        assertThat(professionalVisible(tenantA))
                .isFalse();
    }

    // =====================================================
    // RPU-04 — RESERVA PENDENTE
    // =====================================================

    @Test
    void shouldPreservePendingBookingExpiration()
            throws Exception {

        Object expirationBefore =
                bookingRow().get("expires_at");

        assertThat(expirationBefore)
                .isNotNull();

        unpublishBoth();

        assertSuccessfulReschedule(
                "PENDING_CONFIRMATION"
        );

        assertThat(bookingRow().get("expires_at"))
                .isEqualTo(expirationBefore);
    }

    // =====================================================
    // RPU-05 — SNAPSHOT COMERCIAL
    // =====================================================

    @Test
    void shouldPreserveOriginalCommercialSnapshot()
            throws Exception {

        confirmBooking();

        Map<String, Object> before =
                commercialSnapshot();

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
                "Servico alterado apos contratacao",
                90,
                15,
                20,
                new BigDecimal("350.00"),
                tenantA.tenantId(),
                tenantA.serviceId()
        );

        assertThat(updated).isEqualTo(1);

        unpublishBoth();

        assertSuccessfulReschedule("CONFIRMED");

        assertThat(commercialSnapshot())
                .isEqualTo(before);
    }

    // =====================================================
    // RPU-06 — HISTÓRICO DO CLIENTE
    // =====================================================

    @Test
    void shouldRecordPublicCustomerAsRescheduleActor()
            throws Exception {

        confirmBooking();

        unpublishBoth();

        Map<String, Object> before =
                bookingRow();

        assertSuccessfulReschedule("CONFIRMED");

        Map<String, Object> history =
                jdbc.queryForMap("""
                                SELECT *
                                FROM appointment_reschedule_history
                                WHERE tenant_id = ?
                                  AND appointment_id = ?
                                """,
                        booking.tenantId(),
                        booking.bookingId()
                );

        assertThat(history.get("actor_type"))
                .isEqualTo("PUBLIC_CUSTOMER");

        assertThat(history.get("actor_customer_id"))
                .isEqualTo(before.get("customer_id"));

        assertThat(history.get("changed_by"))
                .isNull();

        assertThat(history.get("reason"))
                .isEqualTo(REASON);

        assertThat(history.get("previous_start_at"))
                .isEqualTo(before.get("start_at"));

        assertThat(history.get("previous_end_at"))
                .isEqualTo(before.get("end_at"));

        assertThat(history.get("new_start_at"))
                .isEqualTo(Timestamp.from(destination));

        assertThat(history.get("new_end_at"))
                .isEqualTo(bookingRow().get("end_at"));
    }

    // =====================================================
    // RPU-07 — IDEMPOTÊNCIA
    // =====================================================

    @Test
    void shouldReplayRescheduleAfterUnpublication()
            throws Exception {

        confirmBooking();

        UUID key = UUID.randomUUID();

        reschedule(
                key,
                originalStart,
                0L,
                destination
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.replayed")
                        .value(false))
                .andExpect(jsonPath("$.scheduleRevision")
                        .value(1));

        unpublishBoth();

        Map<String, Object> beforeReplay =
                bookingRow();

        Map<String, Object> storedResult =
                idempotencyRow(key);

        reschedule(
                key,
                originalStart,
                0L,
                destination
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.replayed")
                        .value(true))
                .andExpect(jsonPath("$.scheduleRevision")
                        .value(1))
                .andExpect(jsonPath("$.start")
                        .value(destination.toString()));

        assertThat(bookingRow())
                .isEqualTo(beforeReplay);

        assertThat(idempotencyRow(key))
                .isEqualTo(storedResult);

        assertThat(rescheduleHistoryCount())
                .isEqualTo(1);

        assertThat(idempotencyCount())
                .isEqualTo(1);
    }

    // =====================================================
    // RPU-08 — REVISÃO DESATUALIZADA
    // =====================================================

    @Test
    void shouldRejectStaleScheduleRevision()
            throws Exception {

        confirmBooking();

        unpublishBoth();

        assertSuccessfulReschedule("CONFIRMED");

        Map<String, Object> before =
                bookingRow();

        reschedule(
                UUID.randomUUID(),
                destination,
                0L,
                destination.plus(
                        1,
                        ChronoUnit.HOURS
                )
        ).andExpect(status().isConflict());

        assertThat(bookingRow())
                .isEqualTo(before);

        assertThat(rescheduleHistoryCount())
                .isEqualTo(1);

        assertThat(idempotencyCount())
                .isEqualTo(1);
    }

    // =====================================================
    // RPU-09 — DESTINO OCUPADO
    // =====================================================

    @Test
    void shouldRejectOccupiedDestination()
            throws Exception {

        confirmBooking();

        Fixture conflictingFixture = new Fixture(
                tenantA.tenantId(),
                tenantA.slug(),
                tenantA.serviceId(),
                tenantA.professionalId(),
                destination
        );

        PublicBookingFixture conflicting =
                createPublicBooking(conflictingFixture);

        Map<String, Object> conflictingBefore =
                bookingRow(conflicting);

        unpublishBoth();

        assertRejectedReschedule();

        assertThat(bookingRow(conflicting))
                .isEqualTo(conflictingBefore);
    }

    // =====================================================
    // RPU-10 — DESTINO BLOQUEADO
    // =====================================================

    @Test
    void shouldRejectBlockedDestination()
            throws Exception {

        confirmBooking();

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
                Timestamp.from(destination),
                Timestamp.from(
                        destination.plusSeconds(3600)
                ),
                "Bloqueio de homologacao"
        );

        assertThat(inserted).isEqualTo(1);

        unpublishBoth();

        assertRejectedReschedule();
    }

    // =====================================================
    // RPU-11 — DISPONIBILIDADE PARA REAGENDAMENTO
    // =====================================================

    @Test
    void shouldPreserveRescheduleAvailability()
            throws Exception {

        confirmBooking();

        String before = readAvailability();

        unpublishBoth();

        String after = readAvailability();

        assertThat(mapper.readTree(after))
                .isEqualTo(mapper.readTree(before));

        var slots = mapper.readTree(after)
                .get("days")
                .get(0)
                .get("slots");

        boolean destinationFound = false;

        for (var slot : slots) {

            Instant start = java.time.OffsetDateTime
                    .parse(
                            slot.get("start")
                                    .stringValue()
                    )
                    .toInstant();

            if (start.equals(destination)) {
                destinationFound = true;
                break;
            }
        }

        assertThat(destinationFound)
                .isTrue();

        assertThat(rescheduleHistoryCount())
                .isZero();

        assertThat(idempotencyCount())
                .isZero();
    }

    // =====================================================
    // RPU-12 — AUSÊNCIA DE TOKEN
    // =====================================================

    @Test
    void shouldRejectRescheduleWithoutAccessToken()
            throws Exception {

        confirmBooking();

        unpublishBoth();

        Map<String, Object> before =
                bookingRow();

        mvc.perform(
                        post(baseUrl() + "/reschedule")
                                .header(
                                        "Idempotency-Key",
                                        UUID.randomUUID().toString()
                                )
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(
                                        mapper.writeValueAsString(
                                                requestBody(
                                                        originalStart,
                                                        0L,
                                                        destination
                                                )
                                        )
                                )
                )
                .andExpect(status().isUnauthorized());

        assertThat(bookingRow())
                .isEqualTo(before);

        assertThat(rescheduleHistoryCount())
                .isZero();

        assertThat(idempotencyCount())
                .isZero();
    }

    // ELO-04
    @Test
    void mustRejectPublicRescheduleWhenServiceIsInactive()
            throws Exception {

        confirmBooking();

        deactivateService();

        assertRejectedReschedule();
    }

    // ELO-05
    @Test
    void mustRejectPublicRescheduleWhenProfessionalIsInactive()
            throws Exception {

        confirmBooking();

        deactivateProfessional();

        assertRejectedReschedule();
    }

    // ELO-06
    @Test
    void mustRejectPublicRescheduleWhenAssociationWasRemoved()
            throws Exception {

        confirmBooking();

        removeAssociation();

        assertRejectedReschedule();
    }

    // ELO-07
    @Test
    void mustRejectAvailabilityWhenServiceIsInactive()
            throws Exception {

        confirmBooking();

        deactivateService();

        assertUnavailableForReschedule();
    }

    // ELO-08
    @Test
    void mustRejectAvailabilityWhenProfessionalIsInactive()
            throws Exception {

        confirmBooking();

        deactivateProfessional();

        assertUnavailableForReschedule();
    }

    // ELO-09
    @Test
    void mustRejectAvailabilityWhenAssociationWasRemoved()
            throws Exception {

        confirmBooking();

        removeAssociation();

        assertUnavailableForReschedule();
    }

    // =====================================================
    // ACT-01 — RECURSOS ATIVOS E PUBLICADOS
    // =====================================================

    @Test
    void shouldExposeBothActionsWhenResourcesAreEligible()
            throws Exception {

        confirmBooking();

        assertPublicActions(true, true);
    }

    // =====================================================
    // ACT-02 — SERVIÇO DESPUBLICADO
    // =====================================================

    @Test
    void shouldPreserveActionsWhenServiceIsUnpublished()
            throws Exception {

        confirmBooking();

        unpublishService();

        assertPublicActions(true, true);

        assertThat(serviceVisible(tenantA))
                .isFalse();
    }

    // =====================================================
    // ACT-03 — PROFISSIONAL DESPUBLICADO
    // =====================================================

    @Test
    void shouldPreserveActionsWhenProfessionalIsUnpublished()
            throws Exception {

        confirmBooking();

        unpublishProfessional();

        assertPublicActions(true, true);

        assertThat(professionalVisible(tenantA))
                .isFalse();
    }

    // =====================================================
    // ACT-04 — AMBOS DESPUBLICADOS
    // =====================================================

    @Test
    void shouldPreserveActionsWhenBothResourcesAreUnpublished()
            throws Exception {

        confirmBooking();

        unpublishBoth();

        assertPublicActions(true, true);

        assertThat(serviceVisible(tenantA))
                .isFalse();

        assertThat(professionalVisible(tenantA))
                .isFalse();
    }

    // =====================================================
    // ACT-05 — SERVIÇO INATIVO
    // =====================================================

    @Test
    void shouldDisableOnlyRescheduleActionWhenServiceIsInactive()
            throws Exception {

        confirmBooking();

        assertPublicActions(true, true);

        deactivateService();

        assertPublicActions(true, false);
    }

    // =====================================================
    // ACT-06 — PROFISSIONAL INATIVO
    // =====================================================

    @Test
    void shouldDisableOnlyRescheduleActionWhenProfessionalIsInactive()
            throws Exception {

        confirmBooking();

        assertPublicActions(true, true);

        deactivateProfessional();

        assertPublicActions(true, false);
    }

    // =====================================================
    // ACT-07 — ASSOCIAÇÃO REMOVIDA
    // =====================================================

    @Test
    void shouldDisableOnlyRescheduleActionWhenAssociationIsRemoved()
            throws Exception {

        confirmBooking();

        assertPublicActions(true, true);

        removeAssociation();

        assertPublicActions(true, false);
    }

    // =====================================================
    // ACT-08 — REATIVAÇÃO DO SERVIÇO
    // =====================================================

    @Test
    void shouldRestoreRescheduleActionWhenServiceIsReactivated()
            throws Exception {

        confirmBooking();

        unpublishService();

        deactivateService();

        assertPublicActions(true, false);

        reactivateService();

        assertPublicActions(true, true);

        // A reativação não deve republicar o serviço.
        assertThat(serviceVisible(tenantA))
                .isFalse();
    }

    // =====================================================
    // ACT-09 — REATIVAÇÃO DO PROFISSIONAL
    // =====================================================

    @Test
    void shouldRestoreRescheduleActionWhenProfessionalIsReactivated()
            throws Exception {

        confirmBooking();

        unpublishProfessional();

        deactivateProfessional();

        assertPublicActions(true, false);

        reactivateProfessional();

        assertPublicActions(true, true);

        // A reativação não deve republicar o profissional.
        assertThat(professionalVisible(tenantA))
                .isFalse();
    }

    // =====================================================
    // ACT-10 — RESTABELECIMENTO DA ASSOCIAÇÃO
    // =====================================================

    @Test
    void shouldRestoreRescheduleActionWhenAssociationIsRestored()
            throws Exception {

        confirmBooking();

        unpublishBoth();

        removeAssociation();

        assertPublicActions(true, false);

        restoreAssociation();

        assertPublicActions(true, true);

        assertThat(serviceVisible(tenantA))
                .isFalse();

        assertThat(professionalVisible(tenantA))
                .isFalse();
    }

    @Test
    void shouldReplayOriginalResultAfterServiceDeactivation()
            throws Exception {

        assertReplayAfterEligibilityLoss(
                this::deactivateService
        );
    }

    @Test
    void shouldReplayOriginalResultAfterProfessionalDeactivation()
            throws Exception {

        assertReplayAfterEligibilityLoss(
                this::deactivateProfessional
        );
    }

    @Test
    void shouldReplayOriginalResultAfterAssociationRemoval()
            throws Exception {

        assertReplayAfterEligibilityLoss(
                this::removeAssociation
        );
    }

    @Test
    void shouldRejectDifferentPayloadWithSameKeyAfterDeactivation()
            throws Exception {

        confirmBooking();

        UUID key = UUID.randomUUID();

        reschedule(
                key,
                originalStart,
                0L,
                destination
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.replayed")
                        .value(false));

        deactivateService();

        Map<String, Object> before = bookingRow();

        Map<String, Object> stored = idempotencyRow(key);

        long historyBefore = rescheduleHistoryCount();

        long statusHistoryBefore = statusHistoryCount();

        long idempotencyBefore = idempotencyCount();

        reschedule(
                key,
                originalStart,
                0L,
                destination.plus(1, ChronoUnit.HOURS)
        )
                .andExpect(status().isConflict());

        assertThat(bookingRow())
                .isEqualTo(before);

        assertThat(idempotencyRow(key))
                .isEqualTo(stored);

        assertThat(rescheduleHistoryCount())
                .isEqualTo(historyBefore);

        assertThat(statusHistoryCount())
                .isEqualTo(statusHistoryBefore);

        assertThat(idempotencyCount())
                .isEqualTo(idempotencyBefore);
    }

    @Test
    void shouldRejectNewIdempotencyKeyAfterServiceDeactivation()
            throws Exception {

        confirmBooking();

        UUID originalKey = UUID.randomUUID();

        reschedule(
                originalKey,
                originalStart,
                0L,
                destination
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.scheduleRevision")
                        .value(1));

        deactivateService();

        Map<String, Object> before = bookingRow();

        Map<String, Object> stored =
                idempotencyRow(originalKey);

        long historyBefore = rescheduleHistoryCount();

        long statusHistoryBefore = statusHistoryCount();

        long idempotencyBefore = idempotencyCount();

        reschedule(
                UUID.randomUUID(),
                destination,
                1L,
                destination.plus(1, ChronoUnit.HOURS)
        )
                .andExpect(status().isConflict());

        assertThat(bookingRow())
                .isEqualTo(before);

        assertThat(idempotencyRow(originalKey))
                .isEqualTo(stored);

        assertThat(rescheduleHistoryCount())
                .isEqualTo(historyBefore);

        assertThat(statusHistoryCount())
                .isEqualTo(statusHistoryBefore);

        assertThat(idempotencyCount())
                .isEqualTo(idempotencyBefore);
    }

    @Test
    void shouldAllowRetryWithSameKeyAfterEligibilityIsRestored()
            throws Exception {

        confirmBooking();

        unpublishBoth();

        deactivateService();

        UUID key = UUID.randomUUID();

        Map<String, Object> before = bookingRow();

        long historyBefore = rescheduleHistoryCount();

        long statusHistoryBefore = statusHistoryCount();

        long idempotencyBefore = idempotencyCount();

        reschedule(
                key,
                originalStart,
                0L,
                destination
        )
                .andExpect(status().isConflict());

        assertThat(bookingRow())
                .isEqualTo(before);

        assertThat(rescheduleHistoryCount())
                .isEqualTo(historyBefore);

        assertThat(idempotencyCount())
                .isEqualTo(idempotencyBefore);

        reactivateService();

        reschedule(
                key,
                originalStart,
                0L,
                destination
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.replayed")
                        .value(false))
                .andExpect(jsonPath("$.scheduleRevision")
                        .value(1))
                .andExpect(jsonPath("$.start")
                        .value(destination.toString()));

        assertThat(rescheduleHistoryCount())
                .isEqualTo(historyBefore + 1);

        assertThat(statusHistoryCount())
                .isEqualTo(statusHistoryBefore);

        assertThat(idempotencyCount())
                .isEqualTo(idempotencyBefore + 1);

        assertThat(serviceVisible(tenantA))
                .isFalse();

        assertThat(professionalVisible(tenantA))
                .isFalse();

        reschedule(
                key,
                originalStart,
                0L,
                destination
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.replayed")
                        .value(true))
                .andExpect(jsonPath("$.scheduleRevision")
                        .value(1));

        assertThat(rescheduleHistoryCount())
                .isEqualTo(historyBefore + 1);

        assertThat(idempotencyCount())
                .isEqualTo(idempotencyBefore + 1);
    }

    // =====================================================
    // HELPERS — TOKEN
    // =====================================================

    private String issueValidToken() {

        Instant now = Instant.now();

        String rawToken = crypto.generateToken();

        transactions.executeWithoutResult(status ->
                tokens.save(
                        new PublicBookingAccessToken(
                                UUID.randomUUID(),
                                booking.tenantId(),
                                booking.bookingId(),
                                crypto.hashToken(rawToken),
                                now.minusSeconds(1),
                                now.plusSeconds(1800),
                                null
                        )
                )
        );

        return rawToken;
    }

    // =====================================================
    // HELPERS — REQUISIÇÕES
    // =====================================================

    private String baseUrl() {

        return "/api/v1/public/"
                + booking.slug()
                + "/bookings/"
                + booking.bookingId();
    }

    private Map<String, Object> requestBody(
            Instant expectedStart,
            long expectedRevision,
            Instant newStart
    ) {

        return Map.of(
                "expectedStart",
                expectedStart.toString(),
                "expectedScheduleRevision",
                expectedRevision,
                "start",
                newStart.toString(),
                "reason",
                REASON
        );
    }

    private ResultActions reschedule(
            UUID key,
            Instant expectedStart,
            long expectedRevision,
            Instant newStart
    ) throws Exception {

        return mvc.perform(
                post(baseUrl() + "/reschedule")
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                "Bearer " + token
                        )
                        .header(
                                "Idempotency-Key",
                                key.toString()
                        )
                        .contentType(
                                MediaType.APPLICATION_JSON
                        )
                        .content(
                                mapper.writeValueAsString(
                                        requestBody(
                                                expectedStart,
                                                expectedRevision,
                                                newStart
                                        )
                                )
                        )
        );
    }

    private String readAvailability()
            throws Exception {

        LocalDate date = originalStart
                .atZone(ZONE)
                .toLocalDate();

        return mvc.perform(
                        get(baseUrl() + "/availability")
                                .param("from", date.toString())
                                .param("to", date.toString())
                                .header(
                                        HttpHeaders.AUTHORIZATION,
                                        "Bearer " + token
                                )
                )
                .andExpect(status().isOk())
                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL,
                        "no-store"
                ))
                .andExpect(jsonPath("$.bookingId")
                        .value(booking.bookingId().toString()))
                .andExpect(jsonPath("$.scheduleRevision")
                        .value(0))
                .andExpect(jsonPath("$.days[0].slots")
                        .isNotEmpty())
                .andReturn()
                .getResponse()
                .getContentAsString();
    }

    // =====================================================
    // HELPERS — VALIDAÇÕES
    // =====================================================

    private void assertSuccessfulReschedule(
            String expectedStatus
    ) throws Exception {

        Map<String, Object> before =
                bookingRow();

        Map<String, Object> snapshotBefore =
                commercialSnapshot();

        long revisionBefore = ((Number)
                before.get("schedule_revision")
        ).longValue();

        long historyBefore =
                rescheduleHistoryCount();

        long statusHistoryBefore =
                statusHistoryCount();

        long idempotencyBefore =
                idempotencyCount();

        int duration = ((Number)
                before.get("duration_minutes_snapshot")
        ).intValue();

        int bufferBefore = ((Number)
                before.get("buffer_before_minutes_snapshot")
        ).intValue();

        int bufferAfter = ((Number)
                before.get("buffer_after_minutes_snapshot")
        ).intValue();

        Instant expectedEnd =
                destination.plusSeconds(duration * 60L);

        Instant occupiedStart =
                destination.minusSeconds(bufferBefore * 60L);

        Instant occupiedEnd =
                expectedEnd.plusSeconds(bufferAfter * 60L);

        UUID key = UUID.randomUUID();

        reschedule(
                key,
                originalStart,
                revisionBefore,
                destination
        )
                .andExpect(status().isOk())
                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL,
                        "no-store"
                ))
                .andExpect(jsonPath("$.bookingId")
                        .value(booking.bookingId().toString()))
                .andExpect(jsonPath("$.status")
                        .value(expectedStatus))
                .andExpect(jsonPath("$.start")
                        .value(destination.toString()))
                .andExpect(jsonPath("$.end")
                        .value(expectedEnd.toString()))
                .andExpect(jsonPath("$.scheduleRevision")
                        .value(revisionBefore + 1))
                .andExpect(jsonPath("$.replayed")
                        .value(false))
                .andExpect(jsonPath("$.actions.canCancel")
                        .value(true));

        Map<String, Object> after =
                bookingRow();

        assertThat(after.get("start_at"))
                .isEqualTo(Timestamp.from(destination));

        assertThat(after.get("end_at"))
                .isEqualTo(Timestamp.from(expectedEnd));

        assertThat(after.get("occupied_start_at"))
                .isEqualTo(Timestamp.from(occupiedStart));

        assertThat(after.get("occupied_end_at"))
                .isEqualTo(Timestamp.from(occupiedEnd));

        assertThat(after.get("status"))
                .isEqualTo(expectedStatus);

        assertThat(after.get("created_at"))
                .isEqualTo(before.get("created_at"));

        assertThat(after.get("expires_at"))
                .isEqualTo(before.get("expires_at"));

        assertThat(commercialSnapshot())
                .isEqualTo(snapshotBefore);

        assertThat(((Number)
                after.get("schedule_revision")
        ).longValue())
                .isEqualTo(revisionBefore + 1);

        assertThat(rescheduleHistoryCount())
                .isEqualTo(historyBefore + 1);

        assertThat(statusHistoryCount())
                .isEqualTo(statusHistoryBefore);

        assertThat(idempotencyCount())
                .isEqualTo(idempotencyBefore + 1);

        Map<String, Object> idempotency =
                idempotencyRow(key);

        assertThat(idempotency.get("result_start_at"))
                .isEqualTo(Timestamp.from(destination));

        assertThat(idempotency.get("result_end_at"))
                .isEqualTo(Timestamp.from(expectedEnd));

        assertThat(idempotency.get("result_status"))
                .isEqualTo(expectedStatus);

        assertThat(((Number)
                idempotency.get("result_schedule_revision")
        ).longValue())
                .isEqualTo(revisionBefore + 1);
    }

    private void assertRejectedReschedule()
            throws Exception {

        Map<String, Object> before =
                bookingRow();

        long historyBefore =
                rescheduleHistoryCount();

        long statusHistoryBefore =
                statusHistoryCount();

        long idempotencyBefore =
                idempotencyCount();

        reschedule(
                UUID.randomUUID(),
                originalStart,
                0L,
                destination
        ).andExpect(status().isConflict());

        assertThat(bookingRow())
                .isEqualTo(before);

        assertThat(rescheduleHistoryCount())
                .isEqualTo(historyBefore);

        assertThat(statusHistoryCount())
                .isEqualTo(statusHistoryBefore);

        assertThat(idempotencyCount())
                .isEqualTo(idempotencyBefore);
    }

    // =====================================================
    // HELPERS — ADMINISTRAÇÃO
    // =====================================================

    private void confirmBooking()
            throws Exception {

        mvc.perform(
                        patch(
                                "/api/v1/bookings/{id}/confirm",
                                booking.bookingId()
                        )
                                .with(managerIdentity())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status")
                        .value("CONFIRMED"));
    }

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
    // HELPERS — PERSISTÊNCIA
    // =====================================================

    private Map<String, Object> bookingRow() {

        return bookingRow(booking);
    }

    private Map<String, Object> bookingRow(
            PublicBookingFixture target
    ) {

        return jdbc.queryForMap("""
                        SELECT *
                        FROM appointments
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                target.tenantId(),
                target.bookingId()
        );
    }

    private Map<String, Object> commercialSnapshot() {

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
                booking.tenantId(),
                booking.bookingId()
        );
    }

    private long rescheduleHistoryCount() {

        return jdbc.queryForObject("""
                        SELECT COUNT(*)
                        FROM appointment_reschedule_history
                        WHERE tenant_id = ?
                          AND appointment_id = ?
                        """,
                Long.class,
                booking.tenantId(),
                booking.bookingId()
        );
    }

    private long statusHistoryCount() {

        return jdbc.queryForObject("""
                        SELECT COUNT(*)
                        FROM appointment_status_history
                        WHERE tenant_id = ?
                          AND appointment_id = ?
                        """,
                Long.class,
                booking.tenantId(),
                booking.bookingId()
        );
    }

    private long idempotencyCount() {

        return jdbc.queryForObject("""
                        SELECT COUNT(*)
                        FROM public_booking_reschedule_idempotency
                        WHERE tenant_id = ?
                          AND booking_id = ?
                        """,
                Long.class,
                booking.tenantId(),
                booking.bookingId()
        );
    }

    private Map<String, Object> idempotencyRow(
            UUID key
    ) {

        return jdbc.queryForMap("""
                        SELECT *
                        FROM public_booking_reschedule_idempotency
                        WHERE tenant_id = ?
                          AND booking_id = ?
                          AND idempotency_key = ?
                        """,
                booking.tenantId(),
                booking.bookingId(),
                key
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

    private void assertUnavailableForReschedule()
            throws Exception {

        LocalDate date = originalStart
                .atZone(ZONE)
                .toLocalDate();

        Map<String, Object> before = bookingRow();

        long historyBefore = rescheduleHistoryCount();

        long idempotencyBefore = idempotencyCount();

        mvc.perform(
                        get(baseUrl() + "/availability")
                                .param("from", date.toString())
                                .param("to", date.toString())
                                .header(
                                        HttpHeaders.AUTHORIZATION,
                                        "Bearer " + token
                                )
                )
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.days")
                        .doesNotExist());

        assertThat(bookingRow())
                .isEqualTo(before);

        assertThat(rescheduleHistoryCount())
                .isEqualTo(historyBefore);

        assertThat(idempotencyCount())
                .isEqualTo(idempotencyBefore);
    }


    private void assertPublicActions(
            boolean expectedCanCancel,
            boolean expectedCanReschedule
    ) throws Exception {

        Map<String, Object> before =
                bookingRow();

        long rescheduleHistoryBefore =
                rescheduleHistoryCount();

        long statusHistoryBefore =
                statusHistoryCount();

        long idempotencyBefore =
                idempotencyCount();

        mvc.perform(
                        get(baseUrl())
                                .header(
                                        HttpHeaders.AUTHORIZATION,
                                        "Bearer " + token
                                )
                )
                .andExpect(status().isOk())

                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL,
                        "no-store"
                ))

                .andExpect(jsonPath("$.bookingId")
                        .value(
                                booking.bookingId().toString()
                        ))

                .andExpect(jsonPath("$.serviceId")
                        .value(
                                tenantA.serviceId().toString()
                        ))

                .andExpect(jsonPath("$.professionalId")
                        .value(
                                tenantA.professionalId().toString()
                        ))

                .andExpect(jsonPath("$.status")
                        .value("CONFIRMED"))

                .andExpect(jsonPath("$.scheduleRevision")
                        .value(0))

                .andExpect(jsonPath("$.actions.canCancel")
                        .value(expectedCanCancel))

                .andExpect(jsonPath("$.actions.canReschedule")
                        .value(expectedCanReschedule));

        // A consulta não deve modificar o agendamento.
        assertThat(bookingRow())
                .isEqualTo(before);

        // Nenhum histórico deve ser criado pela consulta.
        assertThat(rescheduleHistoryCount())
                .isEqualTo(rescheduleHistoryBefore);

        assertThat(statusHistoryCount())
                .isEqualTo(statusHistoryBefore);

        // A consulta não deve criar registros de idempotência.
        assertThat(idempotencyCount())
                .isEqualTo(idempotencyBefore);
    }

    private void reactivateService()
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
                                .content("""
                                        {
                                            "status": "ACTIVE"
                                        }
                                        """)
                )
                .andExpect(status().isOk())

                .andExpect(jsonPath("$.status")
                        .value("ACTIVE"));
    }

    private void reactivateProfessional()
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
                                .content("""
                                        {
                                            "status": "ACTIVE"
                                        }
                                        """)
                )
                .andExpect(status().isOk())

                .andExpect(jsonPath("$.status")
                        .value("ACTIVE"));
    }

    private void restoreAssociation() {

        int inserted = jdbc.update("""
                        INSERT INTO professional_services (
                            tenant_id,
                            professional_id,
                            service_id,
                            created_at
                        )
                        VALUES (?, ?, ?, CURRENT_TIMESTAMP)
                        """,
                tenantA.tenantId(),
                tenantA.professionalId(),
                tenantA.serviceId()
        );

        assertThat(inserted)
                .isEqualTo(1);
    }


    private void assertReplayAfterEligibilityLoss(
            EligibilityMutation mutation
    ) throws Exception {

        confirmBooking();

        UUID key = UUID.randomUUID();

        String originalResponse = reschedule(
                key,
                originalStart,
                0L,
                destination
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.replayed")
                        .value(false))
                .andExpect(jsonPath("$.scheduleRevision")
                        .value(1))
                .andExpect(jsonPath("$.actions.canReschedule")
                        .value(true))
                .andReturn()
                .getResponse()
                .getContentAsString();

        Map<String, Object> storedResult =
                idempotencyRow(key);

        Map<String, Object> beforeMutation =
                bookingRow();

        long historyBefore =
                rescheduleHistoryCount();

        long statusHistoryBefore =
                statusHistoryCount();

        long idempotencyBefore =
                idempotencyCount();

        // Perder elegibilidade operacional.
        mutation.execute();

        // A alteração do catálogo não deve modificar a reserva.
        assertThat(bookingRow())
                .isEqualTo(beforeMutation);

        // Consultar as ações atualmente disponíveis.
        mvc.perform(
                        get(baseUrl())
                                .header(
                                        HttpHeaders.AUTHORIZATION,
                                        "Bearer " + token
                                )
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status")
                        .value("CONFIRMED"))
                .andExpect(jsonPath("$.scheduleRevision")
                        .value(1))
                .andExpect(jsonPath("$.actions.canCancel")
                        .value(true))
                .andExpect(jsonPath("$.actions.canReschedule")
                        .value(false));

        // Repetir exatamente a operação original.
        String replayResponse = reschedule(
                key,
                originalStart,
                0L,
                destination
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.replayed")
                        .value(true))
                .andExpect(jsonPath("$.scheduleRevision")
                        .value(1))
                .andExpect(jsonPath("$.start")
                        .value(destination.toString()))
                .andExpect(jsonPath("$.actions.canReschedule")
                        .value(true))
                .andReturn()
                .getResponse()
                .getContentAsString();

        var originalJson =
                mapper.readTree(originalResponse);

        var replayJson =
                mapper.readTree(replayResponse);

        // Comparar todos os campos, exceto o indicador de replay.
        originalJson.properties().forEach(entry -> {

            if (!"replayed".equals(entry.getKey())) {

                assertThat(replayJson.get(entry.getKey()))
                        .as("Campo idempotente: %s", entry.getKey())
                        .isEqualTo(entry.getValue());
            }
        });

        assertThat(bookingRow())
                .isEqualTo(beforeMutation);

        assertThat(idempotencyRow(key))
                .isEqualTo(storedResult);

        assertThat(rescheduleHistoryCount())
                .isEqualTo(historyBefore);

        assertThat(statusHistoryCount())
                .isEqualTo(statusHistoryBefore);

        assertThat(idempotencyCount())
                .isEqualTo(idempotencyBefore);
    }


    @FunctionalInterface
    private interface EligibilityMutation {

        void execute() throws Exception;
    }
}
