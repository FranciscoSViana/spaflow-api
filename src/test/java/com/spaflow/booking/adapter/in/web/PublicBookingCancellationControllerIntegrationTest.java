package com.spaflow.booking.adapter.in.web;

import com.spaflow.booking.application.port.out.BookingHistoryRepositoryPort;
import com.spaflow.booking.application.port.out.BookingRepositoryPort;
import com.spaflow.booking.application.port.out.PublicBookingAccessTokenRepositoryPort;
import com.spaflow.booking.application.usecase.CancelBookingUseCase;
import com.spaflow.booking.application.usecase.CancelPublicBookingUseCase;
import com.spaflow.booking.application.usecase.PublicBookingAccessTokenCryptoService;
import com.spaflow.booking.domain.model.*;
import com.spaflow.booking.domain.service.BookingCancellationValidator;
import com.spaflow.booking.support.PostgresConcurrencyTestSupport;
import com.spaflow.booking.support.PublicBookingIntegrationTestSupport;
import com.spaflow.shared.application.usecase.RateLimitService;
import com.spaflow.shared.config.RateLimitProperties;
import com.spaflow.shared.support.MutableClock;
import com.spaflow.shared.support.MutableClockTestConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.matchesPattern;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@TestPropertySource(properties = {
        "spaflow.security.rate-limit.policies[BOOKING_ACCESS_CANCEL_IP].limit=20",
        "spaflow.security.rate-limit.policies[BOOKING_ACCESS_CANCEL_IP].window=PT1H",
        "spaflow.security.rate-limit.policies[BOOKING_ACCESS_CANCEL_BOOKING].limit=10",
        "spaflow.security.rate-limit.policies[BOOKING_ACCESS_CANCEL_BOOKING].window=PT1H"
})
@Import(MutableClockTestConfiguration.class)
@DirtiesContext(
        classMode = DirtiesContext.ClassMode.AFTER_CLASS
)
class PublicBookingCancellationControllerIntegrationTest extends PublicBookingIntegrationTestSupport {

    private static final String CLIENT_IP = "192.0.2.100";

    private static final String CANCEL_IP_POLICY = "BOOKING_ACCESS_CANCEL_IP";

    private static final String CANCEL_BOOKING_POLICY = "BOOKING_ACCESS_CANCEL_BOOKING";

    private static final Duration SQL_BOUNDARY_MARGIN = Duration.ofSeconds(8);

    private static final Duration SQL_BOUNDARY_TIMEOUT = Duration.ofSeconds(25);

    private static final Duration LOCK_DEADLINE_MARGIN = Duration.ofSeconds(12);

    private static final Duration LOCK_OBSERVATION_TIMEOUT = Duration.ofSeconds(8);

    private static final Duration LOCK_RELEASE_TIMEOUT = Duration.ofSeconds(40);

    private static final Duration CONCURRENT_RESULT_TIMEOUT = Duration.ofSeconds(50);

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

    @Autowired
    private MutableClock mutableClock;

    @Autowired
    private CancelPublicBookingUseCase cancelPublicBookingUseCase;

    @Autowired
    private CancelBookingUseCase cancelBookingUseCase;

    @MockitoSpyBean
    private BookingRepositoryPort bookingRepository;

    private Fixture fixture;

    private PublicBookingFixture booking;

    @BeforeEach
    void prepareBooking() throws Exception {

        mutableClock.reset();

        fixture = createFixture();

        booking = createPublicBooking(fixture);
    }

    @AfterEach
    void resetMutableClock() {

        mutableClock.reset();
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
                cancel(booking, token, "Desistência"),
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
    void shouldAcceptReasonWithExactly500Characters() throws Exception {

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
    // IDEMPOTÊNCIA
    // =========================================================

    @Test
    void shouldNotDuplicateHistoryOnRepeatedCancellation() throws Exception {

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
    void shouldAllowConsultationAfterCancellation() throws Exception {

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
    void shouldRejectCancellationOutsideMinimumNotice() throws Exception {

        setBookingStatus("CONFIRMED");

        moveBookingToHoursFromNow(6);

        String token = issueValidToken(booking);

        cancel(booking, token, null)
                .andExpect(status().isConflict());

        assertUnchanged(booking, "CONFIRMED");
    }

    @Test
    void shouldRejectCancellationAfterBookingStarted() throws Exception {

        setBookingStatus("CONFIRMED");

        moveBookingToHoursFromNow(-1);

        String token = issueValidToken(booking);

        cancel(booking, token, null)
                .andExpect(status().isConflict());

        assertUnchanged(booking, "CONFIRMED");
    }

    @Test
    void shouldRejectExpiredPendingBooking() throws Exception {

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
    void shouldRejectTerminalBookingStatus(String terminalStatus) throws Exception {

        setBookingStatus(terminalStatus);

        String token = issueValidToken(booking);

        cancel(booking, token, null)
                .andExpect(status().isConflict());

        assertUnchanged(booking, terminalStatus);
    }

    // =========================================================
    // AUTORIZAÇÃO E ISOLAMENTO MULTI-TENANT
    // =========================================================

    @Test
    void shouldRejectMissingCredential() throws Exception {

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
    void shouldRejectUnknownCredential() throws Exception {

        String previousStatus = currentStatus(booking);

        cancel(
                booking,
                crypto.generateToken(),
                null
        ).andExpect(status().isUnauthorized());

        assertUnchanged(booking, previousStatus);
    }

    @Test
    void shouldRejectExpiredCredential() throws Exception {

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
    void shouldRejectRevokedCredential() throws Exception {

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
    void shouldRejectCredentialFromAnotherTenant() throws Exception {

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
    void shouldRejectCredentialForAnotherBookingId() throws Exception {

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
    void shouldRejectCancellationWhenPublicBookingIsDisabled() throws Exception {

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
    void shouldEnforceIpLimitBeforeAuthorization() throws Exception {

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
    void shouldEnforceAuthorizedBookingLimit() throws Exception {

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
    void shouldNotConsumeBookingQuotaForInvalidCredential() throws Exception {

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
    void shouldIsolateCancellationQuotaBetweenBookings() throws Exception {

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
    void shouldFailClosedWhenRateLimitIsUnavailable(String policy) throws Exception {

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
    void shouldRollbackCancellationWhenHistoryCannotBeSaved() throws Exception {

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

        // A credencial permanece utilizável.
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
    // CONCORRÊNCIA
    // =========================================================

    @Test
    void shouldCancelOnlyOnceWithConcurrentRequests()
            throws Exception {

        setBookingStatus("CONFIRMED");

        String token = issueValidToken(booking);

        assertConcurrentCancellation(token, token);
    }

    @Test
    void shouldCancelOnlyOnceWithDifferentValidCredentials() throws Exception {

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
    void shouldReleaseScheduleAfterCancellation() throws Exception {

        setBookingStatus("CONFIRMED");

        String token = issueValidToken(booking);

        assertCancelled(
                cancel(booking, token, null),
                booking
        );

        // Cria outro agendamento para o mesmo
        // profissional, serviço, data e horário.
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

    @Test
    void shouldPersistCancellationTimestampWithinDatabaseTimeBounds() throws Exception {

        setBookingStatus("CONFIRMED");

        Instant now = databaseNow();

        String token = issueToken(
                booking,
                now.minusSeconds(60),
                now.plusSeconds(1800),
                null
        );

        Instant beforeCancellation = databaseNow();

        assertCancelled(
                cancel(
                        booking,
                        token,
                        "Cancelamento temporal"
                ),
                booking
        );

        Instant afterCancellation = databaseNow();

        Instant cancelledAt = bookingUpdatedAt(booking);

        assertThat(cancelledAt)
                .isBetween(
                        beforeCancellation,
                        afterCancellation
                );

        assertCancellationTemporalConsistency(booking);
    }

    @Test
    void shouldCancelPendingBookingBeforeDatabaseExpirationDeadline() throws Exception {

        setPendingBooking(false);

        Instant expiresAt = jdbc.queryForObject(
                """
                        SELECT expires_at
                        FROM appointments
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                (rs, rowNum) -> rs.getObject(
                        "expires_at",
                        java.time.OffsetDateTime.class
                ).toInstant(),
                booking.tenantId(),
                booking.bookingId()
        );

        Instant now = databaseNow();

        String token = issueToken(
                booking,
                now.minusSeconds(60),
                now.plusSeconds(1800),
                null
        );

        Instant beforeCancellation = databaseNow();

        assertThat(beforeCancellation)
                .isBefore(expiresAt);

        assertCancelled(
                cancel(booking, token, null),
                booking
        );

        Instant afterCancellation = databaseNow();

        Instant cancelledAt = bookingUpdatedAt(booking);

        assertThat(cancelledAt)
                .isBefore(expiresAt);

        assertThat(cancelledAt)
                .isBetween(
                        beforeCancellation,
                        afterCancellation
                );

        assertCancellationTemporalConsistency(booking);
    }

    @Test
    void shouldPreserveBookingStateWhenCancellationIsRejected() throws Exception {

        setPendingBooking(true);

        var audit =
                new com.spaflow.booking.support
                        .BookingExpirationAuditTestSupport(jdbc);

        var before = audit.readBooking(
                booking.tenantId(),
                booking.bookingId()
        );

        Instant now = databaseNow();

        String token = issueToken(
                booking,
                now.minusSeconds(60),
                now.plusSeconds(1800),
                null
        );

        cancel(
                booking,
                token,
                "Tentativa fora do prazo"
        ).andExpect(status().isConflict());

        var after = audit.readBooking(
                booking.tenantId(),
                booking.bookingId()
        );

        assertThat(after).isEqualTo(before);

        assertUnchanged(
                booking,
                "PENDING_CONFIRMATION"
        );
    }

    // =========================================================
    // CONSISTÊNCIA TEMPORAL ENTRE JVM E POSTGRESQL
    // =========================================================

    @Test
    void shouldCancelWithValidCredentialWhenJvmClockIsAhead()
            throws Exception {

        setBookingStatus("CONFIRMED");

        Instant databaseReference = databaseNow();

        Instant credentialExpiration =
                databaseReference.plusSeconds(120);

        String token = issueToken(
                booking,
                databaseReference.minusSeconds(600),
                credentialExpiration,
                null
        );

        Instant jvmNow =
                databaseReference.plusSeconds(300);

        mutableClock.setInstant(jvmNow);

        assertThat(jvmNow)
                .isAfter(credentialExpiration);

        Booking before = persistedBooking(booking);

        Instant lowerBound = databaseNow();

        assertCancelled(
                cancel(
                        booking,
                        token,
                        "Cancelamento com JVM adiantada"
                ),
                booking
        );

        Instant upperBound = databaseNow();

        Instant cancelledAt = assertDatabaseCancellation(
                before,
                lowerBound,
                upperBound
        );

        assertThat(cancelledAt)
                .isBefore(credentialExpiration)
                .isNotEqualTo(jvmNow);
    }

    @Test
    void shouldRejectExpiredCredentialWhenJvmClockIsBehind()
            throws Exception {

        setBookingStatus("CONFIRMED");

        Instant databaseReference = databaseNow();

        Instant credentialExpiration =
                databaseReference.minusSeconds(120);

        String token = issueToken(
                booking,
                databaseReference.minusSeconds(600),
                credentialExpiration,
                null
        );

        Instant jvmNow =
                databaseReference.minusSeconds(300);

        mutableClock.setInstant(jvmNow);

        assertThat(jvmNow)
                .isBefore(credentialExpiration);

        Booking before = persistedBooking(booking);

        List<BookingStatusHistory> historyBefore =
                persistedHistory(booking);

        cancel(
                booking,
                token,
                "Credencial expirada"
        ).andExpect(
                status().isUnauthorized()
        );

        assertTemporalStateUnchanged(
                before,
                historyBefore
        );
    }

    @Test
    void shouldCancelValidPendingBookingWhenJvmClockIsAhead()
            throws Exception {

        Instant databaseReference = databaseNow();

        Instant expiration =
                databaseReference.plusSeconds(120);

        setPendingExpiration(expiration);

        String token = issueValidToken(booking);

        Instant jvmNow =
                databaseReference.plusSeconds(300);

        mutableClock.setInstant(jvmNow);

        Booking before = persistedBooking(booking);

        assertThat(before.status())
                .isEqualTo(
                        BookingStatus.PENDING_CONFIRMATION
                );

        assertThat(jvmNow)
                .isAfter(before.expiresAt());

        Instant lowerBound = databaseNow();

        assertCancelled(
                cancel(
                        booking,
                        token,
                        "Desistência antes da expiração"
                ),
                booking
        );

        Instant upperBound = databaseNow();

        Instant cancelledAt = assertDatabaseCancellation(
                before,
                lowerBound,
                upperBound
        );

        assertThat(cancelledAt)
                .isBefore(before.expiresAt())
                .isNotEqualTo(jvmNow);
    }

    @Test
    void shouldRejectExpiredPendingBookingWhenJvmClockIsBehind()
            throws Exception {

        Instant databaseReference = databaseNow();

        Instant expiration =
                databaseReference.minusSeconds(120);

        setPendingExpiration(expiration);

        String token = issueValidToken(booking);

        Instant jvmNow =
                databaseReference.minusSeconds(300);

        mutableClock.setInstant(jvmNow);

        Booking before = persistedBooking(booking);

        List<BookingStatusHistory> historyBefore =
                persistedHistory(booking);

        assertThat(jvmNow)
                .isBefore(before.expiresAt());

        cancel(
                booking,
                token,
                "Cancelamento após expiração"
        ).andExpect(
                status().isConflict()
        );

        assertTemporalStateUnchanged(
                before,
                historyBefore
        );
    }

    @Test
    void shouldRespectDatabaseCancellationNoticeWhenJvmClockIsAhead()
            throws Exception {

        setBookingStatus("CONFIRMED");

        moveBookingToHoursFromNow(48);

        String token = issueValidToken(booking);

        Booking before = persistedBooking(booking);

        Instant databaseReference = databaseNow();

        Instant jvmNow =
                databaseReference.plusSeconds(47 * 3600L);

        mutableClock.setInstant(jvmNow);

        assertThat(before.start())
                .isAfter(jvmNow);

        Instant lowerBound = databaseNow();

        assertCancelled(
                cancel(
                        booking,
                        token,
                        "Cancelamento dentro da antecedência"
                ),
                booking
        );

        Instant upperBound = databaseNow();

        Instant cancelledAt = assertDatabaseCancellation(
                before,
                lowerBound,
                upperBound
        );

        assertThat(cancelledAt)
                .isNotEqualTo(jvmNow);
    }

    @Test
    void shouldRejectInsufficientCancellationNoticeWhenJvmClockIsBehind()
            throws Exception {

        setBookingStatus("CONFIRMED");

        moveBookingToHoursFromNow(1);

        String token = issueValidToken(booking);

        Instant databaseReference = databaseNow();

        mutableClock.setInstant(
                databaseReference.minusSeconds(48 * 3600L)
        );

        Booking before = persistedBooking(booking);

        List<BookingStatusHistory> historyBefore =
                persistedHistory(booking);

        assertThat(before.start())
                .isAfter(databaseReference);

        cancel(
                booking,
                token,
                "Cancelamento fora da antecedência"
        ).andExpect(
                status().isConflict()
        );

        assertTemporalStateUnchanged(
                before,
                historyBefore
        );
    }

    @Test
    void shouldRejectStartedBookingWhenJvmClockIsBehind()
            throws Exception {

        setBookingStatus("CONFIRMED");

        moveBookingToHoursFromNow(-1);

        String token = issueValidToken(booking);

        Instant databaseReference = databaseNow();

        Instant jvmNow =
                databaseReference.minusSeconds(48 * 3600L);

        mutableClock.setInstant(jvmNow);

        Booking before = persistedBooking(booking);

        List<BookingStatusHistory> historyBefore =
                persistedHistory(booking);

        assertThat(before.start())
                .isBefore(databaseReference)
                .isAfter(jvmNow);

        cancel(
                booking,
                token,
                "Atendimento já iniciado"
        ).andExpect(
                status().isConflict()
        );

        assertTemporalStateUnchanged(
                before,
                historyBefore
        );
    }

    @Test
    void shouldRejectFutureCredentialWhenJvmClockIsAhead()
            throws Exception {

        setBookingStatus("CONFIRMED");

        Instant databaseReference = databaseNow();

        Instant credentialCreation =
                databaseReference.plusSeconds(120);

        Instant credentialExpiration =
                databaseReference.plusSeconds(1800);

        String token = issueToken(
                booking,
                credentialCreation,
                credentialExpiration,
                null
        );

        Instant jvmNow =
                databaseReference.plusSeconds(300);

        mutableClock.setInstant(jvmNow);

        assertThat(jvmNow)
                .isAfter(credentialCreation)
                .isBefore(credentialExpiration);

        Booking before = persistedBooking(booking);

        List<BookingStatusHistory> historyBefore =
                persistedHistory(booking);

        cancel(
                booking,
                token,
                "Credencial ainda não válida"
        ).andExpect(
                status().isUnauthorized()
        );

        assertTemporalStateUnchanged(
                before,
                historyBefore
        );
    }

    // =========================================================
// FRONTEIRAS TEMPORAIS DO UPDATE DE CANCELAMENTO
// =========================================================

    @Test
    void shouldRejectCancellationWhenPendingDeadlineExpiresBeforeSqlUpdate()
            throws Exception {

        String token = issueValidToken(booking);

        Instant deadline = newSqlBoundaryDeadline();

        setPendingExpiration(deadline);

        Booking before = persistedBooking(booking);

        assertThat(before.status())
                .isEqualTo(
                        BookingStatus.PENDING_CONFIRMATION
                );

        assertThat(before.expiresAt())
                .isEqualTo(deadline);

        assertCancellationRejectedAtSqlBoundary(
                before,
                token,
                deadline,
                BookingPolicy.defaults()
                        .minimumCancellationNoticeHours()
        );
    }

    @Test
    void shouldRejectCancellationWhenAppointmentStartsBeforeSqlUpdate()
            throws Exception {

        setBookingStatus("CONFIRMED");

        Instant start = newSqlBoundaryDeadline();

        moveBookingToExactStart(start);

        Booking before = persistedBooking(booking);

        List<BookingStatusHistory> historyBefore =
                persistedHistory(booking);

        assertThat(before.start())
                .isEqualTo(start);

        transactions.executeWithoutResult(transaction -> {

            Booking locked = bookingRepository
                    .findByIdForUpdate(
                            booking.tenantId(),
                            booking.bookingId()
                    )
                    .orElseThrow();

            Instant validationTime = databaseNow();

            BookingCancellationValidator.validate(
                    locked,
                    BookingPolicy.defaults(),
                    validationTime,
                    true
            );

            assertThat(validationTime)
                    .isBefore(locked.start());

            try {
                awaitSqlBoundary(locked.start());
            } catch (InterruptedException e) {
                throw new RuntimeException(e);
            }

            assertThat(databaseNow())
                    .isAfter(locked.start());

            Optional<Instant> result =
                    bookingRepository.cancelIfAllowed(
                            booking.tenantId(),
                            booking.bookingId(),
                            BookingStatus.CONFIRMED,
                            0
                    );

            assertThat(result)
                    .isEmpty();
        });

        assertTemporalStateUnchanged(
                before,
                historyBefore
        );
    }

    @Test
    void shouldRejectCancellationWhenMinimumNoticeExpiresBeforeSqlUpdate()
            throws Exception {

        setBookingStatus("CONFIRMED");

        String token = issueValidToken(booking);

        int minimumNoticeHours =
                BookingPolicy.defaults()
                        .minimumCancellationNoticeHours();

        assertThat(minimumNoticeHours)
                .isPositive();

        Instant cancellationDeadline =
                newSqlBoundaryDeadline();

        Instant appointmentStart =
                cancellationDeadline.plus(
                        minimumNoticeHours,
                        ChronoUnit.HOURS
                );

        moveBookingToExactStart(appointmentStart);

        Booking before = persistedBooking(booking);

        assertThat(
                before.start().minus(
                        minimumNoticeHours,
                        ChronoUnit.HOURS
                )
        ).isEqualTo(cancellationDeadline);

        assertCancellationRejectedAtSqlBoundary(
                before,
                token,
                cancellationDeadline,
                minimumNoticeHours
        );

        assertThat(databaseNow())
                .isBefore(before.start());
    }

    @Test
    void shouldRollbackCancellationWhenCredentialExpiresBeforeSqlUpdate()
            throws Exception {

        setBookingStatus("CONFIRMED");

        Booking before = persistedBooking(booking);

        List<BookingStatusHistory> historyBefore =
                persistedHistory(booking);

        Instant credentialExpiration =
                newSqlBoundaryDeadline();

        String token = issueToken(
                booking,
                credentialExpiration.minusSeconds(600),
                credentialExpiration,
                null
        );

        int minimumNoticeHours =
                BookingPolicy.defaults()
                        .minimumCancellationNoticeHours();

        BookingRepositoryPort repositorySpy =
                AopTestUtils.getUltimateTargetObject(
                        bookingRepository
                );

        AtomicBoolean reachedSql =
                new AtomicBoolean(false);

        AtomicReference<Instant> executedCancellation =
                new AtomicReference<>();

        try {

            doAnswer(invocation -> {

                reachedSql.set(true);

                // A credencial ainda deve estar válida quando
                // o caso de uso alcançar o repository.
                assertThat(databaseNow())
                        .isBefore(credentialExpiration);

                // Forçar a expiração após a validação Java.
                awaitSqlBoundary(credentialExpiration);

                assertThat(databaseNow())
                        .isAfter(credentialExpiration);

                @SuppressWarnings("unchecked")
                Optional<Instant> result =
                        (Optional<Instant>)
                                invocation.callRealMethod();

                // O SQL deve conseguir cancelar o agendamento.
                assertThat(result)
                        .isPresent();

                Instant cancelledAt = result.orElseThrow();

                assertThat(cancelledAt)
                        .isAfterOrEqualTo(
                                credentialExpiration
                        );

                executedCancellation.set(cancelledAt);

                // Comprovar que o UPDATE realmente ocorreu
                // dentro da transação corrente.
                Booking insideTransaction =
                        persistedBooking(booking);

                assertThat(insideTransaction.status())
                        .isEqualTo(BookingStatus.CANCELLED);

                assertThat(insideTransaction.updatedAt())
                        .isEqualTo(cancelledAt);

                return result;

            }).when(repositorySpy).cancelIfAllowed(
                    booking.tenantId(),
                    booking.bookingId(),
                    before.status(),
                    minimumNoticeHours
            );

            cancel(
                    booking,
                    token,
                    "Credencial expirada durante a transacao"
            ).andExpect(
                    status().isUnauthorized()
            );

            assertThat(reachedSql.get())
                    .isTrue();

            assertThat(executedCancellation.get())
                    .isNotNull()
                    .isAfterOrEqualTo(
                            credentialExpiration
                    );

            verify(repositorySpy, times(1))
                    .cancelIfAllowed(
                            booking.tenantId(),
                            booking.bookingId(),
                            before.status(),
                            minimumNoticeHours
                    );

            // A requisição terminou. A transação deve ter
            // realizado rollback da alteração observada.
            assertTemporalStateUnchanged(
                    before,
                    historyBefore
            );

        } finally {

            reset(repositorySpy);
        }

        // Uma nova credencial válida deve permitir
        // cancelar normalmente o mesmo agendamento.
        String replacementToken =
                issueValidToken(booking);

        Instant lowerBound = databaseNow();

        assertCancelled(
                cancel(
                        booking,
                        replacementToken,
                        "Cancelamento com nova credencial"
                ),
                booking
        );

        Instant upperBound = databaseNow();

        assertDatabaseCancellation(
                before,
                lowerBound,
                upperBound
        );
    }

    // =========================================================
    // BLOQUEIOS REAIS E FRONTEIRAS TEMPORAIS
    // =========================================================

    @Test
    void shouldRejectCredentialThatExpiresWhileWaitingForCredentialLock()
            throws Exception {

        setBookingStatus("CONFIRMED");

        Instant deadline = newLockBoundaryDeadline();

        String token = issueToken(
                booking,
                databaseNow().minusSeconds(60),
                deadline,
                null
        );

        Booking before = persistedBooking(booking);

        List<BookingStatusHistory> historyBefore =
                persistedHistory(booking);

        assertThat(databaseNow())
                .isBefore(deadline);

        ResultActions result = executeAfterRealDatabaseLock(
                () -> lockCredential(token),
                deadline,
                () -> cancel(
                        booking,
                        token,
                        "Cancelamento aguardando credencial"
                )
        );

        result.andExpect(
                status().isUnauthorized()
        );

        assertTemporalStateUnchanged(
                before,
                historyBefore
        );

        assertThat(databaseNow())
                .isAfter(deadline);

        assertThat(
                persistedBooking(booking).status()
        ).isEqualTo(
                BookingStatus.CONFIRMED
        );
    }

    @Test
    void shouldRejectCredentialThatExpiresWhileWaitingForBookingLock()
            throws Exception {

        setBookingStatus("CONFIRMED");

        Instant deadline = newLockBoundaryDeadline();

        String token = issueToken(
                booking,
                databaseNow().minusSeconds(60),
                deadline,
                null
        );

        Booking before = persistedBooking(booking);

        List<BookingStatusHistory> historyBefore =
                persistedHistory(booking);

        assertThat(databaseNow())
                .isBefore(deadline);

        ResultActions result = executeAfterRealDatabaseLock(
                this::lockCurrentBooking,
                deadline,
                () -> cancel(
                        booking,
                        token,
                        "Credencial expirada durante bloqueio"
                )
        );

        result.andExpect(
                status().isUnauthorized()
        );

        assertTemporalStateUnchanged(
                before,
                historyBefore
        );

        assertThat(databaseNow())
                .isAfter(deadline);

        assertThat(
                persistedBooking(booking).status()
        ).isEqualTo(
                BookingStatus.CONFIRMED
        );
    }

    @Test
    void shouldRejectPendingBookingThatExpiresWhileWaitingForBookingLock()
            throws Exception {

        String token = issueValidToken(booking);

        Instant deadline = newLockBoundaryDeadline();

        setPendingExpiration(deadline);

        Booking before = persistedBooking(booking);

        List<BookingStatusHistory> historyBefore =
                persistedHistory(booking);

        assertThat(before.status())
                .isEqualTo(
                        BookingStatus.PENDING_CONFIRMATION
                );

        assertThat(before.expiresAt())
                .isEqualTo(deadline);

        assertThat(databaseNow())
                .isBefore(deadline);

        ResultActions result = executeAfterRealDatabaseLock(
                this::lockCurrentBooking,
                deadline,
                () -> cancel(
                        booking,
                        token,
                        "Cancelamento apos expiracao da pendencia"
                )
        );

        result.andExpect(
                status().isConflict()
        );

        assertTemporalStateUnchanged(
                before,
                historyBefore
        );

        assertThat(databaseNow())
                .isAfter(before.expiresAt());

        assertThat(databaseNow())
                .isBefore(before.start());
    }

    @Test
    void shouldRejectCancellationWhenMinimumNoticeExpiresWhileWaitingForBookingLock()
            throws Exception {

        setBookingStatus("CONFIRMED");

        String token = issueValidToken(booking);

        int minimumNoticeHours =
                BookingPolicy.defaults()
                        .minimumCancellationNoticeHours();

        assertThat(minimumNoticeHours)
                .isPositive();

        Instant deadline = newLockBoundaryDeadline();

        Instant appointmentStart = deadline.plus(
                minimumNoticeHours,
                ChronoUnit.HOURS
        );

        moveBookingToExactStart(
                appointmentStart
        );

        Booking before = persistedBooking(booking);

        List<BookingStatusHistory> historyBefore =
                persistedHistory(booking);

        assertThat(before.start())
                .isEqualTo(appointmentStart);

        assertThat(
                before.start().minus(
                        minimumNoticeHours,
                        ChronoUnit.HOURS
                )
        ).isEqualTo(deadline);

        assertThat(databaseNow())
                .isBefore(deadline);

        ResultActions result = executeAfterRealDatabaseLock(
                this::lockCurrentBooking,
                deadline,
                () -> cancel(
                        booking,
                        token,
                        "Cancelamento fora da antecedencia"
                )
        );

        result.andExpect(
                status().isConflict()
        );

        assertTemporalStateUnchanged(
                before,
                historyBefore
        );

        assertThat(databaseNow())
                .isAfter(deadline)
                .isBefore(before.start());
    }

    @Test
    void shouldRejectCancellationWhenAppointmentStartsWhileWaitingForBookingLock()
            throws Exception {

        setBookingStatus("CONFIRMED");

        String token = issueValidToken(booking);

        Instant appointmentStart =
                newLockBoundaryDeadline();

        moveBookingToExactStart(
                appointmentStart
        );

        Booking before = persistedBooking(booking);

        List<BookingStatusHistory> historyBefore =
                persistedHistory(booking);

        assertThat(before.start())
                .isEqualTo(appointmentStart);

        assertThat(databaseNow())
                .isBefore(appointmentStart);

        ResultActions result = executeAfterRealDatabaseLock(
                this::lockCurrentBooking,
                appointmentStart,
                () -> cancel(
                        booking,
                        token,
                        "Atendimento iniciado durante bloqueio"
                )
        );

        result.andExpect(
                status().isConflict()
        );

        assertTemporalStateUnchanged(
                before,
                historyBefore
        );

        assertThat(databaseNow())
                .isAfter(before.start());
    }

    @Test
    void shouldRollbackConfirmedPublicCancellationWithOuterTransaction() {

        setBookingStatus("CONFIRMED");

        String token = issueValidToken(booking);

        Booking before = persistedBooking(booking);

        List<BookingStatusHistory> historyBefore = persistedHistory(booking);

        assertThat(before.status()).isEqualTo(BookingStatus.CONFIRMED);

        int quotaBefore = cancellationQuotaConsumption();

        transactions.executeWithoutResult(transaction -> {

            var result = cancelPublicBookingUseCase.execute(
                    booking.slug(),
                    booking.bookingId(),
                    token,
                    "Cancelamento sujeito a rollback externo"
            );

            assertThat(result.bookingId())
                    .isEqualTo(booking.bookingId());

            assertThat(result.status())
                    .isEqualTo(BookingStatus.CANCELLED);

            Booking insideTransaction =
                    persistedBooking(booking);

            assertThat(insideTransaction.status())
                    .isEqualTo(BookingStatus.CANCELLED);

            List<BookingStatusHistory> history =
                    cancellationHistory(booking);

            assertThat(history)
                    .hasSize(1);

            BookingStatusHistory cancellation =
                    history.getFirst();

            assertThat(cancellation.previousStatus())
                    .isEqualTo(BookingStatus.CONFIRMED);

            assertThat(cancellation.newStatus())
                    .isEqualTo(BookingStatus.CANCELLED);

            assertThat(cancellation.actorType())
                    .isEqualTo(BookingActorType.PUBLIC_CUSTOMER);

            assertThat(cancellation.actorCustomerId())
                    .isEqualTo(before.customerId());

            assertThat(cancellation.changedBy())
                    .isNull();

            assertThat(cancellation.changedAt())
                    .isEqualTo(insideTransaction.updatedAt());

            transaction.setRollbackOnly();
        });

        assertTemporalStateUnchanged(
                before,
                historyBefore
        );

        assertThat(cancellationQuotaConsumption())
                .isEqualTo(quotaBefore + 1);
    }

    @Test
    void shouldRollbackPendingPublicCancellationAndAllowRetry() throws Exception {

        setPendingBooking(false);

        String token = issueValidToken(booking);

        Booking before = persistedBooking(booking);

        List<BookingStatusHistory> historyBefore =
                persistedHistory(booking);

        assertThat(before.status())
                .isEqualTo(BookingStatus.PENDING_CONFIRMATION);

        assertThat(before.expiresAt())
                .isAfter(databaseNow());

        int quotaBefore = cancellationQuotaConsumption();

        transactions.executeWithoutResult(transaction -> {

            var result = cancelPublicBookingUseCase.execute(
                    booking.slug(),
                    booking.bookingId(),
                    token,
                    "Primeira tentativa"
            );

            assertThat(result.status())
                    .isEqualTo(BookingStatus.CANCELLED);

            Booking insideTransaction =
                    persistedBooking(booking);

            assertThat(insideTransaction.status())
                    .isEqualTo(BookingStatus.CANCELLED);

            assertThat(insideTransaction.scheduleRevision())
                    .isEqualTo(before.scheduleRevision());

            assertThat(insideTransaction.expiresAt())
                    .isEqualTo(before.expiresAt());

            List<BookingStatusHistory> history =
                    cancellationHistory(booking);

            assertThat(history)
                    .hasSize(1);

            assertThat(history.getFirst().previousStatus())
                    .isEqualTo(BookingStatus.PENDING_CONFIRMATION);

            assertThat(history.getFirst().changedAt())
                    .isEqualTo(insideTransaction.updatedAt());

            transaction.setRollbackOnly();
        });

        assertTemporalStateUnchanged(
                before,
                historyBefore
        );

        assertThat(cancellationQuotaConsumption())
                .isEqualTo(quotaBefore + 1);

        // A credencial continua utilizável após o rollback.
        Instant lowerBound = databaseNow();

        assertCancelled(
                cancel(
                        booking,
                        token,
                        "Segunda tentativa confirmada"
                ),
                booking
        );

        Instant upperBound = databaseNow();

        assertDatabaseCancellation(
                before,
                lowerBound,
                upperBound
        );

        assertThat(cancellationHistory(booking))
                .hasSize(1);

        assertThat(cancellationHistory(booking)
                .getFirst()
                .reason())
                .isEqualTo("Segunda tentativa confirmada");

        assertThat(cancellationQuotaConsumption())
                .isEqualTo(quotaBefore + 2);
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

        assertCancellationTemporalConsistency(target);
    }

    private void assertRateLimited(ResultActions result) throws Exception {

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

    private String path(PublicBookingFixture target) {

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

        Instant now = databaseNow();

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

    private String currentStatus(PublicBookingFixture target) {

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

    private UUID customerId(PublicBookingFixture target) {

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

    private Instant bookingUpdatedAt(PublicBookingFixture target) {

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

    private List<BookingStatusHistory> cancellationHistory(PublicBookingFixture target) {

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
    // HELPERS DE CONCORRÊNCIA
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
                        "Primeira solicitação"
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
                        "Segunda solicitação"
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
                                    "Primeira solicitação",
                                    "Segunda solicitação"
                            );
                });

        assertCancellationTemporalConsistency(booking);
    }

    private void assertCancellationTemporalConsistency(
            PublicBookingFixture target
    ) {

        assertThat(currentStatus(target))
                .isEqualTo("CANCELLED");

        Instant updatedAt = bookingUpdatedAt(target);

        assertThat(cancellationHistory(target))
                .singleElement()
                .satisfies(history -> {

                    assertThat(history.tenantId())
                            .isEqualTo(target.tenantId());

                    assertThat(history.bookingId())
                            .isEqualTo(target.bookingId());

                    assertThat(history.newStatus())
                            .isEqualTo(BookingStatus.CANCELLED);

                    assertThat(history.actorType())
                            .isEqualTo(
                                    BookingActorType.PUBLIC_CUSTOMER
                            );

                    assertThat(history.actorCustomerId())
                            .isEqualTo(customerId(target));

                    assertThat(history.changedBy())
                            .isNull();

                    assertThat(history.changedAt())
                            .isEqualTo(updatedAt);

                    assertThat(
                            history.changedAt().getNano() % 1000
                    ).isZero();
                });
    }

    private Instant databaseNow() {

        return jdbc.queryForObject(
                "SELECT clock_timestamp()",
                (rs, rowNum) -> rs.getObject(
                        1,
                        java.time.OffsetDateTime.class
                ).toInstant()
        );
    }

    private Booking persistedBooking(
            PublicBookingFixture target
    ) {

        return bookingRepository.findById(
                target.tenantId(),
                target.bookingId()
        ).orElseThrow();
    }

    private List<BookingStatusHistory> persistedHistory(
            PublicBookingFixture target
    ) {

        return List.copyOf(
                historyRepository.findByBookingId(
                        target.tenantId(),
                        target.bookingId()
                )
        );
    }

    private void setPendingExpiration(
            Instant expiration
    ) {

        int updated = jdbc.update("""
                        UPDATE appointments
                        SET status = 'PENDING_CONFIRMATION',
                            expires_at = ?,
                            updated_at = clock_timestamp()
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                java.sql.Timestamp.from(expiration),
                booking.tenantId(),
                booking.bookingId()
        );

        assertThat(updated)
                .isEqualTo(1);
    }

    private void assertTemporalStateUnchanged(
            Booking before,
            List<BookingStatusHistory> historyBefore
    ) {

        Booking after = persistedBooking(booking);

        assertThat(after)
                .isEqualTo(before);

        assertThat(persistedHistory(booking))
                .containsExactlyElementsOf(historyBefore);

        assertThat(cancellationHistory(booking))
                .isEmpty();
    }

    private Instant assertDatabaseCancellation(
            Booking before,
            Instant lowerBound,
            Instant upperBound
    ) {

        Booking after = persistedBooking(booking);

        assertThat(after.status())
                .isEqualTo(BookingStatus.CANCELLED);

        assertThat(after.id())
                .isEqualTo(before.id());

        assertThat(after.tenantId())
                .isEqualTo(before.tenantId());

        assertThat(after.customerId())
                .isEqualTo(before.customerId());

        assertThat(after.start())
                .isEqualTo(before.start());

        assertThat(after.end())
                .isEqualTo(before.end());

        assertThat(after.occupiedStart())
                .isEqualTo(before.occupiedStart());

        assertThat(after.occupiedEnd())
                .isEqualTo(before.occupiedEnd());

        assertThat(after.scheduleRevision())
                .isEqualTo(before.scheduleRevision());

        assertThat(after.expiresAt())
                .isEqualTo(before.expiresAt());

        assertThat(after.createdAt())
                .isEqualTo(before.createdAt());

        assertThat(cancellationHistory(booking))
                .hasSize(1);

        BookingStatusHistory history =
                cancellationHistory(booking).getFirst();

        assertThat(history.tenantId())
                .isEqualTo(before.tenantId());

        assertThat(history.bookingId())
                .isEqualTo(before.id());

        assertThat(history.previousStatus())
                .isEqualTo(before.status());

        assertThat(history.newStatus())
                .isEqualTo(BookingStatus.CANCELLED);

        assertThat(history.actorType())
                .isEqualTo(
                        BookingActorType.PUBLIC_CUSTOMER
                );

        assertThat(history.actorCustomerId())
                .isEqualTo(before.customerId());

        assertThat(history.changedBy())
                .isNull();

        Instant cancelledAt = history.changedAt();

        assertThat(after.updatedAt())
                .isEqualTo(cancelledAt);

        assertThat(cancelledAt)
                .isBetween(lowerBound, upperBound)
                .isBefore(before.start());

        assertThat(cancelledAt.getNano() % 1000)
                .isZero();

        if (before.status()
                == BookingStatus.PENDING_CONFIRMATION) {

            assertThat(cancelledAt)
                    .isBefore(before.expiresAt());
        }

        return cancelledAt;
    }

    private Instant newSqlBoundaryDeadline() {

        return databaseNow()
                .plus(SQL_BOUNDARY_MARGIN)
                .truncatedTo(ChronoUnit.MICROS);
    }

    private void awaitSqlBoundary(Instant deadline) throws InterruptedException {

        long startedAt = System.nanoTime();

        long timeoutNanos = SQL_BOUNDARY_TIMEOUT.toNanos();

        while (true) {

            Instant now = databaseNow();

            if (now.isAfter(deadline)) {

                return;
            }

            long elapsed = System.nanoTime() - startedAt;

            if (elapsed >= timeoutNanos) {

                throw new AssertionError(
                        "O PostgreSQL nao atingiu a fronteira "
                                + "temporal dentro do timeout. "
                                + "Deadline: " + deadline
                                + ", databaseNow: " + now
                );
            }

            Thread.sleep(50);
        }
    }

    private void moveBookingToExactStart(
            Instant requestedStart
    ) {

        Booking current = persistedBooking(booking);

        Instant start = requestedStart
                .truncatedTo(ChronoUnit.MICROS);

        Instant end = start.plus(
                current.durationMinutesSnapshot(),
                ChronoUnit.MINUTES
        );

        Instant occupiedStart = start.minus(
                current.bufferBeforeMinutesSnapshot(),
                ChronoUnit.MINUTES
        );

        Instant occupiedEnd = end.plus(
                current.bufferAfterMinutesSnapshot(),
                ChronoUnit.MINUTES
        );

        int updated = jdbc.update(
                """
                        UPDATE appointments
                        SET start_at = ?,
                            end_at = ?,
                            occupied_start_at = ?,
                            occupied_end_at = ?,
                            updated_at = clock_timestamp()
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                Timestamp.from(start),
                Timestamp.from(end),
                Timestamp.from(occupiedStart),
                Timestamp.from(occupiedEnd),
                booking.tenantId(),
                booking.bookingId()
        );

        assertThat(updated)
                .isEqualTo(1);

        Booking moved = persistedBooking(booking);

        assertThat(moved.start())
                .isEqualTo(start);

        assertThat(moved.end())
                .isEqualTo(end);

        assertThat(moved.occupiedStart())
                .isEqualTo(occupiedStart);

        assertThat(moved.occupiedEnd())
                .isEqualTo(occupiedEnd);

        assertThat(moved.scheduleRevision())
                .isEqualTo(current.scheduleRevision());
    }

    private void assertCancellationRejectedAtSqlBoundary(
            Booking before,
            String token,
            Instant deadline,
            int minimumNoticeHours
    ) throws Exception {

        List<BookingStatusHistory> historyBefore =
                persistedHistory(booking);

        BookingRepositoryPort repositorySpy =
                AopTestUtils.getUltimateTargetObject(
                        bookingRepository
                );

        AtomicBoolean reachedSql =
                new AtomicBoolean(false);

        AtomicBoolean rejectedByDatabase =
                new AtomicBoolean(false);

        try {

            doAnswer(invocation -> {

                reachedSql.set(true);

                // A validação Java já ocorreu.
                // A fronteira ainda deve estar no futuro.
                Instant beforeWaiting = databaseNow();

                assertThat(beforeWaiting)
                        .isBefore(deadline);

                awaitSqlBoundary(deadline);

                Instant afterWaiting = databaseNow();

                assertThat(afterWaiting)
                        .isAfter(deadline);

                @SuppressWarnings("unchecked")
                Optional<Instant> result =
                        (Optional<Instant>)
                                invocation.callRealMethod();

                // Executar o SQL real e comprovar a rejeição.
                assertThat(result)
                        .isEmpty();

                rejectedByDatabase.set(true);

                return result;

            }).when(repositorySpy).cancelIfAllowed(
                    booking.tenantId(),
                    booking.bookingId(),
                    before.status(),
                    minimumNoticeHours
            );

            cancel(
                    booking,
                    token,
                    "Cancelamento na fronteira temporal"
            ).andExpect(
                    status().isConflict()
            );

            assertThat(reachedSql.get())
                    .as("A validacao Java deve permitir chegar ao SQL")
                    .isTrue();

            assertThat(rejectedByDatabase.get())
                    .as("O PostgreSQL deve rejeitar o UPDATE")
                    .isTrue();

            verify(repositorySpy, times(1))
                    .cancelIfAllowed(
                            booking.tenantId(),
                            booking.bookingId(),
                            before.status(),
                            minimumNoticeHours
                    );

            assertTemporalStateUnchanged(
                    before,
                    historyBefore
            );

        } finally {

            reset(repositorySpy);
        }
    }

    private Instant newLockBoundaryDeadline() {

        return databaseNow()
                .plus(LOCK_DEADLINE_MARGIN)
                .truncatedTo(ChronoUnit.MICROS);
    }

    private void lockCredential(
            String rawToken
    ) {

        String tokenHash = crypto.hashToken(rawToken);

        PublicBookingAccessToken credential =
                tokens.findForUpdate(
                        booking.tenantId(),
                        booking.bookingId(),
                        tokenHash
                ).orElseThrow();

        assertThat(credential.tenantId())
                .isEqualTo(booking.tenantId());

        assertThat(credential.bookingId())
                .isEqualTo(booking.bookingId());

        assertThat(credential.isActiveAt(databaseNow()))
                .isTrue();
    }

    private void lockCurrentBooking() {

        Booking lockedBooking =
                bookingRepository.findByIdForUpdate(
                        booking.tenantId(),
                        booking.bookingId()
                ).orElseThrow();

        assertThat(lockedBooking.id())
                .isEqualTo(booking.bookingId());

        assertThat(lockedBooking.tenantId())
                .isEqualTo(booking.tenantId());
    }

    private <T> T executeAfterRealDatabaseLock(
            Runnable acquireLock,
            Instant deadline,
            Callable<T> concurrentOperation
    ) throws Exception {

        CountDownLatch lockAcquired =
                new CountDownLatch(1);

        CountDownLatch releaseLock =
                new CountDownLatch(1);

        AtomicReference<Integer> blockingPid =
                new AtomicReference<>();

        TransactionTemplate blockingTransaction =
                new TransactionTemplate(
                        transactionManager
                );

        blockingTransaction.setTimeout(45);

        var executor =
                Executors.newFixedThreadPool(2);

        Future<?> blocker = null;

        Future<T> operation = null;

        try {

            // =============================================
            // TRANSACAO A: adquirir e manter o bloqueio
            // =============================================

            blocker = executor.submit(() -> {

                blockingTransaction.executeWithoutResult(
                        transactionStatus -> {

                            int pid =
                                    PostgresConcurrencyTestSupport
                                            .currentBackendPid(jdbc);

                            blockingPid.set(pid);

                            acquireLock.run();

                            lockAcquired.countDown();

                            PostgresConcurrencyTestSupport
                                    .awaitLatch(
                                            releaseLock,
                                            LOCK_RELEASE_TIMEOUT
                                    );
                        }
                );
            });

            // Aguardar a aquisicao efetiva do bloqueio.

            PostgresConcurrencyTestSupport.awaitLatch(
                    lockAcquired,
                    LOCK_OBSERVATION_TIMEOUT
            );

            assertThat(blockingPid.get())
                    .isNotNull()
                    .isPositive();

            assertThat(databaseNow())
                    .as("Prazo valido antes da requisicao")
                    .isBefore(deadline);

            // =============================================
            // TRANSACAO B: executar a requisicao concorrente
            // =============================================

            operation = executor.submit(
                    concurrentOperation
            );

            // Confirmar que existe uma sessao realmente
            // bloqueada pelo PID da transacao A.

            PostgresConcurrencyTestSupport
                    .awaitBlockedSessions(
                            jdbc,
                            blockingPid.get(),
                            1,
                            LOCK_OBSERVATION_TIMEOUT
                    );

            assertThat(operation.isDone())
                    .as("A requisicao deve estar bloqueada")
                    .isFalse();

            assertThat(databaseNow())
                    .as("Prazo ainda valido durante a espera")
                    .isBefore(deadline);

            // =============================================
            // AGUARDAR A FRONTEIRA TEMPORAL DO POSTGRESQL
            // =============================================

            awaitSqlBoundary(deadline);

            assertThat(databaseNow())
                    .isAfter(deadline);

            assertThat(
                    PostgresConcurrencyTestSupport
                            .blockedSessionCount(
                                    jdbc,
                                    blockingPid.get()
                            )
            ).as("A sessao deve continuar bloqueada")
                    .isGreaterThanOrEqualTo(1);

            assertThat(operation.isDone())
                    .isFalse();

            // =============================================
            // LIBERAR O LOCK E AGUARDAR O COMMIT
            // =============================================

            releaseLock.countDown();

            blocker.get(
                    CONCURRENT_RESULT_TIMEOUT.toSeconds(),
                    TimeUnit.SECONDS
            );

            // =============================================
            // OBTER O RESULTADO DA OPERACAO CONCORRENTE
            // =============================================

            return operation.get(
                    CONCURRENT_RESULT_TIMEOUT.toSeconds(),
                    TimeUnit.SECONDS
            );

        } finally {

            // Liberar o bloqueio mesmo se uma assercao falhar.

            releaseLock.countDown();

            executor.shutdown();

            try {

                if (!executor.awaitTermination(
                        CONCURRENT_RESULT_TIMEOUT.toSeconds(),
                        TimeUnit.SECONDS
                )) {

                    if (operation != null) {

                        operation.cancel(true);
                    }

                    if (blocker != null) {

                        blocker.cancel(true);
                    }

                    executor.shutdownNow();

                    if (!executor.awaitTermination(
                            10,
                            TimeUnit.SECONDS
                    )) {

                        throw new AssertionError(
                                "As threads concorrentes "
                                        + "nao foram finalizadas."
                        );
                    }
                }

            } catch (InterruptedException exception) {

                executor.shutdownNow();

                Thread.currentThread().interrupt();

                throw exception;
            }
        }
    }

    private int cancellationQuotaConsumption() {

        Integer consumed = jdbc.queryForObject(
                """
                        SELECT COALESCE(SUM(request_count), 0)
                        FROM rate_limit_counters
                        WHERE policy = ?
                        """,
                Integer.class,
                CANCEL_BOOKING_POLICY
        );

        return consumed == null ? 0 : consumed;
    }
}
