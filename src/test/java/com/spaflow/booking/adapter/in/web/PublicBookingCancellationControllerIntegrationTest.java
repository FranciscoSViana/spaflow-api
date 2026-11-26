package com.spaflow.booking.adapter.in.web;

import com.spaflow.booking.application.port.out.BookingHistoryRepositoryPort;
import com.spaflow.booking.application.port.out.PublicBookingAccessTokenRepositoryPort;
import com.spaflow.booking.application.usecase.PublicBookingAccessTokenCryptoService;
import com.spaflow.booking.domain.model.BookingActorType;
import com.spaflow.booking.domain.model.BookingStatus;
import com.spaflow.booking.domain.model.BookingStatusHistory;
import com.spaflow.booking.domain.model.PublicBookingAccessToken;
import com.spaflow.booking.support.PublicBookingIntegrationTestSupport;
import com.spaflow.shared.application.usecase.RateLimitService;
import com.spaflow.shared.config.RateLimitProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@TestPropertySource(properties = {
        "spaflow.security.rate-limit.policies[BOOKING_ACCESS_CANCEL_IP].limit=20",
        "spaflow.security.rate-limit.policies[BOOKING_ACCESS_CANCEL_IP].window=PT1H",
        "spaflow.security.rate-limit.policies[BOOKING_ACCESS_CANCEL_BOOKING].limit=10",
        "spaflow.security.rate-limit.policies[BOOKING_ACCESS_CANCEL_BOOKING].window=PT1H"
})
@DirtiesContext(
        classMode = DirtiesContext.ClassMode.AFTER_CLASS
)
class PublicBookingCancellationControllerIntegrationTest extends PublicBookingIntegrationTestSupport {

    private static final String CLIENT_IP = "192.0.2.100";

    private static final String CANCEL_IP_POLICY = "BOOKING_ACCESS_CANCEL_IP";

    private static final String CANCEL_BOOKING_POLICY = "BOOKING_ACCESS_CANCEL_BOOKING";

    @Autowired
    private PublicBookingAccessTokenRepositoryPort tokens;

    @Autowired
    private PublicBookingAccessTokenCryptoService crypto;

    @Autowired
    private BookingHistoryRepositoryPort historyRepository;

    @Autowired
    private RateLimitService rateLimit;

    @Autowired
    private RateLimitProperties rateLimitProperties;

    private Fixture fixture;

    private PublicBookingFixture booking;

    @BeforeEach
    void prepareBooking() throws Exception {

        fixture = createFixture();

        booking = createPublicBooking(fixture);
    }

    // =========================================================
    // CANCELAMENTO FUNCIONAL
    // =========================================================

    @Test
    void shouldCancelConfirmedBooking() throws Exception {

        setBookingStatus("CONFIRMED");

        String token = issueValidToken(booking);

        assertCancelled(
                cancel(booking, token, "Imprevisto pessoal"),
                booking
        );

        assertThat(currentStatus(booking))
                .isEqualTo("CANCELLED");

        assertThat(cancellationHistory(booking))
                .hasSize(1);

        BookingStatusHistory history =
                cancellationHistory(booking).getFirst();

        assertThat(history.previousStatus())
                .isEqualTo(BookingStatus.CONFIRMED);

        assertThat(history.newStatus())
                .isEqualTo(BookingStatus.CANCELLED);

        assertThat(history.actorType())
                .isEqualTo(BookingActorType.PUBLIC_CUSTOMER);

        assertThat(history.actorCustomerId())
                .isEqualTo(customerId(booking));

        assertThat(history.changedBy())
                .isNull();

        assertThat(history.reason())
                .isEqualTo("Imprevisto pessoal");
    }

    @Test
    void shouldCancelPendingBookingBeforeExpiration()
            throws Exception {

        setPendingBooking(false);

        String token = issueValidToken(booking);

        assertCancelled(
                cancel(booking, token, "Desistencia"),
                booking
        );

        assertThat(currentStatus(booking))
                .isEqualTo("CANCELLED");

        assertThat(cancellationHistory(booking))
                .singleElement()
                .satisfies(history -> {

                    assertThat(history.previousStatus())
                            .isEqualTo(
                                    BookingStatus.PENDING_CONFIRMATION
                            );

                    assertThat(history.actorType())
                            .isEqualTo(
                                    BookingActorType.PUBLIC_CUSTOMER
                            );
                });
    }

    @Test
    void shouldCancelWithoutRequestBody()
            throws Exception {

        String token = issueValidToken(booking);

        assertCancelled(
                cancel(booking, token, null),
                booking
        );

        assertThat(cancellationHistory(booking))
                .singleElement()
                .satisfies(history ->
                        assertThat(history.reason()).isNull()
                );
    }

    @Test
    void shouldNormalizeCancellationReason()
            throws Exception {

        String token = issueValidToken(booking);

        assertCancelled(
                cancel(
                        booking,
                        token,
                        "   Imprevisto pessoal   "
                ),
                booking
        );

        assertThat(cancellationHistory(booking))
                .singleElement()
                .satisfies(history ->
                        assertThat(history.reason())
                                .isEqualTo("Imprevisto pessoal")
                );
    }

    @Test
    void shouldNormalizeBlankReasonToNull()
            throws Exception {

        String token = issueValidToken(booking);

        assertCancelled(
                cancel(booking, token, "    "),
                booking
        );

        assertThat(cancellationHistory(booking))
                .singleElement()
                .satisfies(history ->
                        assertThat(history.reason()).isNull()
                );
    }

    @Test
    void shouldRejectReasonLongerThan500Characters()
            throws Exception {

        String token = issueValidToken(booking);

        String previousStatus = currentStatus(booking);

        cancel(booking, token, "A".repeat(501))
                .andExpect(status().isBadRequest())
                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL,
                        "no-store"
                ));

        assertUnchanged(booking, previousStatus);
    }

    @Test
    void shouldAcceptReasonWithExactly500Characters()
            throws Exception {

        String token = issueValidToken(booking);

        String reason = "A".repeat(500);

        assertCancelled(
                cancel(booking, token, reason),
                booking
        );

        assertThat(cancellationHistory(booking))
                .singleElement()
                .satisfies(history ->
                        assertThat(history.reason())
                                .isEqualTo(reason)
                );
    }

    // =========================================================
    // IDEMPOTENCIA
    // =========================================================

    @Test
    void shouldNotDuplicateHistoryOnRepeatedCancellation()
            throws Exception {

        String token = issueValidToken(booking);

        assertCancelled(
                cancel(booking, token, "Primeiro motivo"),
                booking
        );

        UUID historyId = cancellationHistory(booking)
                .getFirst()
                .id();

        Instant updatedAt = bookingUpdatedAt(booking);

        assertCancelled(
                cancel(booking, token, "Segundo motivo"),
                booking
        );

        assertThat(cancellationHistory(booking))
                .singleElement()
                .satisfies(history -> {

                    assertThat(history.id())
                            .isEqualTo(historyId);

                    assertThat(history.reason())
                            .isEqualTo("Primeiro motivo");
                });

        assertThat(bookingUpdatedAt(booking))
                .isEqualTo(updatedAt);
    }

    @Test
    void shouldAllowConsultationAfterCancellation()
            throws Exception {

        String token = issueValidToken(booking);

        assertCancelled(
                cancel(booking, token, null),
                booking
        );

        mvc.perform(
                        get(path(booking))
                                .header(
                                        HttpHeaders.AUTHORIZATION,
                                        "Bearer " + token
                                )
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status")
                        .value("CANCELLED"))
                .andExpect(jsonPath("$.actions.canCancel")
                        .value(false))
                .andExpect(jsonPath("$.actions.canReschedule")
                        .value(false))
                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL,
                        "no-store"
                ));
    }

    // =========================================================
    // REGRAS DE NEGOCIO
    // =========================================================

    @Test
    void shouldRejectCancellationOutsideMinimumNotice()
            throws Exception {

        setBookingStatus("CONFIRMED");

        moveBookingToHoursFromNow(6);

        String token = issueValidToken(booking);

        cancel(booking, token, null)
                .andExpect(status().isConflict());

        assertUnchanged(booking, "CONFIRMED");
    }

    @Test
    void shouldRejectCancellationAfterBookingStarted()
            throws Exception {

        setBookingStatus("CONFIRMED");

        moveBookingToHoursFromNow(-1);

        String token = issueValidToken(booking);

        cancel(booking, token, null)
                .andExpect(status().isConflict());

        assertUnchanged(booking, "CONFIRMED");
    }

    @Test
    void shouldRejectExpiredPendingBooking()
            throws Exception {

        setPendingBooking(true);

        String token = issueValidToken(booking);

        cancel(booking, token, null)
                .andExpect(status().isConflict());

        assertUnchanged(
                booking,
                "PENDING_CONFIRMATION"
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "COMPLETED",
            "NO_SHOW",
            "EXPIRED"
    })
    void shouldRejectTerminalBookingStatus(
            String terminalStatus
    ) throws Exception {

        setBookingStatus(terminalStatus);

        String token = issueValidToken(booking);

        cancel(booking, token, null)
                .andExpect(status().isConflict());

        assertUnchanged(booking, terminalStatus);
    }

    // =========================================================
    // AUTORIZACAO E ISOLAMENTO MULTI-TENANT
    // =========================================================

    @Test
    void shouldRejectMissingCredential()
            throws Exception {

        String previousStatus = currentStatus(booking);

        cancel(booking, null, null)
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL,
                        "no-store"
                ));

        assertUnchanged(booking, previousStatus);
    }

    @Test
    void shouldRejectUnknownCredential()
            throws Exception {

        String previousStatus = currentStatus(booking);

        cancel(
                booking,
                crypto.generateToken(),
                null
        ).andExpect(status().isUnauthorized());

        assertUnchanged(booking, previousStatus);
    }

    @Test
    void shouldRejectExpiredCredential()
            throws Exception {

        Instant now = Instant.now();

        String previousStatus = currentStatus(booking);

        String token = issueToken(
                booking,
                now.minusSeconds(120),
                now.minusSeconds(60),
                null
        );

        cancel(booking, token, null)
                .andExpect(status().isUnauthorized());

        assertUnchanged(booking, previousStatus);
    }

    @Test
    void shouldRejectRevokedCredential()
            throws Exception {

        Instant now = Instant.now();

        String previousStatus = currentStatus(booking);

        String token = issueToken(
                booking,
                now.minusSeconds(60),
                now.plusSeconds(1800),
                now.minusSeconds(30)
        );

        cancel(booking, token, null)
                .andExpect(status().isUnauthorized());

        assertUnchanged(booking, previousStatus);
    }

    @Test
    void shouldRejectCredentialFromAnotherTenant()
            throws Exception {

        String token = issueValidToken(booking);

        PublicBookingFixture anotherBooking =
                createPublicBooking();

        String originalStatus = currentStatus(booking);

        String anotherStatus =
                currentStatus(anotherBooking);

        cancel(anotherBooking, token, null)
                .andExpect(status().isUnauthorized());

        assertUnchanged(booking, originalStatus);

        assertUnchanged(
                anotherBooking,
                anotherStatus
        );
    }

    @Test
    void shouldRejectCredentialForAnotherBookingId()
            throws Exception {

        String token = issueValidToken(booking);

        String previousStatus = currentStatus(booking);

        mvc.perform(
                        post("/api/v1/public/"
                                + booking.slug()
                                + "/bookings/"
                                + UUID.randomUUID()
                                + "/cancel")
                                .header(
                                        HttpHeaders.AUTHORIZATION,
                                        "Bearer " + token
                                )
                )
                .andExpect(status().isUnauthorized());

        assertUnchanged(booking, previousStatus);
    }

    @Test
    void shouldRejectCancellationWhenPublicBookingIsDisabled()
            throws Exception {

        String token = issueValidToken(booking);

        String previousStatus = currentStatus(booking);

        jdbc.update("""
                        UPDATE tenant_settings
                        SET public_booking_enabled = FALSE
                        WHERE tenant_id = ?
                        """,
                booking.tenantId()
        );

        cancel(booking, token, null)
                .andExpect(status().isNotFound());

        assertUnchanged(booking, previousStatus);
    }

    // =========================================================
    // RATE LIMITING
    // =========================================================

    @Test
    void shouldEnforceIpLimitBeforeAuthorization()
            throws Exception {

        String previousStatus = currentStatus(booking);

        exhaustQuota(CANCEL_IP_POLICY, CLIENT_IP);

        assertRateLimited(
                cancel(booking, null, null)
        );

        assertUnchanged(booking, previousStatus);

        assertThat(counterCount(CANCEL_BOOKING_POLICY))
                .isZero();
    }

    @Test
    void shouldEnforceAuthorizedBookingLimit()
            throws Exception {

        String token = issueValidToken(booking);

        String previousStatus = currentStatus(booking);

        exhaustQuota(
                CANCEL_BOOKING_POLICY,
                booking.tenantId()
                        + ":"
                        + booking.bookingId()
        );

        assertRateLimited(
                cancel(booking, token, null)
        );

        assertUnchanged(booking, previousStatus);
    }

    @Test
    void shouldNotConsumeBookingQuotaForInvalidCredential()
            throws Exception {

        String previousStatus = currentStatus(booking);

        cancel(
                booking,
                crypto.generateToken(),
                null
        ).andExpect(status().isUnauthorized());

        assertThat(counterCount(CANCEL_IP_POLICY))
                .isEqualTo(1);

        assertThat(counterCount(CANCEL_BOOKING_POLICY))
                .isZero();

        assertUnchanged(booking, previousStatus);
    }

    @Test
    void shouldIsolateCancellationQuotaBetweenBookings()
            throws Exception {

        PublicBookingFixture anotherBooking =
                createPublicBooking();

        String firstToken = issueValidToken(booking);

        String secondToken =
                issueValidToken(anotherBooking);

        String previousStatus = currentStatus(booking);

        exhaustQuota(
                CANCEL_BOOKING_POLICY,
                booking.tenantId()
                        + ":"
                        + booking.bookingId()
        );

        assertRateLimited(
                cancel(booking, firstToken, null)
        );

        assertCancelled(
                cancel(anotherBooking, secondToken, null),
                anotherBooking
        );

        assertUnchanged(booking, previousStatus);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            CANCEL_IP_POLICY,
            CANCEL_BOOKING_POLICY
    })
    void shouldFailClosedWhenRateLimitIsUnavailable(
            String policy
    ) throws Exception {

        String token = issueValidToken(booking);

        String previousStatus = currentStatus(booking);

        jdbc.execute("""
                ALTER TABLE rate_limit_counters
                ADD CONSTRAINT ck_test_cancel_rate_failure
                CHECK (policy <> '%s')
                """.formatted(policy));

        try {

            cancel(booking, token, null)
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(header().string(
                            "Retry-After",
                            "30"
                    ))
                    .andExpect(header().string(
                            HttpHeaders.CACHE_CONTROL,
                            "no-store"
                    ));

            assertUnchanged(booking, previousStatus);

        } finally {

            jdbc.execute("""
                    ALTER TABLE rate_limit_counters
                    DROP CONSTRAINT IF EXISTS
                        ck_test_cancel_rate_failure
                    """);
        }

        assertCancelled(
                cancel(booking, token, null),
                booking
        );
    }

    // =========================================================
    // ATOMICIDADE E ROLLBACK
    // =========================================================

    @Test
    void shouldRollbackCancellationWhenHistoryCannotBeSaved()
            throws Exception {

        setBookingStatus("CONFIRMED");

        String token = issueValidToken(booking);

        Instant previousUpdatedAt =
                bookingUpdatedAt(booking);

        jdbc.execute("""
                ALTER TABLE appointment_status_history
                ADD CONSTRAINT ck_test_cancel_history_failure
                CHECK (
                    new_status <> 'CANCELLED'
                    OR actor_type <> 'PUBLIC_CUSTOMER'
                ) NOT VALID
                """);

        try {

            cancel(booking, token, "Teste de rollback")
                    .andExpect(status().isConflict());

            assertUnchanged(booking, "CONFIRMED");

            assertThat(bookingUpdatedAt(booking))
                    .isEqualTo(previousUpdatedAt);

            // A cota deve sobreviver ao rollback.
            assertThat(counterCount(CANCEL_BOOKING_POLICY))
                    .isEqualTo(1);

        } finally {

            jdbc.execute("""
                    ALTER TABLE appointment_status_history
                    DROP CONSTRAINT IF EXISTS
                        ck_test_cancel_history_failure
                    """);
        }

        // A credencial permanece utilizavel.
        assertCancelled(
                cancel(booking, token, "Nova tentativa"),
                booking
        );

        assertThat(cancellationHistory(booking))
                .singleElement()
                .satisfies(history ->
                        assertThat(history.reason())
                                .isEqualTo("Nova tentativa")
                );
    }

    // =========================================================
    // CONCORRENCIA
    // =========================================================

    @Test
    void shouldCancelOnlyOnceWithConcurrentRequests()
            throws Exception {

        setBookingStatus("CONFIRMED");

        String token = issueValidToken(booking);

        assertConcurrentCancellation(token, token);
    }

    @Test
    void shouldCancelOnlyOnceWithDifferentValidCredentials()
            throws Exception {

        setBookingStatus("CONFIRMED");

        String firstToken = issueValidToken(booking);

        String secondToken = issueValidToken(booking);

        assertConcurrentCancellation(
                firstToken,
                secondToken
        );
    }

    // =========================================================
    // DISPONIBILIDADE
    // =========================================================

    @Test
    void shouldReleaseScheduleAfterCancellation()
            throws Exception {

        setBookingStatus("CONFIRMED");

        String token = issueValidToken(booking);

        assertCancelled(
                cancel(booking, token, null),
                booking
        );

        // Cria outro agendamento para o mesmo
        // profissional, servico, data e horario.
        PublicBookingFixture replacement =
                createPublicBooking(fixture);

        assertThat(replacement.bookingId())
                .isNotEqualTo(booking.bookingId());

        assertThat(currentStatus(booking))
                .isEqualTo("CANCELLED");

        assertThat(currentStatus(replacement))
                .isIn(
                        "CONFIRMED",
                        "PENDING_CONFIRMATION"
                );

        assertThat(cancellationHistory(booking))
                .hasSize(1);
    }

    // =========================================================
    // HELPERS HTTP
    // =========================================================

    private ResultActions cancel(
            PublicBookingFixture target,
            String token,
            String reason
    ) throws Exception {

        MockHttpServletRequestBuilder request =
                post(path(target) + "/cancel");

        request.with(servletRequest -> {

            servletRequest.setRemoteAddr(CLIENT_IP);

            return servletRequest;
        });

        if (token != null) {

            request.header(
                    HttpHeaders.AUTHORIZATION,
                    "Bearer " + token
            );
        }

        if (reason != null) {

            request.contentType(
                    MediaType.APPLICATION_JSON
            );

            request.content(
                    mapper.writeValueAsString(
                            Map.of("reason", reason)
                    )
            );
        }

        return mvc.perform(request);
    }

    private void assertCancelled(
            ResultActions result,
            PublicBookingFixture target
    ) throws Exception {

        result.andExpect(status().isOk())
                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL,
                        "no-store"
                ))
                .andExpect(jsonPath("$.bookingId")
                        .value(target.bookingId().toString()))
                .andExpect(jsonPath("$.status")
                        .value("CANCELLED"))
                .andExpect(jsonPath("$.actions.canCancel")
                        .value(false))
                .andExpect(jsonPath("$.actions.canReschedule")
                        .value(false))
                .andExpect(jsonPath("$.tenantId")
                        .doesNotExist())
                .andExpect(jsonPath("$.customerId")
                        .doesNotExist())
                .andExpect(jsonPath("$.accessToken")
                        .doesNotExist())
                .andExpect(jsonPath("$.tokenHash")
                        .doesNotExist());
    }

    private void assertRateLimited(
            ResultActions result
    ) throws Exception {

        result.andExpect(status().isTooManyRequests())
                .andExpect(header().string(
                        "Retry-After",
                        matchesPattern("[1-9][0-9]*")
                ))
                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL,
                        "no-store"
                ));
    }

    private String path(
            PublicBookingFixture target
    ) {

        return "/api/v1/public/"
                + target.slug()
                + "/bookings/"
                + target.bookingId();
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
    // HELPERS DE PERSISTENCIA
    // =========================================================

    private String currentStatus(
            PublicBookingFixture target
    ) {

        return jdbc.queryForObject("""
                        SELECT status
                        FROM appointments
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                String.class,
                target.tenantId(),
                target.bookingId()
        );
    }

    private UUID customerId(
            PublicBookingFixture target
    ) {

        return jdbc.queryForObject("""
                        SELECT customer_id
                        FROM appointments
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                UUID.class,
                target.tenantId(),
                target.bookingId()
        );
    }

    private Instant bookingUpdatedAt(
            PublicBookingFixture target
    ) {

        return jdbc.queryForObject("""
                        SELECT updated_at
                        FROM appointments
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                (rs, rowNum) ->
                        rs.getTimestamp("updated_at")
                                .toInstant(),
                target.tenantId(),
                target.bookingId()
        );
    }

    private List<BookingStatusHistory> cancellationHistory(
            PublicBookingFixture target
    ) {

        return historyRepository.findByBookingId(
                        target.tenantId(),
                        target.bookingId()
                )
                .stream()
                .filter(history ->
                        history.newStatus()
                                == BookingStatus.CANCELLED
                )
                .toList();
    }

    private void assertUnchanged(
            PublicBookingFixture target,
            String expectedStatus
    ) {

        assertThat(currentStatus(target))
                .isEqualTo(expectedStatus);

        assertThat(cancellationHistory(target))
                .isEmpty();
    }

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

        String expirationExpression = expired
                ? "clock_timestamp() - INTERVAL '1 minute'"
                : "clock_timestamp() + INTERVAL '10 minutes'";

        int updated = jdbc.update("""
                        UPDATE appointments
                        SET status = 'PENDING_CONFIRMATION',
                            expires_at = %s,
                            updated_at = clock_timestamp()
                        WHERE tenant_id = ?
                          AND id = ?
                        """.formatted(expirationExpression),
                booking.tenantId(),
                booking.bookingId()
        );

        assertThat(updated).isEqualTo(1);
    }

    private void moveBookingToHoursFromNow(int hours) {

        int updated = jdbc.update("""
                        UPDATE appointments
                        SET start_at =
                                clock_timestamp()
                                + (? * INTERVAL '1 hour'),
                        
                            end_at =
                                clock_timestamp()
                                + (? * INTERVAL '1 hour')
                                + INTERVAL '60 minutes',
                        
                            occupied_start_at =
                                clock_timestamp()
                                + (? * INTERVAL '1 hour')
                                - INTERVAL '1 second',
                        
                            occupied_end_at =
                                clock_timestamp()
                                + (? * INTERVAL '1 hour')
                                + INTERVAL '60 minutes'
                                + INTERVAL '1 second',
                        
                            updated_at = clock_timestamp()
                        
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                hours,
                hours,
                hours,
                hours,
                booking.tenantId(),
                booking.bookingId()
        );

        assertThat(updated).isEqualTo(1);
    }

    // =========================================================
    // HELPERS DE RATE LIMITING
    // =========================================================

    private void exhaustQuota(
            String policy,
            String subject
    ) {

        int limit = rateLimitProperties
                .policy(policy)
                .limit();

        for (int i = 0; i < limit; i++) {

            rateLimit.enforce(policy, subject);
        }
    }

    private int counterCount(String policy) {

        Integer count = jdbc.queryForObject("""
                        SELECT COUNT(*)
                        FROM rate_limit_counters
                        WHERE policy = ?
                        """,
                Integer.class,
                policy
        );

        return count == null ? 0 : count;
    }

    // =========================================================
    // HELPERS DE CONCORRENCIA
    // =========================================================

    private void assertConcurrentCancellation(
            String firstToken,
            String secondToken
    ) throws Exception {

        CountDownLatch ready = new CountDownLatch(2);

        CountDownLatch start = new CountDownLatch(1);

        try (var executor =
                     Executors.newFixedThreadPool(2)) {

            var first = executor.submit(() -> {

                ready.countDown();

                if (!start.await(10, TimeUnit.SECONDS)) {

                    throw new IllegalStateException(
                            "Timeout aguardando inicio."
                    );
                }

                return cancel(
                        booking,
                        firstToken,
                        "Primeira solicitacao"
                ).andReturn()
                        .getResponse()
                        .getStatus();
            });

            var second = executor.submit(() -> {

                ready.countDown();

                if (!start.await(10, TimeUnit.SECONDS)) {

                    throw new IllegalStateException(
                            "Timeout aguardando inicio."
                    );
                }

                return cancel(
                        booking,
                        secondToken,
                        "Segunda solicitacao"
                ).andReturn()
                        .getResponse()
                        .getStatus();
            });

            boolean bothReady =
                    ready.await(10, TimeUnit.SECONDS);

            start.countDown();

            assertThat(bothReady).isTrue();

            assertThat(first.get(30, TimeUnit.SECONDS))
                    .isEqualTo(200);

            assertThat(second.get(30, TimeUnit.SECONDS))
                    .isEqualTo(200);
        }

        assertThat(currentStatus(booking))
                .isEqualTo("CANCELLED");

        assertThat(cancellationHistory(booking))
                .singleElement()
                .satisfies(history -> {

                    assertThat(history.previousStatus())
                            .isEqualTo(
                                    BookingStatus.CONFIRMED
                            );

                    assertThat(history.actorType())
                            .isEqualTo(
                                    BookingActorType.PUBLIC_CUSTOMER
                            );

                    assertThat(history.actorCustomerId())
                            .isEqualTo(customerId(booking));

                    assertThat(history.reason())
                            .isIn(
                                    "Primeira solicitacao",
                                    "Segunda solicitacao"
                            );
                });
    }
}
