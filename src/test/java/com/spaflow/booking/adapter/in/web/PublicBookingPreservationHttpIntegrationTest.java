package com.spaflow.booking.adapter.in.web;

import com.spaflow.availability.application.port.out.BookingOccupancyPort;
import com.spaflow.booking.application.port.out.BookingRepositoryPort;
import com.spaflow.booking.application.usecase.ExpirePendingBookingsUseCase;
import com.spaflow.booking.application.usecase.PublicBookingAccessTokenCryptoService;
import com.spaflow.customer.application.usecase.OtpPayloadCryptoService;
import com.spaflow.shared.support.CatalogVisibilityHttpIntegrationTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class PublicBookingPreservationHttpIntegrationTest extends CatalogVisibilityHttpIntegrationTestSupport {

    @Autowired
    private OtpPayloadCryptoService payloadCrypto;

    @Autowired
    private PublicBookingAccessTokenCryptoService tokenCrypto;

    @Autowired
    private BookingRepositoryPort bookings;

    @Autowired
    private BookingOccupancyPort occupancy;

    @Autowired
    private ExpirePendingBookingsUseCase expirePendingBookings;

    private PublicBookingFixture booking;

    private String email;

    private enum CancellationCatalogMutation {

        SERVICE_DEACTIVATION,

        PROFESSIONAL_DEACTIVATION,

        ASSOCIATION_REMOVAL
    }

    private enum ExpirationCatalogMutation {

        SERVICE_UNPUBLICATION,

        PROFESSIONAL_UNPUBLICATION,

        BOTH_UNPUBLICATION,

        SERVICE_DEACTIVATION,

        PROFESSIONAL_DEACTIVATION,

        ASSOCIATION_REMOVAL
    }

    @BeforeEach
    void prepareBooking() throws Exception {

        grantPermission(
                managerA,
                tenantA.tenantId(),
                "tenant.bookings.manage"
        );

        booking = createPublicBooking(tenantA);

        email = booking.verificationId()
                + "@example.test";
    }

    // PUB-01
    @Test
    void shouldStartOtpWithUnpublishedService()
            throws Exception {

        unpublishService();

        UUID verificationId = startVerification();

        assertVerificationCreated(verificationId);
    }

    // PUB-02
    @Test
    void shouldStartOtpWithUnpublishedProfessional()
            throws Exception {

        unpublishProfessional();

        UUID verificationId = startVerification();

        assertVerificationCreated(verificationId);
    }

    // PUB-03
    @Test
    void shouldStartOtpWithBothResourcesUnpublished()
            throws Exception {

        unpublishBoth();

        UUID verificationId = startVerification();

        assertVerificationCreated(verificationId);
    }

    // PUB-04
    @Test
    void shouldVerifyOtpIssuedBeforeUnpublication()
            throws Exception {

        UUID verificationId = startVerification();

        String code = readCode(verificationId);

        unpublishBoth();

        String token = verifySuccessfully(
                verificationId,
                code
        );

        assertTokenPersisted(token);
    }

    // PUB-05
    @Test
    void shouldVerifyOtpIssuedAfterUnpublication()
            throws Exception {

        unpublishBoth();

        String token = authenticateCustomer();

        assertTokenPersisted(token);
    }

    // PUB-06
    @Test
    void shouldReadPendingBookingAfterUnpublication()
            throws Exception {

        unpublishBoth();

        String token = authenticateCustomer();

        assertBookingRead(
                token,
                "PENDING_CONFIRMATION"
        );
    }

    // PUB-07
    @Test
    void shouldReadConfirmedBookingAfterUnpublication()
            throws Exception {

        confirmBooking();

        unpublishBoth();

        String token = authenticateCustomer();

        assertBookingRead(
                token,
                "CONFIRMED"
        );
    }

    // PUB-08
    @Test
    void shouldPreserveAccessTokenAfterUnpublication()
            throws Exception {

        String token = authenticateCustomer();

        assertBookingRead(
                token,
                "PENDING_CONFIRMATION"
        );

        unpublishBoth();

        assertBookingRead(
                token,
                "PENDING_CONFIRMATION"
        );

        assertTokenPersisted(token);
    }

    // PUB-09
    @Test
    void shouldCancelPendingBookingAfterUnpublication()
            throws Exception {

        unpublishBoth();

        String token = authenticateCustomer();

        assertCancellation(
                token,
                "PENDING_CONFIRMATION"
        );
    }

    // PUB-10
    @Test
    void shouldCancelConfirmedBookingAfterUnpublication()
            throws Exception {

        confirmBooking();

        unpublishBoth();

        String token = authenticateCustomer();

        assertCancellation(
                token,
                "CONFIRMED"
        );
    }

    // PUB-11
    @Test
    void mustRejectReadWithoutTokenAfterUnpublication()
            throws Exception {

        unpublishBoth();

        Map<String, Object> before = bookingRow();

        long historyBefore = historyCount();

        mvc.perform(get(baseUrl()))
                .andExpect(status().isUnauthorized());

        assertThat(bookingRow()).isEqualTo(before);

        assertThat(historyCount())
                .isEqualTo(historyBefore);
    }

    // PUB-12
    @Test
    void mustRejectTokenFromAnotherTenant()
            throws Exception {

        PublicBookingFixture foreignBooking =
                createPublicBooking(tenantB);

        String foreignEmail =
                foreignBooking.verificationId()
                        + "@example.test";

        UUID foreignVerification = startVerification(
                foreignBooking,
                foreignEmail
        );

        String foreignCode = readCode(
                foreignBooking,
                foreignVerification
        );

        String foreignToken = verifySuccessfully(
                foreignBooking,
                foreignVerification,
                foreignCode
        );

        unpublishBoth();

        Map<String, Object> before = bookingRow();

        long historyBefore = historyCount();

        readBooking(booking, foreignToken)
                .andExpect(status().isUnauthorized());

        assertThat(bookingRow()).isEqualTo(before);

        assertThat(historyCount())
                .isEqualTo(historyBefore);

        // Controle positivo:
        // o token continua válido no tenant correto.
        readBooking(foreignBooking, foreignToken)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bookingId")
                        .value(
                                foreignBooking.bookingId()
                                        .toString()
                        ));
    }

    // PUB-13
    @Test
    void mustPreserveGenericResponseForIncorrectContact()
            throws Exception {

        unpublishBoth();

        UUID verificationId = startVerification(
                booking,
                "incorrect@example.test"
        );

        assertThat(countVerifications(verificationId))
                .isZero();

        assertThat(countNotifications(verificationId))
                .isZero();

        assertThat(countTokens()).isZero();
    }

    // PUB-14
    @Test
    void mustRejectOtpReuseAfterUnpublication()
            throws Exception {

        unpublishBoth();

        UUID verificationId = startVerification();

        String code = readCode(verificationId);

        String token = verifySuccessfully(
                verificationId,
                code
        );

        verifyRequest(
                booking,
                verificationId,
                code
        )
                .andExpect(status().isBadRequest())
                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL,
                        "no-store"
                ));

        assertThat(countTokens()).isEqualTo(1);

        assertTokenPersisted(token);
    }

    // PUB-LIB-01 a PUB-LIB-06
    @ParameterizedTest(
            name = "confirmed={0}, mutation={1}"
    )
    @CsvSource({
            "false, SERVICE_DEACTIVATION",
            "false, PROFESSIONAL_DEACTIVATION",
            "false, ASSOCIATION_REMOVAL",
            "true, SERVICE_DEACTIVATION",
            "true, PROFESSIONAL_DEACTIVATION",
            "true, ASSOCIATION_REMOVAL"
    })
    void shouldCancelPublicBookingAfterOperationalEligibilityLoss(
            boolean confirmed,
            CancellationCatalogMutation mutation
    ) throws Exception {

        // =====================================================
        // 1. PREPARAÇÃO DO AGENDAMENTO
        // =====================================================

        if (confirmed) {
            confirmBooking();
        }

        String expectedStatus = confirmed
                ? "CONFIRMED"
                : "PENDING_CONFIRMATION";

        Map<String, Object> before = bookingRow();

        long historyBefore = historyCount();

        boolean serviceVisibilityBefore =
                serviceVisible(tenantA);

        boolean professionalVisibilityBefore =
                professionalVisible(tenantA);

        assertThat(before.get("status"))
                .isEqualTo(expectedStatus);

        assertThat(
                bookings.isOperationallyEligible(
                        tenantA.tenantId(),
                        tenantA.professionalId(),
                        tenantA.serviceId()
                )
        ).isTrue();

        assertThat(physicalOccupancyCount())
                .isEqualTo(1L);

        // =====================================================
        // 2. CAPTURA DA OCUPAÇÃO ORIGINAL
        // =====================================================

        Instant from = tenantA.start()
                .minusSeconds(3600);

        Instant to = tenantA.start()
                .plusSeconds(7200);

        var logicalBefore =
                occupancy.findOccupiedIntervals(
                        tenantA.tenantId(),
                        tenantA.professionalId(),
                        from,
                        to
                );

        var physicalBefore =
                occupancy.findPhysicalOccupiedIntervals(
                        tenantA.tenantId(),
                        tenantA.professionalId(),
                        from,
                        to,
                        null
                );

        assertThat(logicalBefore)
                .hasSize(1);

        assertThat(physicalBefore)
                .hasSize(1);

        // =====================================================
        // 3. ALTERAÇÃO DO CATÁLOGO
        // =====================================================

        applyCancellationCatalogMutation(mutation);

        assertCancellationCatalogMutation(mutation);

        assertThat(
                bookings.isOperationallyEligible(
                        tenantA.tenantId(),
                        tenantA.professionalId(),
                        tenantA.serviceId()
                )
        ).isFalse();

        // A alteração comercial não pode cancelar a reserva.

        assertThat(bookingRow())
                .isEqualTo(before);

        assertThat(historyCount())
                .isEqualTo(historyBefore);

        assertThat(physicalOccupancyCount())
                .isEqualTo(1L);

        assertThat(
                occupancy.findOccupiedIntervals(
                        tenantA.tenantId(),
                        tenantA.professionalId(),
                        from,
                        to
                )
        ).isEqualTo(logicalBefore);

        assertThat(
                occupancy.findPhysicalOccupiedIntervals(
                        tenantA.tenantId(),
                        tenantA.professionalId(),
                        from,
                        to,
                        null
                )
        ).isEqualTo(physicalBefore);

        // =====================================================
        // 4. AUTENTICAÇÃO DO CLIENTE APÓS A ALTERAÇÃO
        // =====================================================

        String token = authenticateCustomer();

        assertTokenPersisted(token);

        assertBookingRead(
                token,
                expectedStatus
        );

        // =====================================================
        // 5. VALIDAÇÃO DAS AÇÕES DISPONÍVEIS
        // =====================================================

        readBooking(booking, token)
                .andExpect(status().isOk())
                .andExpect(
                        header().string(
                                HttpHeaders.CACHE_CONTROL,
                                "no-store"
                        )
                )
                .andExpect(
                        jsonPath("$.actions.canCancel")
                                .value(true)
                )
                .andExpect(
                        jsonPath("$.actions.canReschedule")
                                .value(false)
                );

        assertThat(bookingRow())
                .isEqualTo(before);

        assertThat(historyCount())
                .isEqualTo(historyBefore);

        // =====================================================
        // 6. CANCELAMENTO PÚBLICO
        // =====================================================

        assertCancellation(
                token,
                expectedStatus,
                "Cancelamento apos perda de elegibilidade"
        );

        // =====================================================
        // 7. LIBERAÇÃO DA OCUPAÇÃO
        // =====================================================

        assertThat(
                occupancy.findOccupiedIntervals(
                        tenantA.tenantId(),
                        tenantA.professionalId(),
                        from,
                        to
                )
        ).isEmpty();

        assertThat(
                occupancy.findPhysicalOccupiedIntervals(
                        tenantA.tenantId(),
                        tenantA.professionalId(),
                        from,
                        to,
                        null
                )
        ).isEmpty();

        assertThat(physicalOccupancyCount())
                .isZero();

        // =====================================================
        // 8. PRESERVAÇÃO DOS DADOS DO AGENDAMENTO
        // =====================================================

        Map<String, Object> after = bookingRow();

        assertThat(after.get("status"))
                .isEqualTo("CANCELLED");

        assertThat(after.get("updated_at"))
                .isNotNull();

        Map<String, Object> preservedBefore =
                new HashMap<>(before);

        Map<String, Object> preservedAfter =
                new HashMap<>(after);

        preservedBefore.remove("status");
        preservedBefore.remove("updated_at");

        preservedAfter.remove("status");
        preservedAfter.remove("updated_at");

        assertThat(preservedAfter)
                .isEqualTo(preservedBefore);

        assertThat(historyCount())
                .isEqualTo(historyBefore + 1);

        // =====================================================
        // 9. CATÁLOGO CONTINUA INDISPONÍVEL
        // =====================================================

        assertCancellationCatalogMutation(mutation);

        assertThat(
                bookings.isOperationallyEligible(
                        tenantA.tenantId(),
                        tenantA.professionalId(),
                        tenantA.serviceId()
                )
        ).isFalse();

        assertThat(serviceVisible(tenantA))
                .isEqualTo(serviceVisibilityBefore);

        assertThat(professionalVisible(tenantA))
                .isEqualTo(professionalVisibilityBefore);
    }

    // =====================================================
    // AUTENTICAÇÃO PÚBLICA
    // =====================================================

    private String authenticateCustomer()
            throws Exception {

        UUID verificationId = startVerification();

        assertVerificationCreated(verificationId);

        String code = readCode(verificationId);

        return verifySuccessfully(
                verificationId,
                code
        );
    }

    private UUID startVerification()
            throws Exception {

        return startVerification(booking, email);
    }

    private UUID startVerification(
            PublicBookingFixture target,
            String contact
    ) throws Exception {

        String response = mvc.perform(
                        post(
                                baseUrl(target)
                                        + "/access-verifications"
                        )
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content("""
                                        {
                                            "contact": "%s"
                                        }
                                        """.formatted(contact))
                )
                .andExpect(status().isAccepted())
                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL,
                        "no-store"
                ))
                .andExpect(jsonPath("$.verificationId")
                        .isNotEmpty())
                .andExpect(jsonPath("$.expiresAt")
                        .isNotEmpty())
                .andExpect(jsonPath("$.channel")
                        .doesNotExist())
                .andExpect(jsonPath("$.contact")
                        .doesNotExist())
                .andReturn()
                .getResponse()
                .getContentAsString();

        return UUID.fromString(
                mapper.readTree(response)
                        .get("verificationId")
                        .stringValue()
        );
    }

    private ResultActions verifyRequest(
            PublicBookingFixture target,
            UUID verificationId,
            String code
    ) throws Exception {

        return mvc.perform(
                post(
                        baseUrl(target)
                                + "/access-verifications"
                                + "/{verificationId}/verify",
                        verificationId
                )
                        .contentType(
                                MediaType.APPLICATION_JSON
                        )
                        .content("""
                                {
                                    "code": "%s"
                                }
                                """.formatted(code))
        );
    }

    private String verifySuccessfully(
            UUID verificationId,
            String code
    ) throws Exception {

        return verifySuccessfully(
                booking,
                verificationId,
                code
        );
    }

    private String verifySuccessfully(
            PublicBookingFixture target,
            UUID verificationId,
            String code
    ) throws Exception {

        String response = verifyRequest(
                target,
                verificationId,
                code
        )
                .andExpect(status().isOk())
                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL,
                        "no-store"
                ))
                .andExpect(jsonPath("$.verified")
                        .value(true))
                .andExpect(jsonPath("$.accessToken")
                        .isNotEmpty())
                .andExpect(jsonPath("$.expiresAt")
                        .isNotEmpty())
                .andReturn()
                .getResponse()
                .getContentAsString();

        String token = mapper.readTree(response)
                .get("accessToken")
                .stringValue();

        assertThat(
                token.matches("[A-Za-z0-9_-]{43}")
        ).isTrue();

        Boolean consumed = jdbc.queryForObject("""
                        SELECT consumed_at IS NOT NULL
                        FROM public_customer_verifications
                        WHERE tenant_id = ?
                          AND id = ?
                          AND purpose = 'BOOKING_MANAGEMENT'
                        """,
                Boolean.class,
                target.tenantId(),
                verificationId
        );

        assertThat(consumed).isTrue();

        return token;
    }

    // =====================================================
    // RECUPERAÇÃO DO OTP NO OUTBOX DE TESTE
    // =====================================================

    private String readCode(UUID verificationId) {

        return readCode(booking, verificationId);
    }

    private String readCode(
            PublicBookingFixture target,
            UUID verificationId
    ) {

        EncryptedPayload payload = jdbc.queryForObject("""
                        SELECT id, encrypted_payload
                        FROM otp_notification_outbox
                        WHERE tenant_id = ?
                          AND verification_id = ?
                          AND status = 'PENDING'
                        ORDER BY created_at DESC, id DESC
                        LIMIT 1
                        """,
                (rs, rowNum) -> new EncryptedPayload(
                        rs.getObject("id", UUID.class),
                        rs.getString("encrypted_payload")
                ),
                target.tenantId(),
                verificationId
        );

        assertThat(payload).isNotNull();

        String plaintext = payloadCrypto.decrypt(
                target.tenantId(),
                payload.id(),
                payload.encrypted()
        );

        String code = plaintext.split("\n", 2)[0];

        assertThat(code.matches("[0-9]{6}"))
                .isTrue();

        return code;
    }

    private record EncryptedPayload(
            UUID id,
            String encrypted
    ) {

        @Override
        public String toString() {

            return "EncryptedPayload[REDACTED]";
        }
    }

    // =====================================================
    // CONSULTA PÚBLICA
    // =====================================================

    private ResultActions readBooking(
            PublicBookingFixture target,
            String token
    ) throws Exception {

        return mvc.perform(
                get(baseUrl(target))
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                "Bearer " + token
                        )
        );
    }

    private void assertBookingRead(
            String token,
            String expectedStatus
    ) throws Exception {

        Map<String, Object> before = bookingRow();

        long historyBefore = historyCount();

        readBooking(booking, token)
                .andExpect(status().isOk())
                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL,
                        "no-store"
                ))
                .andExpect(jsonPath("$.bookingId")
                        .value(booking.bookingId().toString()))
                .andExpect(jsonPath("$.serviceId")
                        .value(tenantA.serviceId().toString()))
                .andExpect(jsonPath("$.professionalId")
                        .value(tenantA.professionalId().toString()))
                .andExpect(jsonPath("$.status")
                        .value(expectedStatus))
                .andExpect(jsonPath("$.actions.canCancel")
                        .value(true));

        assertThat(bookingRow()).isEqualTo(before);

        assertThat(historyCount())
                .isEqualTo(historyBefore);
    }

    // =====================================================
    // CANCELAMENTO PÚBLICO
    // =====================================================

    private void assertCancellation(
            String token,
            String previousStatus
    ) throws Exception {

        assertCancellation(
                token,
                previousStatus,
                "Cancelamento apos despublicacao"
        );

        assertThat(serviceVisible(tenantA))
                .isFalse();

        assertThat(professionalVisible(tenantA))
                .isFalse();
    }

    private void assertCancellation(
            String token,
            String previousStatus,
            String reason
    ) throws Exception {

        Map<String, Object> before = bookingRow();

        long historyBefore = historyCount();

        assertThat(before.get("status"))
                .isEqualTo(previousStatus);

        mvc.perform(
                        post(baseUrl() + "/cancel")
                                .header(
                                        HttpHeaders.AUTHORIZATION,
                                        "Bearer " + token
                                )
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content("""
                                    {
                                        "reason": "%s"
                                    }
                                    """.formatted(reason))
                )
                .andExpect(status().isOk())
                .andExpect(
                        header().string(
                                HttpHeaders.CACHE_CONTROL,
                                "no-store"
                        )
                )
                .andExpect(
                        jsonPath("$.bookingId")
                                .value(
                                        booking.bookingId()
                                                .toString()
                                )
                )
                .andExpect(
                        jsonPath("$.status")
                                .value("CANCELLED")
                )
                .andExpect(
                        jsonPath("$.actions.canCancel")
                                .value(false)
                )
                .andExpect(
                        jsonPath("$.actions.canReschedule")
                                .value(false)
                );

        Map<String, Object> after = bookingRow();

        assertThat(after.get("status"))
                .isEqualTo("CANCELLED");

        assertThat(after)
                .containsAllEntriesOf(
                        preservedFields(before)
                );

        assertThat(historyCount())
                .isEqualTo(historyBefore + 1);

        assertCancellationHistory(
                previousStatus,
                reason,
                (UUID) before.get("customer_id")
        );

        assertThat(physicalOccupancyCount())
                .isZero();
    }

    private Map<String, Object> preservedFields(
            Map<String, Object> before
    ) {

        return Map.ofEntries(
                Map.entry(
                        "customer_id",
                        before.get("customer_id")
                ),
                Map.entry(
                        "professional_id",
                        before.get("professional_id")
                ),
                Map.entry(
                        "service_id",
                        before.get("service_id")
                ),
                Map.entry(
                        "service_name_snapshot",
                        before.get("service_name_snapshot")
                ),
                Map.entry(
                        "duration_minutes_snapshot",
                        before.get("duration_minutes_snapshot")
                ),
                Map.entry(
                        "buffer_before_minutes_snapshot",
                        before.get("buffer_before_minutes_snapshot")
                ),
                Map.entry(
                        "buffer_after_minutes_snapshot",
                        before.get("buffer_after_minutes_snapshot")
                ),
                Map.entry(
                        "price_snapshot",
                        before.get("price_snapshot")
                ),
                Map.entry(
                        "start_at",
                        before.get("start_at")
                ),
                Map.entry(
                        "end_at",
                        before.get("end_at")
                ),
                Map.entry(
                        "occupied_start_at",
                        before.get("occupied_start_at")
                ),
                Map.entry(
                        "occupied_end_at",
                        before.get("occupied_end_at")
                ),
                Map.entry(
                        "schedule_revision",
                        before.get("schedule_revision")
                )
        );
    }

    private void assertCancellationHistory(
            String previousStatus,
            String reason,
            UUID customerId
    ) {

        Map<String, Object> history =
                jdbc.queryForMap("""
                                SELECT
                                    previous_status,
                                    new_status,
                                    changed_by,
                                    actor_type,
                                    actor_customer_id,
                                    reason
                                FROM appointment_status_history
                                WHERE tenant_id = ?
                                  AND appointment_id = ?
                                  AND new_status = 'CANCELLED'
                                """,
                        booking.tenantId(),
                        booking.bookingId()
                );

        assertThat(history.get("previous_status"))
                .isEqualTo(previousStatus);

        assertThat(history.get("new_status"))
                .isEqualTo("CANCELLED");

        assertThat(history.get("actor_type"))
                .isEqualTo("PUBLIC_CUSTOMER");

        assertThat(history.get("actor_customer_id"))
                .isEqualTo(customerId);

        assertThat(history.get("changed_by"))
                .isNull();

        assertThat(history.get("reason"))
                .isEqualTo(reason);
    }

    // =====================================================
    // OPERAÇÕES ADMINISTRATIVAS
    // =====================================================

    private void confirmBooking() throws Exception {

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
    // VALIDAÇÕES DE PERSISTÊNCIA
    // =====================================================

    private void assertVerificationCreated(
            UUID verificationId
    ) {

        assertThat(countVerifications(verificationId))
                .isEqualTo(1);

        assertThat(countNotifications(verificationId))
                .isEqualTo(1);

        Map<String, Object> verification =
                jdbc.queryForMap("""
                                SELECT
                                    booking_id,
                                    purpose,
                                    verification_channel,
                                    consumed_at
                                FROM public_customer_verifications
                                WHERE tenant_id = ?
                                  AND id = ?
                                """,
                        booking.tenantId(),
                        verificationId
                );

        assertThat(verification.get("booking_id"))
                .isEqualTo(booking.bookingId());

        assertThat(verification.get("purpose"))
                .isEqualTo("BOOKING_MANAGEMENT");

        assertThat(verification.get("verification_channel"))
                .isEqualTo("EMAIL");

        assertThat(verification.get("consumed_at"))
                .isNull();
    }

    private void assertTokenPersisted(String token) {

        String storedHash = jdbc.queryForObject("""
                        SELECT token_hash
                        FROM public_booking_access_tokens
                        WHERE tenant_id = ?
                          AND booking_id = ?
                        """,
                String.class,
                booking.tenantId(),
                booking.bookingId()
        );

        assertThat(storedHash)
                .isEqualTo(tokenCrypto.hashToken(token));

        assertThat(storedHash.equals(token))
                .isFalse();

        assertThat(countTokens()).isEqualTo(1);
    }

    private int countVerifications(
            UUID verificationId
    ) {

        return jdbc.queryForObject("""
                        SELECT COUNT(*)
                        FROM public_customer_verifications
                        WHERE tenant_id = ?
                          AND id = ?
                          AND purpose = 'BOOKING_MANAGEMENT'
                        """,
                Integer.class,
                booking.tenantId(),
                verificationId
        );
    }

    private int countNotifications(
            UUID verificationId
    ) {

        return jdbc.queryForObject("""
                        SELECT COUNT(*)
                        FROM otp_notification_outbox
                        WHERE tenant_id = ?
                          AND verification_id = ?
                        """,
                Integer.class,
                booking.tenantId(),
                verificationId
        );
    }

    private int countTokens() {

        return jdbc.queryForObject("""
                        SELECT COUNT(*)
                        FROM public_booking_access_tokens
                        WHERE tenant_id = ?
                          AND booking_id = ?
                        """,
                Integer.class,
                booking.tenantId(),
                booking.bookingId()
        );
    }

    private Map<String, Object> bookingRow() {

        return jdbc.queryForMap("""
                        SELECT *
                        FROM appointments
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                booking.tenantId(),
                booking.bookingId()
        );
    }

    private long historyCount() {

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

    private long physicalOccupancyCount() {

        return jdbc.queryForObject("""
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
                booking.tenantId(),
                booking.bookingId()
        );
    }

    // =====================================================
    // ENDPOINTS
    // =====================================================

    private String baseUrl() {

        return baseUrl(booking);
    }

    private String baseUrl(
            PublicBookingFixture target
    ) {

        return "/api/v1/public/"
                + target.slug()
                + "/bookings/"
                + target.bookingId();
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
                        .andExpect(
                                jsonPath("$.status")
                                        .value("INACTIVE")
                        );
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
                        .andExpect(
                                jsonPath("$.status")
                                        .value("INACTIVE")
                        );
            }

            case ASSOCIATION_REMOVAL -> {

                mvc.perform(
                                delete(
                                        "/api/v1/professionals/{id}/services/{serviceId}",
                                        tenantA.professionalId(),
                                        tenantA.serviceId()
                                )
                                        .with(managerIdentity())
                        )
                        .andExpect(status().isNoContent());
            }
        }
    }

    private void assertCancellationCatalogMutation(
            CancellationCatalogMutation mutation
    ) {

        switch (mutation) {

            case SERVICE_DEACTIVATION -> {

                String serviceStatus =
                        jdbc.queryForObject(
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

                String professionalStatus =
                        jdbc.queryForObject(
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

                Long associationCount =
                        jdbc.queryForObject(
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

                assertThat(associationCount)
                        .isZero();
            }
        }
    }
}
