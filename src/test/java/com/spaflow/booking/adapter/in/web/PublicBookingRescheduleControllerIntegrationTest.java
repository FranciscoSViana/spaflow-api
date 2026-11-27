package com.spaflow.booking.adapter.in.web;

import com.spaflow.availability.application.usecase.AvailabilityApplicationService;
import com.spaflow.booking.application.port.out.BookingPolicyRepositoryPort;
import com.spaflow.booking.application.port.out.PublicBookingAccessTokenRepositoryPort;
import com.spaflow.booking.application.usecase.PublicBookingAccessTokenCryptoService;
import com.spaflow.booking.domain.model.BookingPolicy;
import com.spaflow.booking.domain.model.PublicBookingAccessToken;
import com.spaflow.booking.support.PublicBookingIntegrationTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@TestPropertySource(properties = {
        "spaflow.security.rate-limit.policies[BOOKING_ACCESS_RESCHEDULE_IP].limit=30",
        "spaflow.security.rate-limit.policies[BOOKING_ACCESS_RESCHEDULE_IP].window=PT1H",
        "spaflow.security.rate-limit.policies[BOOKING_ACCESS_RESCHEDULE_BOOKING].limit=20",
        "spaflow.security.rate-limit.policies[BOOKING_ACCESS_RESCHEDULE_BOOKING].window=PT1H"
})
class PublicBookingRescheduleControllerIntegrationTest extends PublicBookingIntegrationTestSupport {

    private static final String CLIENT_IP = "192.0.2.110";

    private static final String RESCHEDULE_IP_POLICY = "BOOKING_ACCESS_RESCHEDULE_IP";

    private static final String RESCHEDULE_BOOKING_POLICY = "BOOKING_ACCESS_RESCHEDULE_BOOKING";

    private static final int IP_LIMIT = 30;

    private static final int BOOKING_LIMIT = 20;

    @Autowired
    private PublicBookingAccessTokenRepositoryPort tokens;

    @Autowired
    private PublicBookingAccessTokenCryptoService crypto;

    @Autowired
    private BookingPolicyRepositoryPort bookingPolicies;

    @Autowired
    private AvailabilityApplicationService availabilityService;

    private Fixture fixture;

    private PublicBookingFixture booking;

    private Instant originalStart;

    private Instant requestedStart;

    private String token;

    @BeforeEach
    void prepareBooking() throws Exception {

        fixture = createFixture();

        booking = createPublicBooking(fixture);

        originalStart = fixture.start();

        requestedStart = originalStart.plus(
                2,
                ChronoUnit.HOURS
        );

        setBookingStatus("CONFIRMED");

        token = issueValidToken(booking);
    }

    // =========================================================
    // REAGENDAMENTO FUNCIONAL
    // =========================================================

    @Test
    void shouldRescheduleConfirmedBooking() throws Exception {

        UUID key = UUID.randomUUID();

        reschedule(
                booking,
                token,
                key,
                originalStart,
                requestedStart,
                "Alteração de disponibilidade"
        )
                .andExpect(status().isOk())
                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL,
                        "no-store"
                ))
                .andExpect(jsonPath("$.bookingId")
                        .value(booking.bookingId().toString()))
                .andExpect(jsonPath("$.start")
                        .value(requestedStart.toString()))
                .andExpect(jsonPath("$.end")
                        .value(requestedStart
                                .plusSeconds(3600)
                                .toString()))
                .andExpect(jsonPath("$.status")
                        .value("CONFIRMED"))
                .andExpect(jsonPath("$.replayed")
                        .value(false))
                .andExpect(jsonPath("$.actions.canCancel")
                        .value(true))
                .andExpect(jsonPath("$.actions.canReschedule")
                        .value(true));

        assertThat(currentStart())
                .isEqualTo(requestedStart);

        assertThat(currentStatus())
                .isEqualTo("CONFIRMED");

        assertThat(historyCount())
                .isEqualTo(1);

        assertThat(idempotencyCount())
                .isEqualTo(1);
    }

    @Test
    void shouldReschedulePendingBookingWithoutExtendingExpiration()
            throws Exception {

        setPendingBooking(false);

        Instant originalExpiration = currentExpiration();

        reschedule(
                booking,
                token,
                UUID.randomUUID(),
                originalStart,
                requestedStart,
                "Novo horário"
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status")
                        .value("PENDING_CONFIRMATION"))
                .andExpect(jsonPath("$.replayed")
                        .value(false));

        assertThat(currentStart())
                .isEqualTo(requestedStart);

        assertThat(currentExpiration())
                .isEqualTo(originalExpiration);

        assertThat(historyCount())
                .isEqualTo(1);

        assertThat(idempotencyCount())
                .isEqualTo(1);
    }

    @Test
    void shouldPreserveOriginalBookingSnapshots()
            throws Exception {

        Map<String, Object> before = bookingSnapshots();

        reschedule(
                booking,
                token,
                UUID.randomUUID(),
                originalStart,
                requestedStart,
                null
        ).andExpect(status().isOk());

        Map<String, Object> after = bookingSnapshots();

        assertThat(after).isEqualTo(before);

        assertThat(currentStart())
                .isEqualTo(requestedStart);
    }

    @Test
    void shouldUseOriginalDurationAndPriceAfterCatalogChanges()
            throws Exception {

        Map<String, Object> before = bookingSnapshots();

        jdbc.update("""
                        UPDATE spa_services
                        SET duration_minutes = 90,
                            price = 250.00
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                fixture.tenantId(),
                fixture.serviceId()
        );

        reschedule(
                booking,
                token,
                UUID.randomUUID(),
                originalStart,
                requestedStart,
                null
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.end")
                        .value(requestedStart
                                .plusSeconds(3600)
                                .toString()));

        assertThat(bookingSnapshots())
                .isEqualTo(before);
    }

    // =========================================================
    // AUDITORIA
    // =========================================================

    @Test
    void shouldRecordPublicCustomerAsRescheduleActor()
            throws Exception {

        reschedule(
                booking,
                token,
                UUID.randomUUID(),
                originalStart,
                requestedStart,
                "  Imprevisto pessoal  "
        ).andExpect(status().isOk());

        Map<String, Object> history = jdbc.queryForMap("""
                        SELECT previous_start_at,
                               previous_end_at,
                               new_start_at,
                               new_end_at,
                               changed_by,
                               actor_type,
                               actor_customer_id,
                               reason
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
                .isEqualTo(customerId());

        assertThat(history.get("changed_by"))
                .isNull();

        assertThat(history.get("reason"))
                .isEqualTo("Imprevisto pessoal");

        assertThat(
                ((Timestamp) history.get("previous_start_at"))
                        .toInstant()
        ).isEqualTo(originalStart);

        assertThat(
                ((Timestamp) history.get("new_start_at"))
                        .toInstant()
        ).isEqualTo(requestedStart);

        assertThat(
                ((Timestamp) history.get("previous_end_at"))
                        .toInstant()
        ).isEqualTo(originalStart.plusSeconds(3600));

        assertThat(
                ((Timestamp) history.get("new_end_at"))
                        .toInstant()
        ).isEqualTo(requestedStart.plusSeconds(3600));
    }

    @Test
    void shouldNormalizeBlankReasonToNull()
            throws Exception {

        reschedule(
                booking,
                token,
                UUID.randomUUID(),
                originalStart,
                requestedStart,
                "   "
        ).andExpect(status().isOk());

        String reason = jdbc.queryForObject("""
                        SELECT reason
                        FROM appointment_reschedule_history
                        WHERE tenant_id = ?
                          AND appointment_id = ?
                        """,
                String.class,
                booking.tenantId(),
                booking.bookingId()
        );

        assertThat(reason).isNull();
    }

    // =========================================================
    // IDEMPOTÊNCIA
    // =========================================================

    @Test
    void shouldReplaySameRequestWithoutChangingBookingAgain()
            throws Exception {

        UUID key = UUID.randomUUID();

        reschedule(
                booking,
                token,
                key,
                originalStart,
                requestedStart,
                "Novo horário"
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.replayed")
                        .value(false));

        Instant updatedAt = currentUpdatedAt();

        reschedule(
                booking,
                token,
                key,
                originalStart,
                requestedStart,
                "Novo horário"
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.replayed")
                        .value(true))
                .andExpect(jsonPath("$.start")
                        .value(requestedStart.toString()));

        assertThat(currentUpdatedAt())
                .isEqualTo(updatedAt);

        assertThat(currentStart())
                .isEqualTo(requestedStart);

        assertThat(historyCount())
                .isEqualTo(1);

        assertThat(idempotencyCount())
                .isEqualTo(1);
    }

    @Test
    void shouldReplayWithNormalizedEquivalentReason()
            throws Exception {

        UUID key = UUID.randomUUID();

        reschedule(
                booking,
                token,
                key,
                originalStart,
                requestedStart,
                "Novo horário"
        ).andExpect(status().isOk());

        reschedule(
                booking,
                token,
                key,
                originalStart,
                requestedStart,
                "  Novo horário  "
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.replayed")
                        .value(true));

        assertThat(historyCount()).isEqualTo(1);

        assertThat(idempotencyCount()).isEqualTo(1);
    }

    @Test
    void shouldRejectSameKeyWithDifferentRequestedStart()
            throws Exception {

        UUID key = UUID.randomUUID();

        reschedule(
                booking,
                token,
                key,
                originalStart,
                requestedStart,
                null
        ).andExpect(status().isOk());

        reschedule(
                booking,
                token,
                key,
                originalStart,
                requestedStart.plusSeconds(3600),
                null
        ).andExpect(status().isConflict());

        assertThat(currentStart())
                .isEqualTo(requestedStart);

        assertThat(historyCount()).isEqualTo(1);

        assertThat(idempotencyCount()).isEqualTo(1);
    }

    @Test
    void shouldRejectSameKeyWithDifferentReason()
            throws Exception {

        UUID key = UUID.randomUUID();

        reschedule(
                booking,
                token,
                key,
                originalStart,
                requestedStart,
                "Primeiro motivo"
        ).andExpect(status().isOk());

        reschedule(
                booking,
                token,
                key,
                originalStart,
                requestedStart,
                "Segundo motivo"
        ).andExpect(status().isConflict());

        assertThat(historyCount()).isEqualTo(1);

        assertThat(idempotencyCount()).isEqualTo(1);
    }

    @Test
    void shouldRejectStaleExpectedStartWithNewKey()
            throws Exception {

        reschedule(
                booking,
                token,
                UUID.randomUUID(),
                originalStart,
                requestedStart,
                null
        ).andExpect(status().isOk());

        reschedule(
                booking,
                token,
                UUID.randomUUID(),
                originalStart,
                requestedStart.plusSeconds(3600),
                null
        ).andExpect(status().isConflict());

        assertThat(currentStart())
                .isEqualTo(requestedStart);

        assertThat(historyCount()).isEqualTo(1);

        assertThat(idempotencyCount()).isEqualTo(1);
    }

    @Test
    void shouldAllowSecondRescheduleAndRejectThird() throws Exception {

        Instant secondStart = requestedStart.plusSeconds(3600);
        Instant thirdStart = secondStart.plusSeconds(3600);

        reschedule(
                booking,
                token,
                UUID.randomUUID(),
                originalStart,
                0L,
                requestedStart,
                null
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.scheduleRevision").value(1));

        reschedule(
                booking,
                token,
                UUID.randomUUID(),
                requestedStart,
                1L,
                secondStart,
                null
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.scheduleRevision").value(2))
                .andExpect(jsonPath("$.actions.canReschedule").value(false));

        reschedule(
                booking,
                token,
                UUID.randomUUID(),
                secondStart,
                2L,
                thirdStart,
                null
        )
                .andExpect(status().isConflict());

        assertEquals(secondStart, currentStart());
        assertEquals(2L, currentScheduleRevision());
        assertEquals(2L, historyCount());
        assertEquals(2L, idempotencyCount());
    }

    // =========================================================
    // AUTORIZAÇÃO
    // =========================================================

    @Test
    void shouldRejectMissingBearerToken() throws Exception {

        reschedule(
                booking,
                null,
                UUID.randomUUID(),
                originalStart,
                requestedStart,
                null
        ).andExpect(status().isUnauthorized());

        assertUnchanged();
    }

    @Test
    void shouldRejectUnknownBearerToken() throws Exception {

        reschedule(
                booking,
                crypto.generateToken(),
                UUID.randomUUID(),
                originalStart,
                requestedStart,
                null
        ).andExpect(status().isUnauthorized());

        assertUnchanged();
    }

    @Test
    void shouldRejectExpiredBearerToken() throws Exception {

        Instant now = Instant.now();

        String expiredToken = issueToken(
                booking,
                now.minusSeconds(3600),
                now.minusSeconds(60),
                null
        );

        reschedule(
                booking,
                expiredToken,
                UUID.randomUUID(),
                originalStart,
                requestedStart,
                null
        ).andExpect(status().isUnauthorized());

        assertUnchanged();
    }

    @Test
    void shouldRejectRevokedBearerToken() throws Exception {

        Instant now = Instant.now();

        String revokedToken = issueToken(
                booking,
                now.minusSeconds(60),
                now.plusSeconds(1800),
                now.minusSeconds(1)
        );

        reschedule(
                booking,
                revokedToken,
                UUID.randomUUID(),
                originalStart,
                requestedStart,
                null
        ).andExpect(status().isUnauthorized());

        assertUnchanged();
    }

    @Test
    void shouldRejectTokenFromAnotherTenant()
            throws Exception {

        PublicBookingFixture anotherBooking =
                createPublicBooking();

        String anotherToken =
                issueValidToken(anotherBooking);

        reschedule(
                booking,
                anotherToken,
                UUID.randomUUID(),
                originalStart,
                requestedStart,
                null
        ).andExpect(status().isUnauthorized());

        assertUnchanged();
    }

    @Test
    void shouldRejectUnknownBookingId()
            throws Exception {

        PublicBookingFixture unknownBooking =
                new PublicBookingFixture(
                        booking.tenantId(),
                        booking.slug(),
                        UUID.randomUUID(),
                        booking.verificationId()
                );

        reschedule(
                unknownBooking,
                token,
                UUID.randomUUID(),
                originalStart,
                requestedStart,
                null
        ).andExpect(status().isUnauthorized());

        assertUnchanged();
    }

    @Test
    void shouldRejectReplayWithoutValidCredential()
            throws Exception {

        UUID key = UUID.randomUUID();

        reschedule(
                booking,
                token,
                key,
                originalStart,
                requestedStart,
                null
        ).andExpect(status().isOk());

        reschedule(
                booking,
                crypto.generateToken(),
                key,
                originalStart,
                requestedStart,
                null
        ).andExpect(status().isUnauthorized());

        assertThat(historyCount()).isEqualTo(1);

        assertThat(idempotencyCount()).isEqualTo(1);
    }

    // =========================================================
    // VALIDAÇÃO DA REQUISIÇÃO
    // =========================================================

    @Test
    void shouldRejectMissingIdempotencyKey()
            throws Exception {

        reschedule(
                booking,
                token,
                null,
                originalStart,
                requestedStart,
                null
        ).andExpect(status().isBadRequest());

        assertUnchanged();
    }

    @Test
    void shouldRejectInvalidIdempotencyKey()
            throws Exception {

        mvc.perform(
                request(
                        booking,
                        token,
                        null,
                        originalStart,
                        requestedStart,
                        null
                ).header(
                        "Idempotency-Key",
                        "invalid-uuid"
                )
        ).andExpect(status().isBadRequest());

        assertUnchanged();
    }

    @Test
    void shouldRejectMissingExpectedStart()
            throws Exception {

        reschedule(
                booking,
                token,
                UUID.randomUUID(),
                null,
                requestedStart,
                null
        ).andExpect(status().isBadRequest());

        assertUnchanged();
    }

    @Test
    void shouldRejectMissingRequestedStart()
            throws Exception {

        reschedule(
                booking,
                token,
                UUID.randomUUID(),
                originalStart,
                null,
                null
        ).andExpect(status().isBadRequest());

        assertUnchanged();
    }

    @Test
    void shouldRejectReasonLongerThan500Characters()
            throws Exception {

        reschedule(
                booking,
                token,
                UUID.randomUUID(),
                originalStart,
                requestedStart,
                "a".repeat(501)
        ).andExpect(status().isBadRequest());

        assertUnchanged();
    }

    @Test
    void shouldAcceptReasonWithExactly500Characters()
            throws Exception {

        reschedule(
                booking,
                token,
                UUID.randomUUID(),
                originalStart,
                requestedStart,
                "a".repeat(500)
        ).andExpect(status().isOk());

        assertThat(historyCount()).isEqualTo(1);

        assertThat(idempotencyCount()).isEqualTo(1);
    }

    @Test
    void shouldRejectSameStart() throws Exception {

        reschedule(
                booking,
                token,
                UUID.randomUUID(),
                originalStart,
                originalStart,
                null
        ).andExpect(status().isConflict());

        assertUnchanged();
    }

    // =========================================================
    // STATUS DO AGENDAMENTO
    // =========================================================

    @ParameterizedTest
    @ValueSource(strings = {
            "CANCELLED",
            "COMPLETED",
            "NO_SHOW",
            "EXPIRED"
    })
    void shouldRejectInactiveBookingStatus(String status)
            throws Exception {

        setBookingStatus(status);

        reschedule(
                booking,
                token,
                UUID.randomUUID(),
                originalStart,
                requestedStart,
                null
        ).andExpect(status().isConflict());

        assertUnchanged();

        assertThat(currentStatus()).isEqualTo(status);
    }

    @Test
    void shouldRejectExpiredPendingBooking()
            throws Exception {

        setPendingBooking(true);

        reschedule(
                booking,
                token,
                UUID.randomUUID(),
                originalStart,
                requestedStart,
                null
        ).andExpect(status().isConflict());

        assertUnchanged();
    }

    // =========================================================
    // PRIVACIDADE
    // =========================================================

    @Test
    void shouldNotExposeSensitiveDataInResponse()
            throws Exception {

        reschedule(
                booking,
                token,
                UUID.randomUUID(),
                originalStart,
                requestedStart,
                "Motivo privado"
        )
                .andExpect(status().isOk())
                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL,
                        "no-store"
                ))
                .andExpect(jsonPath("$.customerId")
                        .doesNotExist())
                .andExpect(jsonPath("$.customerName")
                        .doesNotExist())
                .andExpect(jsonPath("$.email")
                        .doesNotExist())
                .andExpect(jsonPath("$.phone")
                        .doesNotExist())
                .andExpect(jsonPath("$.accessToken")
                        .doesNotExist())
                .andExpect(jsonPath("$.requestHash")
                        .doesNotExist())
                .andExpect(jsonPath("$.reason")
                        .doesNotExist())
                .andExpect(jsonPath("$.tenantId")
                        .doesNotExist());
    }

    @Test
    void shouldRejectRescheduleToOccupiedSlot()
            throws Exception {

        Fixture occupiedFixture = fixtureAt(requestedStart);

        PublicBookingFixture occupiedBooking =
                createPublicBooking(occupiedFixture);

        assertThat(occupiedBooking.bookingId())
                .isNotEqualTo(booking.bookingId());

        Instant previousUpdatedAt = currentUpdatedAt();

        reschedule(
                booking,
                token,
                UUID.randomUUID(),
                originalStart,
                requestedStart,
                null
        ).andExpect(status().isConflict());

        assertUnchanged();

        assertThat(currentUpdatedAt())
                .isEqualTo(previousUpdatedAt);

        assertThat(currentStatus())
                .isEqualTo("CONFIRMED");
    }

    @Test
    void shouldRejectRescheduleOutsideWorkingHours()
            throws Exception {

        Instant outsideWorkingHours =
                originalStart.plus(8, ChronoUnit.HOURS);

        reschedule(
                booking,
                token,
                UUID.randomUUID(),
                originalStart,
                outsideWorkingHours,
                null
        ).andExpect(status().isConflict());

        assertUnchanged();
    }

    @Test
    void shouldReleaseOriginalSlotAfterReschedule()
            throws Exception {

        reschedule(
                booking,
                token,
                UUID.randomUUID(),
                originalStart,
                requestedStart,
                null
        ).andExpect(status().isOk());

        PublicBookingFixture replacement =
                createPublicBooking(fixtureAt(originalStart));

        assertThat(replacement.bookingId())
                .isNotEqualTo(booking.bookingId());

        assertThat(currentStart())
                .isEqualTo(requestedStart);

        assertThat(historyCount()).isEqualTo(1);

        assertThat(idempotencyCount()).isEqualTo(1);
    }

    @Test
    void shouldRejectRescheduleWhenPublicBookingIsDisabled()
            throws Exception {

        jdbc.update("""
                        UPDATE tenant_settings
                        SET public_booking_enabled = FALSE
                        WHERE tenant_id = ?
                        """,
                booking.tenantId()
        );

        reschedule(
                booking,
                token,
                UUID.randomUUID(),
                originalStart,
                requestedStart,
                null
        ).andExpect(status().isNotFound());

        assertUnchanged();
    }

    @Test
    void shouldRejectTokenFromAnotherBookingInSameTenant()
            throws Exception {

        PublicBookingFixture anotherBooking =
                createPublicBooking(
                        fixtureAt(
                                requestedStart.plusSeconds(3600)
                        )
                );

        String anotherToken =
                issueValidToken(anotherBooking);

        assertThat(anotherBooking.tenantId())
                .isEqualTo(booking.tenantId());

        assertThat(anotherBooking.bookingId())
                .isNotEqualTo(booking.bookingId());

        reschedule(
                booking,
                anotherToken,
                UUID.randomUUID(),
                originalStart,
                requestedStart,
                null
        ).andExpect(status().isUnauthorized());

        assertUnchanged();

        assertThat(rateLimitRequestCount(
                RESCHEDULE_BOOKING_POLICY
        )).isZero();
    }

    @Test
    void shouldReplayWithAnotherValidCredential()
            throws Exception {

        UUID key = UUID.randomUUID();

        reschedule(
                booking,
                token,
                key,
                originalStart,
                requestedStart,
                "Novo horário"
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.replayed").value(false));

        String anotherToken = issueValidToken(booking);

        assertThat(anotherToken).isNotEqualTo(token);

        Instant previousUpdatedAt = currentUpdatedAt();

        reschedule(
                booking,
                anotherToken,
                key,
                originalStart,
                requestedStart,
                "Novo horário"
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.replayed").value(true))
                .andExpect(jsonPath("$.start")
                        .value(requestedStart.toString()));

        assertThat(currentUpdatedAt())
                .isEqualTo(previousUpdatedAt);

        assertThat(historyCount()).isEqualTo(1);

        assertThat(idempotencyCount()).isEqualTo(1);
    }

    @Test
    void shouldReplayOriginalResultAfterSecondReschedule()
            throws Exception {

        UUID firstKey = UUID.randomUUID();

        UUID secondKey = UUID.randomUUID();

        Instant secondStart =
                requestedStart.plusSeconds(3600);

        // 1. Validar revisão inicial.
        assertThat(currentScheduleRevision())
                .isZero();

        // 2. Primeiro reagendamento: revisão 0 -> 1.
        reschedule(
                booking,
                token,
                firstKey,
                originalStart,
                0L,
                requestedStart,
                null
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.replayed")
                        .value(false))
                .andExpect(jsonPath("$.scheduleRevision")
                        .value(1))
                .andExpect(jsonPath("$.actions.canReschedule")
                        .value(true));

        assertThat(currentScheduleRevision())
                .isEqualTo(1L);

        // 3. Segundo reagendamento: revisão 1 -> 2.
        reschedule(
                booking,
                token,
                secondKey,
                requestedStart,
                1L,
                secondStart,
                null
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.replayed")
                        .value(false))
                .andExpect(jsonPath("$.scheduleRevision")
                        .value(2))
                .andExpect(jsonPath("$.actions.canReschedule")
                        .value(false));

        assertThat(currentScheduleRevision())
                .isEqualTo(2L);

        Instant previousUpdatedAt = currentUpdatedAt();

        // 4. Replay da primeira operação.
        // Deve preservar os parâmetros originais,
        // incluindo a revisão esperada 0.
        reschedule(
                booking,
                token,
                firstKey,
                originalStart,
                0L,
                requestedStart,
                null
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.replayed")
                        .value(true))
                .andExpect(jsonPath("$.start")
                        .value(requestedStart.toString()))
                .andExpect(jsonPath("$.scheduleRevision")
                        .value(1))
                .andExpect(jsonPath("$.actions.canReschedule")
                        .value(true));

        // 5. O replay não pode modificar o estado atual.
        assertThat(currentStart())
                .isEqualTo(secondStart);

        assertThat(currentScheduleRevision())
                .isEqualTo(2L);

        assertThat(currentUpdatedAt())
                .isEqualTo(previousUpdatedAt);

        assertThat(historyCount())
                .isEqualTo(2);

        assertThat(idempotencyCount())
                .isEqualTo(2);
    }

    @Test
    void shouldEnforceRescheduleIpRateLimit()
            throws Exception {

        String invalidToken = crypto.generateToken();

        for (int i = 0; i < IP_LIMIT; i++) {

            reschedule(
                    booking,
                    invalidToken,
                    UUID.randomUUID(),
                    originalStart,
                    requestedStart,
                    null
            ).andExpect(status().isUnauthorized());
        }

        reschedule(
                booking,
                token,
                UUID.randomUUID(),
                originalStart,
                requestedStart,
                null
        )
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL,
                        "no-store"
                ));

        assertUnchanged();

        assertThat(rateLimitRequestCount(
                RESCHEDULE_IP_POLICY
        )).isEqualTo(IP_LIMIT);

        assertThat(rateLimitRequestCount(
                RESCHEDULE_BOOKING_POLICY
        )).isZero();
    }

    @Test
    void shouldEnforceRescheduleBookingRateLimit()
            throws Exception {

        UUID key = UUID.randomUUID();

        reschedule(
                booking,
                token,
                key,
                originalStart,
                requestedStart,
                null
        ).andExpect(status().isOk());

        for (int i = 1; i < BOOKING_LIMIT; i++) {

            reschedule(
                    booking,
                    token,
                    key,
                    originalStart,
                    requestedStart,
                    null
            )
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.replayed")
                            .value(true));
        }

        reschedule(
                booking,
                token,
                key,
                originalStart,
                requestedStart,
                null
        )
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL,
                        "no-store"
                ));

        assertThat(rateLimitRequestCount(
                RESCHEDULE_BOOKING_POLICY
        )).isEqualTo(BOOKING_LIMIT);

        assertThat(historyCount()).isEqualTo(1);

        assertThat(idempotencyCount()).isEqualTo(1);

        assertThat(currentStart())
                .isEqualTo(requestedStart);
    }

    @Test
    void shouldNotConsumeBookingQuotaForInvalidCredential()
            throws Exception {

        reschedule(
                booking,
                crypto.generateToken(),
                UUID.randomUUID(),
                originalStart,
                requestedStart,
                null
        ).andExpect(status().isUnauthorized());

        assertThat(rateLimitRequestCount(
                RESCHEDULE_IP_POLICY
        )).isEqualTo(1);

        assertThat(rateLimitRequestCount(
                RESCHEDULE_BOOKING_POLICY
        )).isZero();

        assertUnchanged();

        reschedule(
                booking,
                token,
                UUID.randomUUID(),
                originalStart,
                requestedStart,
                null
        ).andExpect(status().isOk());

        assertThat(rateLimitRequestCount(
                RESCHEDULE_BOOKING_POLICY
        )).isEqualTo(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            RESCHEDULE_IP_POLICY,
            RESCHEDULE_BOOKING_POLICY
    })
    void shouldFailClosedWhenRescheduleRateLimitIsUnavailable(
            String policy
    ) throws Exception {

        UUID key = UUID.randomUUID();

        Instant previousUpdatedAt = currentUpdatedAt();

        jdbc.execute("""
                ALTER TABLE rate_limit_counters
                ADD CONSTRAINT ck_test_reschedule_rate_failure
                CHECK (policy <> '%s')
                """.formatted(policy));

        try {

            reschedule(
                    booking,
                    token,
                    key,
                    originalStart,
                    requestedStart,
                    null
            )
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(header().string(
                            "Retry-After",
                            "30"
                    ))
                    .andExpect(header().string(
                            HttpHeaders.CACHE_CONTROL,
                            "no-store"
                    ));

            assertUnchanged();

            assertThat(currentUpdatedAt())
                    .isEqualTo(previousUpdatedAt);

        } finally {

            jdbc.execute("""
                    ALTER TABLE rate_limit_counters
                    DROP CONSTRAINT IF EXISTS
                        ck_test_reschedule_rate_failure
                    """);
        }

        reschedule(
                booking,
                token,
                key,
                originalStart,
                requestedStart,
                null
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.replayed").value(false));

        assertThat(historyCount()).isEqualTo(1);

        assertThat(idempotencyCount()).isEqualTo(1);
    }

    @Test
    void shouldRollbackRescheduleWhenHistoryCannotBeSaved()
            throws Exception {

        UUID key = UUID.randomUUID();

        Instant previousUpdatedAt = currentUpdatedAt();

        // Validar o estado inicial.
        assertThat(currentScheduleRevision()).isZero();

        jdbc.execute("""
                ALTER TABLE appointment_reschedule_history
                ADD CONSTRAINT ck_test_reschedule_history_failure
                CHECK (actor_type <> 'PUBLIC_CUSTOMER')
                NOT VALID
                """);

        try {

            // 1. Simular falha na persistência do histórico.
            reschedule(
                    booking,
                    token,
                    key,
                    originalStart,
                    0L,
                    requestedStart,
                    "Teste de rollback"
            ).andExpect(status().isConflict());

            // 2. Garantir que toda a operação foi revertida.
            assertUnchanged();

            assertThat(currentStart())
                    .isEqualTo(originalStart);

            assertThat(currentScheduleRevision())
                    .isZero();

            assertThat(currentUpdatedAt())
                    .isEqualTo(previousUpdatedAt);

            assertThat(currentStatus())
                    .isEqualTo("CONFIRMED");

            assertThat(historyCount())
                    .isZero();

            assertThat(idempotencyCount())
                    .isZero();

            // O rate limit utiliza uma transação independente.
            assertThat(rateLimitRequestCount(
                    RESCHEDULE_BOOKING_POLICY
            )).isEqualTo(1);

        } finally {

            // 3. Remover a falha proposital.
            jdbc.execute("""
                    ALTER TABLE appointment_reschedule_history
                    DROP CONSTRAINT IF EXISTS
                        ck_test_reschedule_history_failure
                    """);
        }

        // 4. Repetir a mesma requisição com a mesma chave.
        reschedule(
                booking,
                token,
                key,
                originalStart,
                0L,
                requestedStart,
                "Teste de rollback"
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.replayed").value(false))
                .andExpect(jsonPath("$.scheduleRevision").value(1));

        // 5. Validar a persistência definitiva.
        assertThat(currentStart())
                .isEqualTo(requestedStart);

        assertThat(currentScheduleRevision())
                .isEqualTo(1L);

        assertThat(currentStatus())
                .isEqualTo("CONFIRMED");

        assertThat(historyCount())
                .isEqualTo(1);

        assertThat(idempotencyCount())
                .isEqualTo(1);

        assertThat(rateLimitRequestCount(
                RESCHEDULE_BOOKING_POLICY
        )).isEqualTo(2);
    }

    @Test
    void shouldRollbackRescheduleWhenIdempotencyCannotBeSaved()
            throws Exception {

        UUID key = UUID.randomUUID();

        Instant previousUpdatedAt = currentUpdatedAt();

        Map<String, Object> previousSnapshots = bookingSnapshots();

        // Validar o estado inicial.
        assertThat(currentScheduleRevision()).isZero();

        jdbc.execute("""
                ALTER TABLE public_booking_reschedule_idempotency
                ADD CONSTRAINT ck_test_reschedule_idempotency_failure
                CHECK (FALSE)
                NOT VALID
                """);

        try {

            // 1. Simular falha na persistência da idempotência.
            reschedule(
                    booking,
                    token,
                    key,
                    originalStart,
                    0L,
                    requestedStart,
                    "Falha na idempotência"
            ).andExpect(status().isConflict());

            // 2. Garantir que toda a operação foi revertida.
            assertUnchanged();

            assertThat(currentStart())
                    .isEqualTo(originalStart);

            assertThat(currentScheduleRevision())
                    .isZero();

            assertThat(currentUpdatedAt())
                    .isEqualTo(previousUpdatedAt);

            assertThat(currentStatus())
                    .isEqualTo("CONFIRMED");

            assertThat(bookingSnapshots())
                    .isEqualTo(previousSnapshots);

            assertThat(historyCount())
                    .isZero();

            assertThat(idempotencyCount())
                    .isZero();

            assertThat(rateLimitRequestCount(
                    RESCHEDULE_BOOKING_POLICY
            )).isEqualTo(1);

        } finally {

            // 3. Remover a falha proposital.
            jdbc.execute("""
                    ALTER TABLE public_booking_reschedule_idempotency
                    DROP CONSTRAINT IF EXISTS
                        ck_test_reschedule_idempotency_failure
                    """);
        }

        // 4. Repetir a mesma requisição com a mesma chave.
        reschedule(
                booking,
                token,
                key,
                originalStart,
                0L,
                requestedStart,
                "Falha na idempotência"
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.replayed").value(false))
                .andExpect(jsonPath("$.scheduleRevision").value(1));

        // 5. Validar a persistência definitiva.
        assertThat(currentStart())
                .isEqualTo(requestedStart);

        assertThat(currentScheduleRevision())
                .isEqualTo(1L);

        assertThat(currentStatus())
                .isEqualTo("CONFIRMED");

        assertThat(bookingSnapshots())
                .isEqualTo(previousSnapshots);

        assertThat(historyCount())
                .isEqualTo(1);

        assertThat(idempotencyCount())
                .isEqualTo(1);

        assertThat(rateLimitRequestCount(
                RESCHEDULE_BOOKING_POLICY
        )).isEqualTo(2);
    }

    @Test
    void shouldRejectRescheduleToBlockedSlot()
            throws Exception {

        availabilityService.addBlock(
                fixture.tenantId(),
                fixture.professionalId(),
                requestedStart,
                requestedStart.plus(1, ChronoUnit.HOURS),
                "Bloqueio para manutenção"
        );

        Instant previousUpdatedAt = currentUpdatedAt();

        Map<String, Object> previousSnapshots =
                bookingSnapshots();

        reschedule(
                booking,
                token,
                UUID.randomUUID(),
                originalStart,
                requestedStart,
                "Tentativa em horário bloqueado"
        ).andExpect(status().isConflict());

        assertUnchanged();

        assertThat(currentUpdatedAt())
                .isEqualTo(previousUpdatedAt);

        assertThat(currentStatus())
                .isEqualTo("CONFIRMED");

        assertThat(bookingSnapshots())
                .isEqualTo(previousSnapshots);
    }

    @Test
    void shouldRejectRescheduleWhenMinimumRescheduleNoticeIsViolated()
            throws Exception {

        BookingPolicy policy = new BookingPolicy(
                120,
                60,
                12,
                240,
                3,
                2
        );

        assertThat(
                bookingPolicies.update(
                        fixture.tenantId(),
                        policy
                )
        ).isTrue();

        Instant previousUpdatedAt = currentUpdatedAt();

        reschedule(
                booking,
                token,
                UUID.randomUUID(),
                originalStart,
                requestedStart,
                null
        ).andExpect(status().isConflict());

        assertUnchanged();

        assertThat(currentUpdatedAt())
                .isEqualTo(previousUpdatedAt);

        assertThat(currentStatus())
                .isEqualTo("CONFIRMED");
    }

    @Test
    void shouldRejectRescheduleWhenNewStartViolatesMinimumBookingNotice()
            throws Exception {

        BookingPolicy policy = new BookingPolicy(
                120,
                60,
                12,
                24,
                3,
                2
        );

        assertThat(
                bookingPolicies.update(
                        fixture.tenantId(),
                        policy
                )
        ).isTrue();

        Instant tooEarlyStart = Instant.now()
                .plus(30, ChronoUnit.MINUTES)
                .truncatedTo(ChronoUnit.SECONDS);

        Instant previousUpdatedAt = currentUpdatedAt();

        reschedule(
                booking,
                token,
                UUID.randomUUID(),
                originalStart,
                tooEarlyStart,
                null
        ).andExpect(status().isConflict());

        assertUnchanged();

        assertThat(currentUpdatedAt())
                .isEqualTo(previousUpdatedAt);

        assertThat(currentStatus())
                .isEqualTo("CONFIRMED");
    }

    @Test
    void shouldRejectRescheduleWhenNewStartExceedsMaximumBookingAdvance()
            throws Exception {

        BookingPolicy policy = new BookingPolicy(
                120,
                60,
                12,
                24,
                3,
                2
        );

        assertThat(
                bookingPolicies.update(
                        fixture.tenantId(),
                        policy
                )
        ).isTrue();

        Instant tooLateStart = originalStart.plus(
                70,
                ChronoUnit.DAYS
        );

        Instant previousUpdatedAt = currentUpdatedAt();

        reschedule(
                booking,
                token,
                UUID.randomUUID(),
                originalStart,
                tooLateStart,
                null
        ).andExpect(status().isConflict());

        assertUnchanged();

        assertThat(currentUpdatedAt())
                .isEqualTo(previousUpdatedAt);

        assertThat(currentStatus())
                .isEqualTo("CONFIRMED");
    }

    @Test
    void shouldIncrementAndPersistScheduleRevision()
            throws Exception {

        assertEquals(0L, currentScheduleRevision());

        reschedule(
                booking,
                token,
                UUID.randomUUID(),
                originalStart,
                0L,
                requestedStart,
                null
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.scheduleRevision").value(1))
                .andExpect(jsonPath("$.replayed").value(false));

        assertEquals(1L, currentScheduleRevision());
        assertEquals(1L, historyCount());
        assertEquals(1L, idempotencyCount());

        Long savedRevision = jdbc.queryForObject(
                """
                        SELECT result_schedule_revision
                        FROM public_booking_reschedule_idempotency
                        WHERE tenant_id = ?
                          AND booking_id = ?
                        """,
                Long.class,
                booking.tenantId(),
                booking.bookingId()
        );

        assertEquals(1L, savedRevision.longValue());
    }

    @Test
    void shouldRejectMissingExpectedScheduleRevision()
            throws Exception {

        Map<String, Object> body = new LinkedHashMap<>();

        body.put("expectedStart", originalStart.toString());
        body.put("start", requestedStart.toString());

        mvc.perform(
                        post(
                                "/api/v1/public/{slug}/bookings/{bookingId}/reschedule",
                                booking.slug(),
                                booking.bookingId()
                        )
                                .header(
                                        HttpHeaders.AUTHORIZATION,
                                        "Bearer " + token
                                )
                                .header(
                                        "Idempotency-Key",
                                        UUID.randomUUID().toString()
                                )
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(mapper.writeValueAsString(body))
                                .with(request -> {
                                    request.setRemoteAddr(CLIENT_IP);
                                    return request;
                                })
                )
                .andExpect(status().isBadRequest());

        assertEquals(0L, currentScheduleRevision());
        assertUnchanged();
    }

    @Test
    void shouldRejectNullExpectedScheduleRevision()
            throws Exception {

        reschedule(
                booking,
                token,
                UUID.randomUUID(),
                originalStart,
                null,
                requestedStart,
                null
        )
                .andExpect(status().isBadRequest());

        assertEquals(0L, currentScheduleRevision());
        assertUnchanged();
    }

    @Test
    void shouldRejectNegativeExpectedScheduleRevision()
            throws Exception {

        reschedule(
                booking,
                token,
                UUID.randomUUID(),
                originalStart,
                -1L,
                requestedStart,
                null
        )
                .andExpect(status().isBadRequest());

        assertEquals(0L, currentScheduleRevision());
        assertUnchanged();
    }

    @Test
    void shouldRejectFutureExpectedScheduleRevision()
            throws Exception {

        reschedule(
                booking,
                token,
                UUID.randomUUID(),
                originalStart,
                1L,
                requestedStart,
                null
        )
                .andExpect(status().isConflict());

        assertEquals(0L, currentScheduleRevision());
        assertUnchanged();
    }

    @Test
    void shouldRejectStaleRevisionEvenWhenExpectedStartMatches()
            throws Exception {

        reschedule(
                booking,
                token,
                UUID.randomUUID(),
                originalStart,
                0L,
                requestedStart,
                null
        )
                .andExpect(status().isOk());

        reschedule(
                booking,
                token,
                UUID.randomUUID(),
                requestedStart,
                0L,
                requestedStart.plusSeconds(3600),
                null
        )
                .andExpect(status().isConflict());

        assertEquals(requestedStart, currentStart());
        assertEquals(1L, currentScheduleRevision());
        assertEquals(1L, historyCount());
        assertEquals(1L, idempotencyCount());
    }

    @Test
    void shouldReplayOriginalRevisionAfterAnotherReschedule()
            throws Exception {

        UUID firstKey = UUID.randomUUID();

        Instant secondStart =
                requestedStart.plusSeconds(3600);

        reschedule(
                booking,
                token,
                firstKey,
                originalStart,
                0L,
                requestedStart,
                "Primeiro reagendamento"
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.scheduleRevision").value(1))
                .andExpect(jsonPath("$.replayed").value(false));

        reschedule(
                booking,
                token,
                UUID.randomUUID(),
                requestedStart,
                1L,
                secondStart,
                "Segundo reagendamento"
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.scheduleRevision").value(2));

        Instant updatedAtBeforeReplay = currentUpdatedAt();

        reschedule(
                booking,
                token,
                firstKey,
                originalStart,
                0L,
                requestedStart,
                "Primeiro reagendamento"
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.start")
                        .value(requestedStart.toString()))
                .andExpect(jsonPath("$.scheduleRevision").value(1))
                .andExpect(jsonPath("$.replayed").value(true));

        assertEquals(secondStart, currentStart());
        assertEquals(2L, currentScheduleRevision());
        assertEquals(updatedAtBeforeReplay, currentUpdatedAt());
        assertEquals(2L, historyCount());
        assertEquals(2L, idempotencyCount());
    }

    @Test
    void shouldRejectSameIdempotencyKeyWithDifferentRevision()
            throws Exception {

        UUID key = UUID.randomUUID();

        reschedule(
                booking,
                token,
                key,
                originalStart,
                0L,
                requestedStart,
                null
        )
                .andExpect(status().isOk());

        reschedule(
                booking,
                token,
                key,
                originalStart,
                1L,
                requestedStart,
                null
        )
                .andExpect(status().isConflict());

        assertEquals(requestedStart, currentStart());
        assertEquals(1L, currentScheduleRevision());
        assertEquals(1L, historyCount());
        assertEquals(1L, idempotencyCount());
    }

    // =========================================================
    // HELPERS HTTP
    // =========================================================

    private long rateLimitRequestCount(String policy) {

        return jdbc.queryForObject("""
                        SELECT COALESCE(SUM(request_count), 0)
                        FROM rate_limit_counters
                        WHERE policy = ?
                        """,
                Long.class,
                policy
        );
    }

    private Fixture fixtureAt(Instant start) {

        return new Fixture(
                fixture.tenantId(),
                fixture.slug(),
                fixture.serviceId(),
                fixture.professionalId(),
                start
        );
    }

    private ResultActions reschedule(
            PublicBookingFixture target,
            String rawToken,
            UUID key,
            Instant expectedStart,
            Instant newStart,
            String reason
    ) throws Exception {

        return reschedule(
                target,
                rawToken,
                key,
                expectedStart,
                0L,
                newStart,
                reason
        );
    }

    private ResultActions reschedule(
            PublicBookingFixture target,
            String rawToken,
            UUID key,
            Instant expectedStart,
            Long expectedScheduleRevision,
            Instant newStart,
            String reason
    ) throws Exception {

        return mvc.perform(
                request(
                        target,
                        rawToken,
                        key,
                        expectedStart,
                        expectedScheduleRevision,
                        newStart,
                        reason
                )
        );
    }

    private MockHttpServletRequestBuilder request(
            PublicBookingFixture target,
            String rawToken,
            UUID key,
            Instant expectedStart,
            Instant newStart,
            String reason
    ) throws Exception {

        return request(
                target,
                rawToken,
                key,
                expectedStart,
                0L,
                newStart,
                reason
        );
    }

    private MockHttpServletRequestBuilder request(
            PublicBookingFixture target,
            String rawToken,
            UUID key,
            Instant expectedStart,
            Long expectedScheduleRevision,
            Instant newStart,
            String reason
    ) throws Exception {

        Map<String, Object> body = new LinkedHashMap<>();

        body.put(
                "expectedStart",
                expectedStart == null
                        ? null
                        : expectedStart.toString()
        );

        body.put(
                "expectedScheduleRevision",
                expectedScheduleRevision
        );

        body.put(
                "start",
                newStart == null
                        ? null
                        : newStart.toString()
        );

        body.put("reason", reason);

        MockHttpServletRequestBuilder builder = post(
                "/api/v1/public/{slug}/bookings/{bookingId}/reschedule",
                target.slug(),
                target.bookingId()
        )
                .contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(body))
                .with(request -> {
                    request.setRemoteAddr(CLIENT_IP);
                    return request;
                });

        if (rawToken != null) {

            builder.header(
                    HttpHeaders.AUTHORIZATION,
                    "Bearer " + rawToken
            );
        }

        if (key != null) {

            builder.header(
                    "Idempotency-Key",
                    key.toString()
            );
        }

        return builder;
    }

    // =========================================================
    // HELPERS DE CREDENCIAL
    // =========================================================

    private String issueValidToken(
            PublicBookingFixture target
    ) {

        Instant now = Instant.now();

        return issueToken(
                target,
                now.minusSeconds(1),
                now.plusSeconds(1800),
                null
        );
    }

    private String issueToken(
            PublicBookingFixture target,
            Instant createdAt,
            Instant expiresAt,
            Instant revokedAt
    ) {

        String rawToken = crypto.generateToken();

        transactions.executeWithoutResult(status ->
                tokens.save(
                        new PublicBookingAccessToken(
                                UUID.randomUUID(),
                                target.tenantId(),
                                target.bookingId(),
                                crypto.hashToken(rawToken),
                                createdAt,
                                expiresAt,
                                revokedAt
                        )
                )
        );

        return rawToken;
    }

    // =========================================================
    // HELPERS DE PERSISTÊNCIA
    // =========================================================

    private void setBookingStatus(String status) {

        int updated = jdbc.update("""
                        UPDATE appointments
                        SET status = ?,
                            updated_at = clock_timestamp()
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                status,
                booking.tenantId(),
                booking.bookingId()
        );

        assertThat(updated).isEqualTo(1);
    }

    private void setPendingBooking(boolean expired) {

        Instant expiration = expired
                ? Instant.now().minusSeconds(60)
                : Instant.now().plusSeconds(600);

        int updated = jdbc.update("""
                        UPDATE appointments
                        SET status = 'PENDING_CONFIRMATION',
                            expires_at = ?,
                            updated_at = clock_timestamp()
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                Timestamp.from(expiration),
                booking.tenantId(),
                booking.bookingId()
        );

        assertThat(updated).isEqualTo(1);
    }

    private Instant currentStart() {

        return jdbc.queryForObject("""
                        SELECT start_at
                        FROM appointments
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                Timestamp.class,
                booking.tenantId(),
                booking.bookingId()
        ).toInstant();
    }

    private Instant currentExpiration() {

        return jdbc.queryForObject("""
                        SELECT expires_at
                        FROM appointments
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                Timestamp.class,
                booking.tenantId(),
                booking.bookingId()
        ).toInstant();
    }

    private Instant currentUpdatedAt() {

        return jdbc.queryForObject("""
                        SELECT updated_at
                        FROM appointments
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                Timestamp.class,
                booking.tenantId(),
                booking.bookingId()
        ).toInstant();
    }

    private String currentStatus() {

        return jdbc.queryForObject("""
                        SELECT status
                        FROM appointments
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                String.class,
                booking.tenantId(),
                booking.bookingId()
        );
    }

    private UUID customerId() {

        return jdbc.queryForObject("""
                        SELECT customer_id
                        FROM appointments
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                UUID.class,
                booking.tenantId(),
                booking.bookingId()
        );
    }

    private long historyCount() {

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

    private Map<String, Object> bookingSnapshots() {

        return jdbc.queryForMap("""
                        SELECT customer_id,
                               professional_id,
                               service_id,
                               service_name_snapshot,
                               duration_minutes_snapshot,
                               buffer_before_minutes_snapshot,
                               buffer_after_minutes_snapshot,
                               price_snapshot,
                               customer_message,
                               expires_at
                        FROM appointments
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                booking.tenantId(),
                booking.bookingId()
        );
    }

    private void assertUnchanged() {

        assertThat(currentStart())
                .isEqualTo(originalStart);

        assertThat(historyCount())
                .isZero();

        assertThat(idempotencyCount())
                .isZero();
    }

    private long currentScheduleRevision() {

        return jdbc.queryForObject(
                """
                        SELECT schedule_revision
                        FROM appointments
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                Long.class,
                booking.tenantId(),
                booking.bookingId()
        );
    }
}
