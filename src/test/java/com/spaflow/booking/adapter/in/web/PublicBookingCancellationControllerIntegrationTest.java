package com.spaflow.booking.adapter.in.web;

import com.spaflow.booking.application.port.out.BookingHistoryRepositoryPort;
import com.spaflow.booking.application.port.out.BookingRepositoryPort;
import com.spaflow.booking.application.port.out.PublicBookingAccessTokenRepositoryPort;
import com.spaflow.booking.application.usecase.*;
import com.spaflow.booking.domain.exception.BookingConflictException;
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
import static org.assertj.core.api.Assertions.assertThatThrownBy;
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

    @Autowired
    private ConfirmBookingUseCase confirmBookingUseCase;

    @Autowired
    private ExpireProfessionalPendingBookingsUseCase expireProfessionalPendingBookingsUseCase;

    @Autowired
    private ExpirePendingBookingsUseCase expirePendingBookingsUseCase;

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

    @Test
    void shouldReturnIdempotentPublicCancellationWhenAdministrativeCancellationCommitsFirst()
            throws Exception {

        setBookingStatus("CONFIRMED");

        UUID administratorId =
                createCancellationAdministrator();

        String token =
                issueValidToken(booking);

        Booking before =
                persistedBooking(booking);

        List<BookingStatusHistory> historyBefore =
                persistedHistory(booking);

        assertThat(before.status())
                .isEqualTo(BookingStatus.CONFIRMED);

        assertThat(cancellationHistory(booking))
                .isEmpty();

        int quotaBefore =
                cancellationQuotaConsumption();

        AtomicReference<Booking> firstResult =
                new AtomicReference<>();

        Instant lowerBound =
                databaseNow();

        ResultActions publicResult =
                executeAfterFirstCancellation(

                        // TRANSACAO A - ADMINISTRADOR

                        () -> {

                            Booking cancelled =
                                    cancelBookingUseCase.execute(
                                            booking.tenantId(),
                                            booking.bookingId(),
                                            administratorId
                                    );

                            assertThat(cancelled.status())
                                    .isEqualTo(BookingStatus.CANCELLED);

                            firstResult.set(cancelled);
                        },

                        // TRANSACAO B - CLIENTE

                        () -> cancel(
                                booking,
                                token,
                                "Motivo que nao deve substituir o administrativo"
                        )
                );

        Instant upperBound =
                databaseNow();

        // Validar exclusivamente o contrato HTTP.
        // O cliente recebe sucesso idempotente,
        // mas não e o autor do cancelamento original.

        assertCancelledResponse(
                publicResult,
                booking
        );

        assertThat(firstResult.get())
                .isNotNull();

        // Validar o estado persistido e o verdadeiro
        // responsável pelo cancelamento.

        BookingStatusHistory cancellation =
                assertConcurrentCancellationIntegrity(
                        before,
                        historyBefore,
                        BookingActorType.ADMIN_USER,
                        administratorId,
                        null,
                        null,
                        lowerBound,
                        upperBound
                );

        assertThat(persistedBooking(booking))
                .isEqualTo(firstResult.get());

        assertThat(cancellation.changedAt())
                .isEqualTo(firstResult.get().updatedAt());

        // A tentativa pública consome a cota,
        // mesmo quando o resultado e idempotente.

        assertThat(cancellationQuotaConsumption())
                .isEqualTo(quotaBefore + 1);
    }

    @Test
    void shouldRejectAdministrativeCancellationWhenPublicCancellationCommitsFirst()
            throws Exception {

        setBookingStatus("CONFIRMED");

        UUID administratorId =
                createCancellationAdministrator();

        String token =
                issueValidToken(booking);

        Booking before =
                persistedBooking(booking);

        List<BookingStatusHistory> historyBefore =
                persistedHistory(booking);

        assertThat(before.status())
                .isEqualTo(BookingStatus.CONFIRMED);

        assertThat(cancellationHistory(booking))
                .isEmpty();

        int quotaBefore =
                cancellationQuotaConsumption();

        String reason =
                "Cancelamento realizado primeiro pelo cliente";

        AtomicReference<Booking> firstResult =
                new AtomicReference<>();

        Instant lowerBound =
                databaseNow();

        Boolean administrativeConflict =
                executeAfterFirstCancellation(

                        // TRANSACAO A - CLIENTE

                        () -> {

                            var result =
                                    cancelPublicBookingUseCase.execute(
                                            booking.slug(),
                                            booking.bookingId(),
                                            token,
                                            reason
                                    );

                            assertThat(result.bookingId())
                                    .isEqualTo(booking.bookingId());

                            assertThat(result.status())
                                    .isEqualTo(BookingStatus.CANCELLED);

                            firstResult.set(
                                    persistedBooking(booking)
                            );
                        },

                        // TRANSAÇÃO B - ADMINISTRADOR

                        () -> {

                            assertThatThrownBy(
                                    () -> cancelBookingUseCase.execute(
                                            booking.tenantId(),
                                            booking.bookingId(),
                                            administratorId
                                    )
                            ).isInstanceOf(
                                    BookingConflictException.class
                            );

                            return true;
                        }
                );

        Instant upperBound =
                databaseNow();

        assertThat(administrativeConflict)
                .isTrue();

        assertThat(firstResult.get())
                .isNotNull();

        BookingStatusHistory cancellation =
                assertConcurrentCancellationIntegrity(
                        before,
                        historyBefore,
                        BookingActorType.PUBLIC_CUSTOMER,
                        null,
                        before.customerId(),
                        reason,
                        lowerBound,
                        upperBound
                );

        assertThat(persistedBooking(booking))
                .isEqualTo(firstResult.get());

        assertThat(cancellation.changedAt())
                .isEqualTo(firstResult.get().updatedAt());

        assertThat(cancellationQuotaConsumption())
                .isEqualTo(quotaBefore + 1);
    }

    @Test
    void shouldAllowOnlyFirstAdministrativeCancellationToCommit()
            throws Exception {

        setBookingStatus("CONFIRMED");

        UUID firstAdministratorId =
                createCancellationAdministrator();

        UUID secondAdministratorId =
                createCancellationAdministrator();

        assertThat(firstAdministratorId)
                .isNotEqualTo(secondAdministratorId);

        Booking before =
                persistedBooking(booking);

        List<BookingStatusHistory> historyBefore =
                persistedHistory(booking);

        assertThat(before.status())
                .isEqualTo(BookingStatus.CONFIRMED);

        assertThat(cancellationHistory(booking))
                .isEmpty();

        int quotaBefore =
                cancellationQuotaConsumption();

        AtomicReference<Booking> firstResult =
                new AtomicReference<>();

        Instant lowerBound =
                databaseNow();

        Boolean secondAdministratorConflict =
                executeAfterFirstCancellation(

                        // TRANSACAO A - ADMINISTRADOR 1

                        () -> {

                            Booking cancelled =
                                    cancelBookingUseCase.execute(
                                            booking.tenantId(),
                                            booking.bookingId(),
                                            firstAdministratorId
                                    );

                            assertThat(cancelled.status())
                                    .isEqualTo(BookingStatus.CANCELLED);

                            firstResult.set(cancelled);
                        },

                        // TRANSACAO B - ADMINISTRADOR 2

                        () -> {

                            assertThatThrownBy(
                                    () -> cancelBookingUseCase.execute(
                                            booking.tenantId(),
                                            booking.bookingId(),
                                            secondAdministratorId
                                    )
                            ).isInstanceOf(
                                    BookingConflictException.class
                            );

                            return true;
                        }
                );

        Instant upperBound =
                databaseNow();

        assertThat(secondAdministratorConflict)
                .isTrue();

        assertThat(firstResult.get())
                .isNotNull();

        BookingStatusHistory cancellation =
                assertConcurrentCancellationIntegrity(
                        before,
                        historyBefore,
                        BookingActorType.ADMIN_USER,
                        firstAdministratorId,
                        null,
                        null,
                        lowerBound,
                        upperBound
                );

        assertThat(cancellation.changedBy())
                .isNotEqualTo(secondAdministratorId);

        assertThat(persistedBooking(booking))
                .isEqualTo(firstResult.get());

        assertThat(cancellation.changedAt())
                .isEqualTo(firstResult.get().updatedAt());

        // Nenhuma operacao publica foi realizada.

        assertThat(cancellationQuotaConsumption())
                .isEqualTo(quotaBefore);
    }

    @Test
    void shouldRejectConfirmationWhenPublicCancellationCommitsFirst()
            throws Exception {

        setPendingExpiration(
                databaseNow()
                        .plusSeconds(600)
                        .truncatedTo(ChronoUnit.MICROS)
        );

        UUID administratorId =
                createCancellationAdministrator();

        String token =
                issueValidToken(booking);

        String reason =
                "Cancelamento publico antes da confirmação";

        Booking before =
                persistedBooking(booking);

        List<BookingStatusHistory> historyBefore =
                persistedHistory(booking);

        int quotaBefore =
                cancellationQuotaConsumption();

        Instant lowerBound =
                databaseNow();

        AtomicReference<Booking> cancelledBooking =
                new AtomicReference<>();

        BookingConflictException conflict =
                executeAfterFirstTransition(

                        () -> {

                            var result =
                                    cancelPublicBookingUseCase.execute(
                                            booking.slug(),
                                            booking.bookingId(),
                                            token,
                                            reason
                                    );

                            assertThat(result.status())
                                    .isEqualTo(BookingStatus.CANCELLED);

                            cancelledBooking.set(
                                    persistedBooking(booking)
                            );
                        },

                        BookingStatus.CANCELLED,

                        () -> {

                            try {

                                confirmBookingUseCase.execute(
                                        booking.tenantId(),
                                        booking.bookingId(),
                                        administratorId
                                );

                                throw new AssertionError(
                                        "A confirmação deveria ser rejeitada"
                                );

                            } catch (BookingConflictException exception) {

                                return exception;
                            }
                        }
                );

        Instant upperBound =
                databaseNow();

        assertThat(conflict)
                .isNotNull();

        assertConcurrentCancellationIntegrity(
                before,
                historyBefore,
                BookingActorType.PUBLIC_CUSTOMER,
                null,
                before.customerId(),
                reason,
                lowerBound,
                upperBound
        );

        assertThat(persistedBooking(booking))
                .isEqualTo(cancelledBooking.get());

        assertThat(cancellationQuotaConsumption())
                .isEqualTo(quotaBefore + 1);

        assertScheduleReleasedAfterConcurrentCancellation(
                before
        );
    }

    @Test
    void shouldAllowPublicCancellationWhenConfirmationCommitsFirst()
            throws Exception {

        setPendingExpiration(
                databaseNow()
                        .plusSeconds(600)
                        .truncatedTo(ChronoUnit.MICROS)
        );

        UUID administratorId =
                createCancellationAdministrator();

        String token =
                issueValidToken(booking);

        String reason =
                "Cancelamento publico apos confirmacao";

        Booking before =
                persistedBooking(booking);

        List<BookingStatusHistory> historyBefore =
                persistedHistory(booking);

        int quotaBefore =
                cancellationQuotaConsumption();

        AtomicReference<Booking> confirmedBooking =
                new AtomicReference<>();

        Instant lowerBound =
                databaseNow();

        ResultActions result =
                executeAfterFirstTransition(

                        () -> {

                            Booking confirmed =
                                    confirmBookingUseCase.execute(
                                            booking.tenantId(),
                                            booking.bookingId(),
                                            administratorId
                                    );

                            assertThat(confirmed.status())
                                    .isEqualTo(BookingStatus.CONFIRMED);

                            confirmedBooking.set(confirmed);
                        },

                        BookingStatus.CONFIRMED,

                        () -> cancel(
                                booking,
                                token,
                                reason
                        )
                );

        Instant upperBound =
                databaseNow();

        assertCancelledResponse(
                result,
                booking
        );

        assertConfirmationThenCancellationIntegrity(
                before,
                confirmedBooking.get(),
                historyBefore,
                administratorId,
                BookingActorType.PUBLIC_CUSTOMER,
                null,
                before.customerId(),
                reason,
                lowerBound,
                upperBound
        );

        assertThat(cancellationQuotaConsumption())
                .isEqualTo(quotaBefore + 1);

        assertScheduleReleasedAfterConcurrentCancellation(
                before
        );
    }

    @Test
    void shouldRejectConfirmationWhenAdministrativeCancellationCommitsFirst()
            throws Exception {

        setPendingExpiration(
                databaseNow()
                        .plusSeconds(600)
                        .truncatedTo(ChronoUnit.MICROS)
        );

        UUID cancellationAdministrator =
                createCancellationAdministrator();

        UUID confirmationAdministrator =
                createCancellationAdministrator();

        Booking before =
                persistedBooking(booking);

        List<BookingStatusHistory> historyBefore =
                persistedHistory(booking);

        int quotaBefore =
                cancellationQuotaConsumption();

        AtomicReference<Booking> cancelledBooking =
                new AtomicReference<>();

        Instant lowerBound =
                databaseNow();

        BookingConflictException conflict =
                executeAfterFirstTransition(

                        () -> {

                            Booking cancelled =
                                    cancelBookingUseCase.execute(
                                            booking.tenantId(),
                                            booking.bookingId(),
                                            cancellationAdministrator
                                    );

                            assertThat(cancelled.status())
                                    .isEqualTo(BookingStatus.CANCELLED);

                            cancelledBooking.set(cancelled);
                        },

                        BookingStatus.CANCELLED,

                        () -> {

                            try {

                                confirmBookingUseCase.execute(
                                        booking.tenantId(),
                                        booking.bookingId(),
                                        confirmationAdministrator
                                );

                                throw new AssertionError(
                                        "A confirmacao deveria ser rejeitada"
                                );

                            } catch (BookingConflictException exception) {

                                return exception;
                            }
                        }
                );

        Instant upperBound =
                databaseNow();

        assertThat(conflict)
                .isNotNull();

        assertConcurrentCancellationIntegrity(
                before,
                historyBefore,
                BookingActorType.ADMIN_USER,
                cancellationAdministrator,
                null,
                null,
                lowerBound,
                upperBound
        );

        assertThat(persistedBooking(booking))
                .isEqualTo(cancelledBooking.get());

        assertThat(cancellationQuotaConsumption())
                .isEqualTo(quotaBefore);

        assertScheduleReleasedAfterConcurrentCancellation(
                before
        );
    }

    @Test
    void shouldAllowAdministrativeCancellationWhenConfirmationCommitsFirst()
            throws Exception {

        setPendingExpiration(
                databaseNow()
                        .plusSeconds(600)
                        .truncatedTo(ChronoUnit.MICROS)
        );

        UUID confirmationAdministrator =
                createCancellationAdministrator();

        UUID cancellationAdministrator =
                createCancellationAdministrator();

        Booking before =
                persistedBooking(booking);

        List<BookingStatusHistory> historyBefore =
                persistedHistory(booking);

        int quotaBefore =
                cancellationQuotaConsumption();

        AtomicReference<Booking> confirmedBooking =
                new AtomicReference<>();

        Instant lowerBound =
                databaseNow();

        Booking cancelled =
                executeAfterFirstTransition(

                        () -> {

                            Booking confirmed =
                                    confirmBookingUseCase.execute(
                                            booking.tenantId(),
                                            booking.bookingId(),
                                            confirmationAdministrator
                                    );

                            assertThat(confirmed.status())
                                    .isEqualTo(BookingStatus.CONFIRMED);

                            confirmedBooking.set(confirmed);
                        },

                        BookingStatus.CONFIRMED,

                        () -> cancelBookingUseCase.execute(
                                booking.tenantId(),
                                booking.bookingId(),
                                cancellationAdministrator
                        )
                );

        Instant upperBound =
                databaseNow();

        assertThat(cancelled.status())
                .isEqualTo(BookingStatus.CANCELLED);

        assertThat(persistedBooking(booking))
                .isEqualTo(cancelled);

        assertConfirmationThenCancellationIntegrity(
                before,
                confirmedBooking.get(),
                historyBefore,
                confirmationAdministrator,
                BookingActorType.ADMIN_USER,
                cancellationAdministrator,
                null,
                null,
                lowerBound,
                upperBound
        );

        assertThat(cancellationQuotaConsumption())
                .isEqualTo(quotaBefore);

        assertScheduleReleasedAfterConcurrentCancellation(
                before
        );
    }

    @Test
    void shouldRejectPublicCancellationWhenExpirationCommitsFirst()
            throws Exception {

        String token = issueValidToken(booking);

        setPendingExpiration(
                databaseNow()
                        .minusSeconds(1)
                        .truncatedTo(ChronoUnit.MICROS)
        );

        Booking before = persistedBooking(booking);

        List<BookingStatusHistory> historyBefore =
                persistedHistory(booking);

        int quotaBefore =
                cancellationQuotaConsumption();

        Instant lowerBound = databaseNow();

        AtomicReference<Booking> expiredBooking =
                new AtomicReference<>();

        ResultActions response =
                executeAfterFirstTransition(

                        () -> {

                            assertThat(
                                    expireOverlappingBooking(before)
                            ).isEqualTo(1);

                            expiredBooking.set(
                                    persistedBooking(booking)
                            );
                        },

                        BookingStatus.EXPIRED,

                        () -> cancel(
                                booking,
                                token,
                                "Cancelamento concorrente com expiracao"
                        )
                );

        response.andExpect(
                status().isConflict()
        );

        Instant upperBound = databaseNow();

        assertConcurrentExpirationIntegrity(
                before,
                historyBefore,
                lowerBound,
                upperBound
        );

        assertThat(persistedBooking(booking))
                .isEqualTo(expiredBooking.get());

        assertThat(cancellationQuotaConsumption())
                .isEqualTo(quotaBefore + 1);

        assertScheduleReleasedAfterConcurrentCancellation(
                before
        );
    }

    @Test
    void shouldRejectAdministrativeCancellationWhenExpirationCommitsFirst()
            throws Exception {

        UUID administratorId =
                createCancellationAdministrator();

        setPendingExpiration(
                databaseNow()
                        .minusSeconds(1)
                        .truncatedTo(ChronoUnit.MICROS)
        );

        Booking before =
                persistedBooking(booking);

        List<BookingStatusHistory> historyBefore =
                persistedHistory(booking);

        int quotaBefore =
                cancellationQuotaConsumption();

        Instant lowerBound =
                databaseNow();

        AtomicReference<Booking> expiredBooking =
                new AtomicReference<>();

        BookingConflictException conflict =
                executeAfterFirstTransition(

                        () -> {

                            assertThat(
                                    expireOverlappingBooking(before)
                            ).isEqualTo(1);

                            expiredBooking.set(
                                    persistedBooking(booking)
                            );
                        },

                        BookingStatus.EXPIRED,

                        () -> {

                            try {

                                cancelBookingUseCase.execute(
                                        booking.tenantId(),
                                        booking.bookingId(),
                                        administratorId
                                );

                                throw new AssertionError(
                                        "O cancelamento deveria ser rejeitado"
                                );

                            } catch (BookingConflictException exception) {

                                return exception;
                            }
                        }
                );

        assertThat(conflict)
                .isNotNull();

        Instant upperBound =
                databaseNow();

        assertConcurrentExpirationIntegrity(
                before,
                historyBefore,
                lowerBound,
                upperBound
        );

        assertThat(persistedBooking(booking))
                .isEqualTo(expiredBooking.get());

        assertThat(cancellationQuotaConsumption())
                .isEqualTo(quotaBefore);

        assertScheduleReleasedAfterConcurrentCancellation(
                before
        );
    }

    @Test
    void shouldNotExpireBookingWhenPublicCancellationCommitsFirst()
            throws Exception {

        String token =
                issueValidToken(booking);

        String reason =
                "Cancelamento publico antes da expiracao";

        Instant deadline =
                newLockBoundaryDeadline();

        setPendingExpiration(deadline);

        Booking before =
                persistedBooking(booking);

        List<BookingStatusHistory> historyBefore =
                persistedHistory(booking);

        int quotaBefore =
                cancellationQuotaConsumption();

        Instant lowerBound =
                databaseNow();

        AtomicReference<Booking> cancelledBooking =
                new AtomicReference<>();

        Integer expiredCount =
                executeAfterFirstTransition(

                        () -> {

                            var result =
                                    cancelPublicBookingUseCase.execute(
                                            booking.slug(),
                                            booking.bookingId(),
                                            token,
                                            reason
                                    );

                            assertThat(result.status())
                                    .isEqualTo(
                                            BookingStatus.CANCELLED
                                    );

                            Booking cancelled =
                                    persistedBooking(booking);

                            assertThat(cancelled.updatedAt())
                                    .isBefore(deadline);

                            cancelledBooking.set(cancelled);
                        },

                        BookingStatus.CANCELLED,

                        () -> {

                            awaitSqlBoundary(deadline);

                            assertThat(databaseNow())
                                    .isAfterOrEqualTo(deadline);

                            return expireOverlappingBookingInTransaction(
                                    before
                            );
                        },

                        Duration.ofSeconds(30)
                );

        Instant upperBound =
                databaseNow();

        assertThat(expiredCount)
                .isZero();

        assertConcurrentCancellationIntegrity(
                before,
                historyBefore,
                BookingActorType.PUBLIC_CUSTOMER,
                null,
                before.customerId(),
                reason,
                lowerBound,
                upperBound
        );

        assertThat(persistedBooking(booking))
                .isEqualTo(cancelledBooking.get());

        assertThat(cancellationQuotaConsumption())
                .isEqualTo(quotaBefore + 1);

        assertScheduleReleasedAfterConcurrentCancellation(
                before
        );
    }

    @Test
    void shouldNotExpireBookingWhenAdministrativeCancellationCommitsFirst()
            throws Exception {

        UUID administratorId =
                createCancellationAdministrator();

        Instant deadline =
                newLockBoundaryDeadline();

        setPendingExpiration(deadline);

        Booking before =
                persistedBooking(booking);

        List<BookingStatusHistory> historyBefore =
                persistedHistory(booking);

        int quotaBefore =
                cancellationQuotaConsumption();

        Instant lowerBound =
                databaseNow();

        AtomicReference<Booking> cancelledBooking =
                new AtomicReference<>();

        Integer expiredCount =
                executeAfterFirstTransition(

                        () -> {

                            Booking cancelled =
                                    cancelBookingUseCase.execute(
                                            booking.tenantId(),
                                            booking.bookingId(),
                                            administratorId
                                    );

                            assertThat(cancelled.status())
                                    .isEqualTo(
                                            BookingStatus.CANCELLED
                                    );

                            assertThat(cancelled.updatedAt())
                                    .isBefore(deadline);

                            cancelledBooking.set(cancelled);
                        },

                        BookingStatus.CANCELLED,

                        () -> {

                            awaitSqlBoundary(deadline);

                            assertThat(databaseNow())
                                    .isAfterOrEqualTo(deadline);

                            return expireOverlappingBookingInTransaction(
                                    before
                            );
                        },

                        Duration.ofSeconds(30)
                );

        Instant upperBound =
                databaseNow();

        assertThat(expiredCount)
                .isZero();

        assertConcurrentCancellationIntegrity(
                before,
                historyBefore,
                BookingActorType.ADMIN_USER,
                administratorId,
                null,
                null,
                lowerBound,
                upperBound
        );

        assertThat(persistedBooking(booking))
                .isEqualTo(cancelledBooking.get());

        assertThat(cancellationQuotaConsumption())
                .isEqualTo(quotaBefore);

        assertScheduleReleasedAfterConcurrentCancellation(
                before
        );
    }

    @Test
    void shouldSkipPublicCancellationAndPreserveCommittedCancellation()
            throws Exception {

        assertGlobalExpirationDuringCancellation(
                true,
                false
        );
    }

    @Test
    void shouldSkipAdministrativeCancellationAndPreserveCommittedCancellation()
            throws Exception {

        assertGlobalExpirationDuringCancellation(
                false,
                false
        );
    }

    @Test
    void shouldRecoverExpiredBookingAfterPublicCancellationRollback()
            throws Exception {

        assertGlobalExpirationDuringCancellation(
                true,
                true
        );
    }

    @Test
    void shouldRecoverExpiredBookingAfterAdministrativeCancellationRollback()
            throws Exception {

        assertGlobalExpirationDuringCancellation(
                false,
                true
        );
    }

    @Test
    void shouldRejectPublicCancellationWhenCredentialRevocationCommitsFirst()
            throws Exception {

        setBookingStatus("CONFIRMED");

        String token = issueValidToken(booking);

        PublicBookingAccessToken credentialBefore =
                persistedCancellationCredential(token);

        Booking before =
                persistedBooking(booking);

        List<BookingStatusHistory> historyBefore =
                persistedHistory(booking);

        int quotaBefore =
                cancellationQuotaConsumption();

        AtomicReference<Instant> revokedAt =
                new AtomicReference<>();

        assertThat(credentialBefore.revokedAt())
                .isNull();

        ResultActions result =
                executeOrderedCredentialCancellationRace(
                        () -> {

                            revokedAt.set(
                                    revokeCancellationCredential(
                                            credentialBefore
                                    )
                            );

                            assertThat(
                                    persistedCancellationCredential(token)
                                            .revokedAt()
                            ).isEqualTo(revokedAt.get());

                            assertTemporalStateUnchanged(
                                    before,
                                    historyBefore
                            );
                        },
                        false,
                        () -> cancel(
                                booking,
                                token,
                                "Cancelamento apos revogacao"
                        )
                );

        result.andExpect(status().isUnauthorized());

        assertTemporalStateUnchanged(
                before,
                historyBefore
        );

        assertCancellationCredentialRevoked(
                credentialBefore,
                token,
                revokedAt.get()
        );

        assertPhysicalOccupancyPreservedAfterCredentialRace(
                before
        );

        assertThat(cancellationQuotaConsumption())
                .as("Credencial revogada nao deve consumir quota por agendamento")
                .isEqualTo(quotaBefore);
    }

    @Test
    void shouldAllowCredentialRevocationWhenPublicCancellationCommitsFirst()
            throws Exception {

        setBookingStatus("CONFIRMED");

        String token = issueValidToken(booking);

        PublicBookingAccessToken credentialBefore =
                persistedCancellationCredential(token);

        Booking before =
                persistedBooking(booking);

        List<BookingStatusHistory> historyBefore =
                persistedHistory(booking);

        int quotaBefore =
                cancellationQuotaConsumption();

        String reason =
                "Cancelamento antes da revogacao";

        Instant lowerBound = databaseNow();

        Instant revokedAt =
                executeOrderedCredentialCancellationRace(
                        () -> {

                            executePublicCancellationInsideCredentialRace(
                                    token,
                                    reason
                            );

                            assertConcurrentCancellationIntegrity(
                                    before,
                                    historyBefore,
                                    BookingActorType.PUBLIC_CUSTOMER,
                                    null,
                                    before.customerId(),
                                    reason,
                                    lowerBound,
                                    databaseNow()
                            );

                            assertThat(
                                    persistedCancellationCredential(token)
                            ).isEqualTo(credentialBefore);
                        },
                        false,
                        () -> revokeCredentialInIndependentTransaction(
                                credentialBefore
                        )
                );

        BookingStatusHistory cancellation =
                assertConcurrentCancellationIntegrity(
                        before,
                        historyBefore,
                        BookingActorType.PUBLIC_CUSTOMER,
                        null,
                        before.customerId(),
                        reason,
                        lowerBound,
                        databaseNow()
                );

        assertCancellationCredentialRevoked(
                credentialBefore,
                token,
                revokedAt
        );

        assertThat(revokedAt)
                .isAfterOrEqualTo(
                        cancellation.changedAt()
                );

        assertScheduleReleasedAfterConcurrentCancellation(
                before
        );

        assertThat(cancellationQuotaConsumption())
                .isEqualTo(quotaBefore + 1);

        // Uma nova tentativa com a credencial revogada
        // deve ser rejeitada, mesmo com a reserva cancelada.

        cancel(
                booking,
                token,
                "Nova tentativa apos revogacao"
        ).andExpect(status().isUnauthorized());

        assertThat(cancellationQuotaConsumption())
                .isEqualTo(quotaBefore + 1);

        assertThat(cancellationHistory(booking))
                .containsExactly(cancellation);
    }

    @Test
    void shouldAllowPublicCancellationWhenCredentialRevocationRollsBack()
            throws Exception {

        setBookingStatus("CONFIRMED");

        String token = issueValidToken(booking);

        PublicBookingAccessToken credentialBefore =
                persistedCancellationCredential(token);

        Booking before =
                persistedBooking(booking);

        List<BookingStatusHistory> historyBefore =
                persistedHistory(booking);

        int quotaBefore =
                cancellationQuotaConsumption();

        String reason =
                "Cancelamento apos rollback da revogacao";

        Instant lowerBound = databaseNow();

        ResultActions result =
                executeOrderedCredentialCancellationRace(
                        () -> {

                            Instant revokedAt =
                                    revokeCancellationCredential(
                                            credentialBefore
                                    );

                            assertThat(
                                    persistedCancellationCredential(token)
                                            .revokedAt()
                            ).isEqualTo(revokedAt);

                            assertTemporalStateUnchanged(
                                    before,
                                    historyBefore
                            );
                        },
                        true,
                        () -> cancel(
                                booking,
                                token,
                                reason
                        )
                );

        assertCancelledResponse(
                result,
                booking
        );

        assertThat(
                persistedCancellationCredential(token)
        ).isEqualTo(credentialBefore);

        assertConcurrentCancellationIntegrity(
                before,
                historyBefore,
                BookingActorType.PUBLIC_CUSTOMER,
                null,
                before.customerId(),
                reason,
                lowerBound,
                databaseNow()
        );

        assertScheduleReleasedAfterConcurrentCancellation(
                before
        );

        assertThat(cancellationQuotaConsumption())
                .isEqualTo(quotaBefore + 1);
    }

    @Test
    void shouldAllowCredentialRevocationWhenPublicCancellationRollsBack()
            throws Exception {

        setBookingStatus("CONFIRMED");

        String token = issueValidToken(booking);

        PublicBookingAccessToken credentialBefore =
                persistedCancellationCredential(token);

        Booking before =
                persistedBooking(booking);

        List<BookingStatusHistory> historyBefore =
                persistedHistory(booking);

        int quotaBefore =
                cancellationQuotaConsumption();

        String reason =
                "Cancelamento com rollback antes da revogacao";

        Instant lowerBound = databaseNow();

        Instant revokedAt =
                executeOrderedCredentialCancellationRace(
                        () -> {

                            executePublicCancellationInsideCredentialRace(
                                    token,
                                    reason
                            );

                            assertConcurrentCancellationIntegrity(
                                    before,
                                    historyBefore,
                                    BookingActorType.PUBLIC_CUSTOMER,
                                    null,
                                    before.customerId(),
                                    reason,
                                    lowerBound,
                                    databaseNow()
                            );

                            assertScheduleReleasedAfterConcurrentCancellation(
                                    before
                            );
                        },
                        true,
                        () -> revokeCredentialInIndependentTransaction(
                                credentialBefore
                        )
                );

        assertTemporalStateUnchanged(
                before,
                historyBefore
        );

        assertCancellationCredentialRevoked(
                credentialBefore,
                token,
                revokedAt
        );

        assertPhysicalOccupancyPreservedAfterCredentialRace(
                before
        );

        // O rate limit possui persistencia independente
        // da transacao de negocio.

        assertThat(cancellationQuotaConsumption())
                .isEqualTo(quotaBefore + 1);

        cancel(
                booking,
                token,
                "Tentativa apos revogacao definitiva"
        ).andExpect(status().isUnauthorized());

        assertThat(cancellationQuotaConsumption())
                .isEqualTo(quotaBefore + 1);

        assertTemporalStateUnchanged(
                before,
                historyBefore
        );
    }

    @Test
    void shouldRejectPublicCancellationWhenBulkCredentialRevocationCommitsFirst()
            throws Exception {

        setBookingStatus("CONFIRMED");

        String tokenA = issueValidToken(booking);
        String tokenB = issueValidToken(booking);

        PublicBookingAccessToken credentialA =
                persistedCancellationCredential(tokenA);

        PublicBookingAccessToken credentialB =
                persistedCancellationCredential(tokenB);

        assertThat(credentialA.id())
                .isNotEqualTo(credentialB.id());

        Booking before =
                persistedBooking(booking);

        List<BookingStatusHistory> historyBefore =
                persistedHistory(booking);

        int quotaBefore =
                cancellationQuotaConsumption();

        int credentialsBefore =
                countUnrevokedCancellationCredentials();

        AtomicReference<Instant> revokedAt =
                new AtomicReference<>();

        ResultActions result =
                executeOrderedCredentialCancellationRace(
                        () -> {

                            revokedAt.set(
                                    revokeAllCancellationCredentials(
                                            credentialsBefore
                                    )
                            );

                            assertCancellationCredentialRevoked(
                                    credentialA,
                                    tokenA,
                                    revokedAt.get()
                            );

                            assertCancellationCredentialRevoked(
                                    credentialB,
                                    tokenB,
                                    revokedAt.get()
                            );

                            assertTemporalStateUnchanged(
                                    before,
                                    historyBefore
                            );
                        },
                        false,
                        () -> cancel(
                                booking,
                                tokenA,
                                "Cancelamento apos revogacao coletiva"
                        )
                );

        result.andExpect(status().isUnauthorized());

        assertCancellationCredentialRevoked(
                credentialA,
                tokenA,
                revokedAt.get()
        );

        assertCancellationCredentialRevoked(
                credentialB,
                tokenB,
                revokedAt.get()
        );

        assertThat(countUnrevokedCancellationCredentials())
                .isZero();

        cancel(
                booking,
                tokenB,
                "Cancelamento com segunda credencial revogada"
        ).andExpect(status().isUnauthorized());

        assertTemporalStateUnchanged(
                before,
                historyBefore
        );

        assertPhysicalOccupancyPreservedAfterCredentialRace(
                before
        );

        assertThat(cancellationQuotaConsumption())
                .isEqualTo(quotaBefore);
    }

    @Test
    void shouldAllowBulkCredentialRevocationWhenPublicCancellationCommitsFirst()
            throws Exception {

        setBookingStatus("CONFIRMED");

        String tokenA = issueValidToken(booking);
        String tokenB = issueValidToken(booking);

        PublicBookingAccessToken credentialA =
                persistedCancellationCredential(tokenA);

        PublicBookingAccessToken credentialB =
                persistedCancellationCredential(tokenB);

        Booking before =
                persistedBooking(booking);

        List<BookingStatusHistory> historyBefore =
                persistedHistory(booking);

        int quotaBefore =
                cancellationQuotaConsumption();

        int credentialsBefore =
                countUnrevokedCancellationCredentials();

        String reason =
                "Cancelamento antes da revogacao coletiva";

        Instant lowerBound = databaseNow();

        Instant revokedAt =
                executeOrderedCredentialCancellationRace(
                        () -> {

                            executePublicCancellationInsideCredentialRace(
                                    tokenA,
                                    reason
                            );

                            assertConcurrentCancellationIntegrity(
                                    before,
                                    historyBefore,
                                    BookingActorType.PUBLIC_CUSTOMER,
                                    null,
                                    before.customerId(),
                                    reason,
                                    lowerBound,
                                    databaseNow()
                            );

                            assertThat(
                                    persistedCancellationCredential(tokenA)
                            ).isEqualTo(credentialA);

                            assertThat(
                                    persistedCancellationCredential(tokenB)
                            ).isEqualTo(credentialB);
                        },
                        false,
                        () -> revokeAllCredentialsInIndependentTransaction(
                                credentialsBefore
                        )
                );

        BookingStatusHistory cancellation =
                assertConcurrentCancellationIntegrity(
                        before,
                        historyBefore,
                        BookingActorType.PUBLIC_CUSTOMER,
                        null,
                        before.customerId(),
                        reason,
                        lowerBound,
                        databaseNow()
                );

        assertCancellationCredentialRevoked(
                credentialA,
                tokenA,
                revokedAt
        );

        assertCancellationCredentialRevoked(
                credentialB,
                tokenB,
                revokedAt
        );

        assertThat(countUnrevokedCancellationCredentials())
                .isZero();

        assertScheduleReleasedAfterConcurrentCancellation(
                before
        );

        assertThat(cancellationQuotaConsumption())
                .isEqualTo(quotaBefore + 1);

        cancel(
                booking,
                tokenA,
                "Nova tentativa com credencial A"
        ).andExpect(status().isUnauthorized());

        cancel(
                booking,
                tokenB,
                "Nova tentativa com credencial B"
        ).andExpect(status().isUnauthorized());

        assertThat(cancellationQuotaConsumption())
                .isEqualTo(quotaBefore + 1);

        assertThat(cancellationHistory(booking))
                .containsExactly(cancellation);
    }

    @Test
    void shouldAllowPublicCancellationWhenBulkCredentialRevocationRollsBack()
            throws Exception {

        setBookingStatus("CONFIRMED");

        String tokenA = issueValidToken(booking);
        String tokenB = issueValidToken(booking);

        PublicBookingAccessToken credentialA =
                persistedCancellationCredential(tokenA);

        PublicBookingAccessToken credentialB =
                persistedCancellationCredential(tokenB);

        Booking before =
                persistedBooking(booking);

        List<BookingStatusHistory> historyBefore =
                persistedHistory(booking);

        int quotaBefore =
                cancellationQuotaConsumption();

        int credentialsBefore =
                countUnrevokedCancellationCredentials();

        String reason =
                "Cancelamento apos rollback da revogacao coletiva";

        Instant lowerBound = databaseNow();

        ResultActions result =
                executeOrderedCredentialCancellationRace(
                        () -> {

                            Instant revokedAt =
                                    revokeAllCancellationCredentials(
                                            credentialsBefore
                                    );

                            assertCancellationCredentialRevoked(
                                    credentialA,
                                    tokenA,
                                    revokedAt
                            );

                            assertCancellationCredentialRevoked(
                                    credentialB,
                                    tokenB,
                                    revokedAt
                            );

                            assertThat(
                                    countUnrevokedCancellationCredentials()
                            ).isZero();

                            assertTemporalStateUnchanged(
                                    before,
                                    historyBefore
                            );
                        },
                        true,
                        () -> cancel(
                                booking,
                                tokenA,
                                reason
                        )
                );

        assertCancelledResponse(
                result,
                booking
        );

        assertThat(
                persistedCancellationCredential(tokenA)
        ).isEqualTo(credentialA);

        assertThat(
                persistedCancellationCredential(tokenB)
        ).isEqualTo(credentialB);

        assertThat(countUnrevokedCancellationCredentials())
                .isEqualTo(credentialsBefore);

        BookingStatusHistory cancellation =
                assertConcurrentCancellationIntegrity(
                        before,
                        historyBefore,
                        BookingActorType.PUBLIC_CUSTOMER,
                        null,
                        before.customerId(),
                        reason,
                        lowerBound,
                        databaseNow()
                );

        assertScheduleReleasedAfterConcurrentCancellation(
                before
        );

        assertThat(cancellationQuotaConsumption())
                .isEqualTo(quotaBefore + 1);

        // A segunda credencial tambem deve permanecer valida.
        // O cancelamento repetido deve ser idempotente.

        Booking cancelled =
                persistedBooking(booking);

        ResultActions repeated =
                cancel(
                        booking,
                        tokenB,
                        "Cancelamento repetido com segunda credencial"
                );

        assertCancelledResponse(
                repeated,
                booking
        );

        assertThat(persistedBooking(booking))
                .isEqualTo(cancelled);

        assertThat(cancellationHistory(booking))
                .containsExactly(cancellation);

        assertThat(cancellationQuotaConsumption())
                .isEqualTo(quotaBefore + 2);
    }

    @Test
    void shouldAllowBulkCredentialRevocationWhenPublicCancellationRollsBack()
            throws Exception {

        setBookingStatus("CONFIRMED");

        String tokenA = issueValidToken(booking);
        String tokenB = issueValidToken(booking);

        PublicBookingAccessToken credentialA =
                persistedCancellationCredential(tokenA);

        PublicBookingAccessToken credentialB =
                persistedCancellationCredential(tokenB);

        Booking before =
                persistedBooking(booking);

        List<BookingStatusHistory> historyBefore =
                persistedHistory(booking);

        int quotaBefore =
                cancellationQuotaConsumption();

        int credentialsBefore =
                countUnrevokedCancellationCredentials();

        String reason =
                "Rollback do cancelamento antes da revogacao coletiva";

        Instant lowerBound = databaseNow();

        Instant revokedAt =
                executeOrderedCredentialCancellationRace(
                        () -> {

                            executePublicCancellationInsideCredentialRace(
                                    tokenA,
                                    reason
                            );

                            assertConcurrentCancellationIntegrity(
                                    before,
                                    historyBefore,
                                    BookingActorType.PUBLIC_CUSTOMER,
                                    null,
                                    before.customerId(),
                                    reason,
                                    lowerBound,
                                    databaseNow()
                            );

                            assertScheduleReleasedAfterConcurrentCancellation(
                                    before
                            );
                        },
                        true,
                        () -> revokeAllCredentialsInIndependentTransaction(
                                credentialsBefore
                        )
                );

        assertTemporalStateUnchanged(
                before,
                historyBefore
        );

        assertPhysicalOccupancyPreservedAfterCredentialRace(
                before
        );

        assertCancellationCredentialRevoked(
                credentialA,
                tokenA,
                revokedAt
        );

        assertCancellationCredentialRevoked(
                credentialB,
                tokenB,
                revokedAt
        );

        assertThat(countUnrevokedCancellationCredentials())
                .isZero();

        assertThat(cancellationQuotaConsumption())
                .isEqualTo(quotaBefore + 1);

        cancel(
                booking,
                tokenA,
                "Tentativa com credencial A revogada"
        ).andExpect(status().isUnauthorized());

        cancel(
                booking,
                tokenB,
                "Tentativa com credencial B revogada"
        ).andExpect(status().isUnauthorized());

        assertThat(cancellationQuotaConsumption())
                .isEqualTo(quotaBefore + 1);

        assertTemporalStateUnchanged(
                before,
                historyBefore
        );
    }

    @Test
    void shouldAllowCancellationWithAnotherCredentialWhileRevocationIsUncommitted()
            throws Exception {

        assertIndependentCredentialRevocationAndCancellation(false);
    }

    @Test
    void shouldPreserveCancellationWithAnotherCredentialWhenRevocationRollsBack()
            throws Exception {

        assertIndependentCredentialRevocationAndCancellation(true);
    }

    @Test
    void shouldAllowCancellationOfAnotherBookingWhileBulkRevocationIsUncommitted()
            throws Exception {

        Fixture alternative = new Fixture(
                fixture.tenantId(),
                fixture.slug(),
                fixture.serviceId(),
                fixture.professionalId(),
                fixture.start().plusSeconds(7200)
        );

        PublicBookingFixture anotherBooking =
                createPublicBooking(alternative);

        assertThat(anotherBooking.tenantId())
                .isEqualTo(booking.tenantId());

        assertThat(anotherBooking.bookingId())
                .isNotEqualTo(booking.bookingId());

        assertIndependentBulkRevocationAndCancellation(
                anotherBooking
        );
    }

    @Test
    void shouldAllowCancellationInAnotherTenantWhileBulkRevocationIsUncommitted()
            throws Exception {

        PublicBookingFixture anotherBooking =
                createPublicBooking();

        assertThat(anotherBooking.tenantId())
                .isNotEqualTo(booking.tenantId());

        assertThat(anotherBooking.bookingId())
                .isNotEqualTo(booking.bookingId());

        assertIndependentBulkRevocationAndCancellation(
                anotherBooking
        );
    }

    @Test
    void shouldPreserveCancellationCredentialWhenRevocationUsesWrongTenant()
            throws Exception {

        PublicBookingFixture anotherBooking =
                createPublicBooking();

        assertThat(anotherBooking.tenantId())
                .isNotEqualTo(booking.tenantId());

        assertCancellationAfterOutOfScopeRevocation(
                anotherBooking,
                anotherBooking.tenantId(),
                booking.bookingId()
        );
    }

    @Test
    void shouldPreserveCancellationCredentialWhenRevocationUsesWrongBooking()
            throws Exception {

        Fixture alternative = new Fixture(
                fixture.tenantId(),
                fixture.slug(),
                fixture.serviceId(),
                fixture.professionalId(),
                fixture.start().plusSeconds(7200)
        );

        PublicBookingFixture anotherBooking =
                createPublicBooking(alternative);

        assertThat(anotherBooking.tenantId())
                .isEqualTo(booking.tenantId());

        assertThat(anotherBooking.bookingId())
                .isNotEqualTo(booking.bookingId());

        assertCancellationAfterOutOfScopeRevocation(
                anotherBooking,
                booking.tenantId(),
                anotherBooking.bookingId()
        );
    }

    // =========================================================
    // E.6.1 - CONCORRENCIA PELA ULTIMA COTA DE CANCELAMENTO
    // =========================================================

    @Test
    void shouldAllowOnlyOneCancellationWhenSameCredentialDisputesLastQuota()
            throws Exception {

        setBookingStatus("CONFIRMED");

        String token = issueValidToken(booking);

        assertConcurrentCancellationWithLastQuota(
                token,
                token
        );
    }

    @Test
    void shouldAllowOnlyOneCancellationWhenDifferentCredentialsDisputeLastQuota()
            throws Exception {

        setBookingStatus("CONFIRMED");

        String firstToken = issueValidToken(booking);

        String secondToken = issueValidToken(booking);

        assertThat(firstToken)
                .isNotEqualTo(secondToken);

        assertConcurrentCancellationWithLastQuota(
                firstToken,
                secondToken
        );
    }

    // =========================================================
    // E.6.2 - ROLLBACK E ISOLAMENTO DAS COTAS
    // =========================================================

    @Test
    void shouldPreserveExhaustedCancellationQuotaAfterBusinessRollback()
            throws Exception {

        setBookingStatus("CONFIRMED");

        String token = issueValidToken(booking);

        Booking before =
                persistedBooking(booking);

        List<BookingStatusHistory> historyBefore =
                persistedHistory(booking);

        PublicBookingAccessToken credentialBefore =
                persistedCancellationCredential(token);

        assertThat(before.status())
                .isEqualTo(BookingStatus.CONFIRMED);

        int quotaBefore =
                cancellationQuotaConsumption();

        int limit =
                prepareLastCancellationQuota(booking);

        String reason =
                "Cancelamento com rollback apos consumo da ultima cota";

        Instant lowerBound = databaseNow();

        transactions.executeWithoutResult(transaction -> {

            var result = cancelPublicBookingUseCase.execute(
                    booking.slug(),
                    booking.bookingId(),
                    token,
                    reason
            );

            assertThat(result.bookingId())
                    .isEqualTo(booking.bookingId());

            assertThat(result.status())
                    .isEqualTo(BookingStatus.CANCELLED);

            Booking insideTransaction =
                    persistedBooking(booking);

            assertThat(insideTransaction.status())
                    .isEqualTo(BookingStatus.CANCELLED);

            assertThat(insideTransaction)
                    .usingRecursiveComparison()
                    .ignoringFields(
                            "status",
                            "updatedAt"
                    )
                    .isEqualTo(before);

            assertConcurrentCancellationIntegrity(
                    before,
                    historyBefore,
                    BookingActorType.PUBLIC_CUSTOMER,
                    null,
                    before.customerId(),
                    reason,
                    lowerBound,
                    databaseNow()
            );

            assertScheduleReleasedAfterConcurrentCancellation(
                    before
            );

            assertThat(cancellationQuotaConsumption())
                    .isEqualTo(quotaBefore + limit);

            // Reverter exclusivamente a transacao de negocio.
            transaction.setRollbackOnly();
        });

        // O agendamento deve retornar ao estado original.

        assertTemporalStateUnchanged(
                before,
                historyBefore
        );

        assertPhysicalOccupancyPreservedAfterCredentialRace(
                before
        );

        // A credencial nao deve sofrer nenhuma alteracao.

        assertThat(
                persistedCancellationCredential(token)
        ).isEqualTo(credentialBefore);

        assertThat(
                credentialBefore.isActiveAt(databaseNow())
        ).isTrue();

        // A ultima cota permanece consumida.

        assertThat(cancellationQuotaConsumption())
                .isEqualTo(quotaBefore + limit);

        // Mesmo com agendamento e credencial validos,
        // uma nova tentativa deve ser rejeitada.

        assertRateLimited(
                cancel(
                        booking,
                        token,
                        "Nova tentativa apos rollback"
                )
        );

        assertTemporalStateUnchanged(
                before,
                historyBefore
        );

        assertPhysicalOccupancyPreservedAfterCredentialRace(
                before
        );

        assertThat(
                persistedCancellationCredential(token)
        ).isEqualTo(credentialBefore);

        assertThat(cancellationQuotaConsumption())
                .isEqualTo(quotaBefore + limit);
    }

    @Test
    void shouldAllowCancellationOfIndependentBookingWhenOriginalQuotaIsExhausted()
            throws Exception {

        setBookingStatus("CONFIRMED");

        String originalToken =
                issueValidToken(booking);

        Booking originalBefore =
                persistedBooking(booking);

        List<BookingStatusHistory> originalHistoryBefore =
                persistedHistory(booking);

        PublicBookingAccessToken originalCredentialBefore =
                persistedCancellationCredential(originalToken);

        // Criar um segundo estabelecimento com
        // agendamento e credencial independentes.

        var independentFixture =
                createFixture();

        var independentBooking =
                createPublicBooking(independentFixture);

        assertThat(independentBooking.tenantId())
                .isNotEqualTo(booking.tenantId());

        assertThat(independentBooking.bookingId())
                .isNotEqualTo(booking.bookingId());

        jdbc.update(
                """
                        UPDATE appointments
                           SET status = 'CONFIRMED',
                               updated_at = clock_timestamp()
                         WHERE tenant_id = ?
                           AND id = ?
                        """,
                independentBooking.tenantId(),
                independentBooking.bookingId()
        );

        String independentToken =
                issueValidToken(independentBooking);

        Booking independentBefore =
                persistedBooking(independentBooking);

        List<BookingStatusHistory> independentHistoryBefore =
                persistedHistory(independentBooking);

        assertThat(independentBefore.status())
                .isEqualTo(BookingStatus.CONFIRMED);

        int quotaBefore =
                cancellationQuotaConsumption();

        int limit =
                prepareLastCancellationQuota(booking);

        // Consumir a ultima cota do agendamento original
        // sem alterar seu estado de negocio.

        rateLimit.enforce(
                CANCEL_BOOKING_POLICY,
                booking.tenantId()
                        + ":"
                        + booking.bookingId()
        );

        assertThat(cancellationQuotaConsumption())
                .isEqualTo(quotaBefore + limit);

        // Agendamento original deve ser bloqueado.

        assertRateLimited(
                cancel(
                        booking,
                        originalToken,
                        "Cancelamento com cota esgotada"
                )
        );

        assertTemporalStateUnchanged(
                originalBefore,
                originalHistoryBefore
        );

        assertThat(persistedBooking(independentBooking))
                .isEqualTo(independentBefore);

        assertThat(persistedHistory(independentBooking))
                .containsExactlyElementsOf(
                        independentHistoryBefore
                );

        // A cota do outro agendamento continua disponivel.

        String independentReason =
                "Cancelamento independente com cota disponivel";

        Instant lowerBound = databaseNow();

        assertCancelledResponse(
                cancel(
                        independentBooking,
                        independentToken,
                        independentReason
                ),
                independentBooking
        );

        Instant upperBound = databaseNow();

        Booking independentAfter =
                persistedBooking(independentBooking);

        assertThat(independentAfter.status())
                .isEqualTo(BookingStatus.CANCELLED);

        assertThat(independentAfter)
                .usingRecursiveComparison()
                .ignoringFields(
                        "status",
                        "updatedAt"
                )
                .isEqualTo(independentBefore);

        assertThat(independentAfter.updatedAt())
                .isBetween(
                        lowerBound,
                        upperBound
                );

        assertThat(independentAfter.updatedAt())
                .isBefore(independentAfter.start());

        List<BookingStatusHistory> independentHistoryAfter =
                persistedHistory(independentBooking);

        assertThat(independentHistoryAfter)
                .hasSize(
                        independentHistoryBefore.size() + 1
                )
                .containsAll(independentHistoryBefore);

        List<BookingStatusHistory> cancellations =
                cancellationHistory(independentBooking);

        assertThat(cancellations)
                .hasSize(1);

        BookingStatusHistory cancellation =
                cancellations.getFirst();

        assertThat(cancellation.tenantId())
                .isEqualTo(independentBooking.tenantId());

        assertThat(cancellation.bookingId())
                .isEqualTo(independentBooking.bookingId());

        assertThat(cancellation.previousStatus())
                .isEqualTo(BookingStatus.CONFIRMED);

        assertThat(cancellation.newStatus())
                .isEqualTo(BookingStatus.CANCELLED);

        assertThat(cancellation.actorType())
                .isEqualTo(BookingActorType.PUBLIC_CUSTOMER);

        assertThat(cancellation.actorCustomerId())
                .isEqualTo(independentBefore.customerId());

        assertThat(cancellation.changedBy())
                .isNull();

        assertThat(cancellation.reason())
                .isEqualTo(independentReason);

        assertThat(cancellation.changedAt())
                .isEqualTo(independentAfter.updatedAt());

        assertScheduleReleasedAfterConcurrentCancellation(
                independentBefore
        );

        // A operacao independente nao deve alterar
        // o agendamento original.

        assertTemporalStateUnchanged(
                originalBefore,
                originalHistoryBefore
        );

        assertPhysicalOccupancyPreservedAfterCredentialRace(
                originalBefore
        );

        assertThat(
                persistedCancellationCredential(originalToken)
        ).isEqualTo(originalCredentialBefore);

        // Cota original esgotada + uma tentativa independente.

        assertThat(cancellationQuotaConsumption())
                .isEqualTo(quotaBefore + limit + 1);

        // Confirmar que o sucesso do outro agendamento
        // nao restaurou a cota original.

        assertRateLimited(
                cancel(
                        booking,
                        originalToken,
                        "Nova tentativa no agendamento original"
                )
        );

        assertTemporalStateUnchanged(
                originalBefore,
                originalHistoryBefore
        );

        assertThat(persistedBooking(independentBooking))
                .isEqualTo(independentAfter);

        assertThat(persistedHistory(independentBooking))
                .containsExactlyElementsOf(
                        independentHistoryAfter
                );

        assertThat(cancellationQuotaConsumption())
                .isEqualTo(quotaBefore + limit + 1);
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

        assertCancelledResponse(
                result,
                target
        );

        assertCancellationTemporalConsistency(
                target
        );
    }

    private void assertCancelledResponse(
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

    private UUID createCancellationAdministrator() {

        UUID userId = UUID.randomUUID();

        transactions.executeWithoutResult(transaction -> {

            int insertedUser = jdbc.update(
                    """
                            INSERT INTO users (
                                id,
                                email,
                                password_hash,
                                full_name,
                                status
                            )
                            VALUES (?, ?, ?, ?, 'ACTIVE')
                            """,
                    userId,
                    "cancellation-admin-" + userId + "@example.test",
                    "test-only",
                    "Administrador de Cancelamento"
            );

            assertThat(insertedUser)
                    .isEqualTo(1);

            int insertedMembership = jdbc.update(
                    """
                            INSERT INTO tenant_memberships (
                                tenant_id,
                                user_id,
                                role,
                                status
                            )
                            VALUES (?, ?, 'TENANT_STAFF', 'ACTIVE')
                            """,
                    booking.tenantId(),
                    userId
            );

            assertThat(insertedMembership)
                    .isEqualTo(1);
        });

        return userId;
    }

    private <T> T executeAfterFirstCancellation(
            Runnable firstCancellation,
            Callable<T> concurrentCancellation
    ) throws Exception {

        CountDownLatch firstCancellationExecuted =
                new CountDownLatch(1);

        CountDownLatch releaseFirstTransaction =
                new CountDownLatch(1);

        AtomicReference<Integer> blockingPid =
                new AtomicReference<>();

        TransactionTemplate firstTransaction =
                new TransactionTemplate(transactionManager);

        firstTransaction.setTimeout(45);

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

        Future<?> firstOperation = null;

        Future<T> secondOperation = null;

        try {

            // =================================================
            // TRANSAÇÃO A
            // Executar o cancelamento sem confirmar a transação.
            // =================================================

            firstOperation = executor.submit(() -> {

                firstTransaction.executeWithoutResult(transaction -> {

                    int pid = PostgresConcurrencyTestSupport
                            .currentBackendPid(jdbc);

                    blockingPid.set(pid);

                    firstCancellation.run();

                    assertThat(persistedBooking(booking).status())
                            .isEqualTo(BookingStatus.CANCELLED);

                    assertThat(cancellationHistory(booking))
                            .hasSize(1);

                    firstCancellationExecuted.countDown();

                    PostgresConcurrencyTestSupport.awaitLatch(
                            releaseFirstTransaction,
                            LOCK_RELEASE_TIMEOUT
                    );
                });
            });

            // A primeira operação já realizou o UPDATE,
            // mas ainda não executou COMMIT.

            PostgresConcurrencyTestSupport.awaitLatch(
                    firstCancellationExecuted,
                    LOCK_OBSERVATION_TIMEOUT
            );

            assertThat(blockingPid.get())
                    .isNotNull()
                    .isPositive();

            assertThat(firstOperation.isDone())
                    .isFalse();

            // =================================================
            // TRANSAÇÃO B
            // Executar o cancelamento concorrente.
            // =================================================

            secondOperation = executor.submit(
                    concurrentCancellation
            );

            PostgresConcurrencyTestSupport.awaitBlockedSessions(
                    jdbc,
                    blockingPid.get(),
                    1,
                    LOCK_OBSERVATION_TIMEOUT
            );

            assertThat(secondOperation.isDone())
                    .as("A segunda operação deve aguardar o bloqueio")
                    .isFalse();

            assertThat(
                    PostgresConcurrencyTestSupport.blockedSessionCount(
                            jdbc,
                            blockingPid.get()
                    )
            ).isGreaterThanOrEqualTo(1);

            // =================================================
            // LIBERAR A PRIMEIRA TRANSAÇÃO
            // =================================================

            releaseFirstTransaction.countDown();

            firstOperation.get(
                    CONCURRENT_RESULT_TIMEOUT.toSeconds(),
                    TimeUnit.SECONDS
            );

            // A segunda operação deve reavaliar o estado
            // confirmado pela primeira transação.

            return secondOperation.get(
                    CONCURRENT_RESULT_TIMEOUT.toSeconds(),
                    TimeUnit.SECONDS
            );

        } finally {

            // Garantir que nenhuma thread permaneça aguardando
            // indefinidamente caso alguma verificação falhe.

            releaseFirstTransaction.countDown();

            executor.shutdown();

            try {

                if (!executor.awaitTermination(
                        CONCURRENT_RESULT_TIMEOUT.toSeconds(),
                        TimeUnit.SECONDS
                )) {

                    if (firstOperation != null) {
                        firstOperation.cancel(true);
                    }

                    if (secondOperation != null) {
                        secondOperation.cancel(true);
                    }

                    executor.shutdownNow();

                    if (!executor.awaitTermination(
                            10,
                            TimeUnit.SECONDS
                    )) {

                        throw new AssertionError(
                                "As operações concorrentes nao finalizaram"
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

    private BookingStatusHistory assertConcurrentCancellationIntegrity(
            Booking before,
            List<BookingStatusHistory> historyBefore,
            BookingActorType expectedActorType,
            UUID expectedUserId,
            UUID expectedCustomerId,
            String expectedReason,
            Instant lowerBound,
            Instant upperBound
    ) {

        return assertConcurrentCancellationIntegrity(
                booking,
                before,
                historyBefore,
                expectedActorType,
                expectedUserId,
                expectedCustomerId,
                expectedReason,
                lowerBound,
                upperBound
        );
    }

    private BookingStatusHistory assertConcurrentCancellationIntegrity(
            PublicBookingFixture target,
            Booking before,
            List<BookingStatusHistory> historyBefore,
            BookingActorType expectedActorType,
            UUID expectedUserId,
            UUID expectedCustomerId,
            String expectedReason,
            Instant lowerBound,
            Instant upperBound
    ) {

        Booking after =
                persistedBooking(target);

        assertThat(after.status())
                .isEqualTo(BookingStatus.CANCELLED);

        assertThat(after)
                .usingRecursiveComparison()
                .ignoringFields(
                        "status",
                        "updatedAt"
                )
                .isEqualTo(before);

        assertThat(after.updatedAt())
                .isBetween(
                        lowerBound,
                        upperBound
                );

        assertThat(after.updatedAt().getNano() % 1000)
                .isZero();

        assertThat(after.updatedAt())
                .isBefore(after.start());

        assertThat(after.scheduleRevision())
                .isEqualTo(before.scheduleRevision());

        List<BookingStatusHistory> historyAfter =
                persistedHistory(target);

        assertThat(historyAfter)
                .hasSize(historyBefore.size() + 1)
                .containsAll(historyBefore);

        List<BookingStatusHistory> cancellations =
                cancellationHistory(target);

        assertThat(cancellations)
                .hasSize(1);

        BookingStatusHistory cancellation =
                cancellations.getFirst();

        assertThat(cancellation.tenantId())
                .isEqualTo(before.tenantId());

        assertThat(cancellation.bookingId())
                .isEqualTo(before.id());

        assertThat(cancellation.previousStatus())
                .isEqualTo(before.status());

        assertThat(cancellation.newStatus())
                .isEqualTo(BookingStatus.CANCELLED);

        assertThat(cancellation.actorType())
                .isEqualTo(expectedActorType);

        assertThat(cancellation.changedBy())
                .isEqualTo(expectedUserId);

        assertThat(cancellation.actorCustomerId())
                .isEqualTo(expectedCustomerId);

        assertThat(cancellation.reason())
                .isEqualTo(expectedReason);

        assertThat(cancellation.changedAt())
                .isEqualTo(after.updatedAt());

        Integer overrideAuditCount = jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                        FROM booking_policy_override_audit
                        WHERE tenant_id = ?
                          AND booking_id = ?
                          AND operation = 'CANCEL'
                        """,
                Integer.class,
                before.tenantId(),
                before.id()
        );

        assertThat(overrideAuditCount)
                .isZero();

        return cancellation;
    }

    private <T> T executeAfterFirstTransition(
            Runnable firstTransition,
            BookingStatus expectedFirstStatus,
            Callable<T> concurrentTransition
    ) throws Exception {

        return executeAfterFirstTransition(
                firstTransition,
                expectedFirstStatus,
                concurrentTransition,
                LOCK_OBSERVATION_TIMEOUT
        );
    }

    private <T> T executeAfterFirstTransition(
            Runnable firstTransition,
            BookingStatus expectedFirstStatus,
            Callable<T> concurrentTransition,
            Duration blockObservationTimeout
    ) throws Exception {

        CountDownLatch firstTransitionExecuted =
                new CountDownLatch(1);

        CountDownLatch releaseFirstTransaction =
                new CountDownLatch(1);

        AtomicReference<Integer> blockingPid =
                new AtomicReference<>();

        TransactionTemplate firstTransaction =
                new TransactionTemplate(transactionManager);

        firstTransaction.setTimeout(45);

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

        Future<?> firstOperation = null;

        Future<T> secondOperation = null;

        try {

            firstOperation = executor.submit(() -> {

                firstTransaction.executeWithoutResult(
                        transaction -> {

                            int pid =
                                    PostgresConcurrencyTestSupport
                                            .currentBackendPid(jdbc);

                            blockingPid.set(pid);

                            List<BookingStatusHistory> historyBefore =
                                    persistedHistory(booking);

                            firstTransition.run();

                            Booking persisted =
                                    persistedBooking(booking);

                            assertThat(persisted.status())
                                    .isEqualTo(expectedFirstStatus);

                            List<BookingStatusHistory> historyAfter =
                                    persistedHistory(booking);

                            assertThat(historyAfter)
                                    .hasSize(historyBefore.size() + 1)
                                    .containsAll(historyBefore);

                            List<BookingStatusHistory> newHistory =
                                    historyAfter.stream()
                                            .filter(history ->
                                                    !historyBefore.contains(
                                                            history
                                                    ))
                                            .toList();

                            assertThat(newHistory)
                                    .singleElement()
                                    .satisfies(history -> {

                                        assertThat(history.newStatus())
                                                .isEqualTo(
                                                        expectedFirstStatus
                                                );

                                        assertThat(history.changedAt())
                                                .isEqualTo(
                                                        persisted.updatedAt()
                                                );
                                    });

                            firstTransitionExecuted.countDown();

                            PostgresConcurrencyTestSupport.awaitLatch(
                                    releaseFirstTransaction,
                                    LOCK_RELEASE_TIMEOUT
                            );
                        }
                );
            });

            PostgresConcurrencyTestSupport.awaitLatch(
                    firstTransitionExecuted,
                    LOCK_OBSERVATION_TIMEOUT
            );

            assertThat(blockingPid.get())
                    .isNotNull()
                    .isPositive();

            assertThat(firstOperation.isDone())
                    .isFalse();

            secondOperation = executor.submit(
                    concurrentTransition
            );

            PostgresConcurrencyTestSupport.awaitBlockedSessions(
                    jdbc,
                    blockingPid.get(),
                    1,
                    blockObservationTimeout
            );

            assertThat(secondOperation.isDone())
                    .as("A segunda transicao deve aguardar o bloqueio")
                    .isFalse();

            assertThat(
                    PostgresConcurrencyTestSupport
                            .blockedSessionCount(
                                    jdbc,
                                    blockingPid.get()
                            )
            ).isGreaterThanOrEqualTo(1);

            releaseFirstTransaction.countDown();

            firstOperation.get(
                    CONCURRENT_RESULT_TIMEOUT.toSeconds(),
                    TimeUnit.SECONDS
            );

            return secondOperation.get(
                    CONCURRENT_RESULT_TIMEOUT.toSeconds(),
                    TimeUnit.SECONDS
            );

        } finally {

            releaseFirstTransaction.countDown();

            executor.shutdown();

            try {

                if (!executor.awaitTermination(
                        CONCURRENT_RESULT_TIMEOUT.toSeconds(),
                        TimeUnit.SECONDS
                )) {

                    if (firstOperation != null) {
                        firstOperation.cancel(true);
                    }

                    if (secondOperation != null) {
                        secondOperation.cancel(true);
                    }

                    executor.shutdownNow();

                    if (!executor.awaitTermination(
                            10,
                            TimeUnit.SECONDS
                    )) {

                        throw new AssertionError(
                                "As transicoes concorrentes nao finalizaram"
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

    private void assertConfirmationThenCancellationIntegrity(
            Booking before,
            Booking confirmed,
            List<BookingStatusHistory> historyBefore,
            UUID confirmationAdministrator,
            BookingActorType cancellationActorType,
            UUID cancellationAdministrator,
            UUID cancellationCustomer,
            String cancellationReason,
            Instant lowerBound,
            Instant upperBound
    ) {

        assertThat(before.status())
                .isEqualTo(BookingStatus.PENDING_CONFIRMATION);

        assertThat(confirmed)
                .isNotNull();

        assertThat(confirmed.status())
                .isEqualTo(BookingStatus.CONFIRMED);

        assertThat(confirmed)
                .usingRecursiveComparison()
                .ignoringFields(
                        "status",
                        "updatedAt"
                )
                .isEqualTo(before);

        Booking after =
                persistedBooking(booking);

        assertThat(after.status())
                .isEqualTo(BookingStatus.CANCELLED);

        assertThat(after)
                .usingRecursiveComparison()
                .ignoringFields(
                        "status",
                        "updatedAt"
                )
                .isEqualTo(before);

        List<BookingStatusHistory> historyAfter =
                persistedHistory(booking);

        assertThat(historyAfter)
                .hasSize(historyBefore.size() + 2)
                .containsAll(historyBefore);

        List<BookingStatusHistory> newHistory =
                historyAfter.stream()
                        .filter(history ->
                                !historyBefore.contains(history))
                        .toList();

        assertThat(newHistory)
                .hasSize(2);

        List<BookingStatusHistory> confirmations =
                newHistory.stream()
                        .filter(history ->
                                history.newStatus()
                                        == BookingStatus.CONFIRMED)
                        .toList();

        List<BookingStatusHistory> cancellations =
                newHistory.stream()
                        .filter(history ->
                                history.newStatus()
                                        == BookingStatus.CANCELLED)
                        .toList();

        assertThat(confirmations)
                .hasSize(1);

        assertThat(cancellations)
                .hasSize(1);

        BookingStatusHistory confirmation =
                confirmations.getFirst();

        BookingStatusHistory cancellation =
                cancellations.getFirst();

        // IDENTIDADE E ISOLAMENTO

        assertThat(confirmation.tenantId())
                .isEqualTo(before.tenantId());

        assertThat(confirmation.bookingId())
                .isEqualTo(before.id());

        assertThat(cancellation.tenantId())
                .isEqualTo(before.tenantId());

        assertThat(cancellation.bookingId())
                .isEqualTo(before.id());

        // TRANSIÇÃO DE CONFIRMAÇÃO

        assertThat(confirmation.previousStatus())
                .isEqualTo(BookingStatus.PENDING_CONFIRMATION);

        assertThat(confirmation.newStatus())
                .isEqualTo(BookingStatus.CONFIRMED);

        assertThat(confirmation.actorType())
                .isEqualTo(BookingActorType.ADMIN_USER);

        assertThat(confirmation.changedBy())
                .isEqualTo(confirmationAdministrator);

        assertThat(confirmation.actorCustomerId())
                .isNull();

        assertThat(confirmation.reason())
                .isNull();

        // TRANSIÇÃO DE CANCELAMENTO

        assertThat(cancellation.previousStatus())
                .isEqualTo(BookingStatus.CONFIRMED);

        assertThat(cancellation.newStatus())
                .isEqualTo(BookingStatus.CANCELLED);

        assertThat(cancellation.actorType())
                .isEqualTo(cancellationActorType);

        assertThat(cancellation.changedBy())
                .isEqualTo(cancellationAdministrator);

        assertThat(cancellation.actorCustomerId())
                .isEqualTo(cancellationCustomer);

        assertThat(cancellation.reason())
                .isEqualTo(cancellationReason);

        // CONSISTÊNCIA TEMPORAL

        assertThat(confirmation.changedAt())
                .isEqualTo(confirmed.updatedAt())
                .isBetween(lowerBound, upperBound)
                .isBefore(before.expiresAt())
                .isBefore(before.start());

        assertThat(cancellation.changedAt())
                .isEqualTo(after.updatedAt())
                .isBetween(lowerBound, upperBound)
                .isAfterOrEqualTo(confirmation.changedAt())
                .isBefore(before.start());

        assertThat(confirmation.changedAt().getNano() % 1000)
                .isZero();

        assertThat(cancellation.changedAt().getNano() % 1000)
                .isZero();

        // NENHUMA ALTERAÇÃO DE AGENDA

        assertThat(after.scheduleRevision())
                .isEqualTo(before.scheduleRevision());

        assertThat(cancellationHistory(booking))
                .hasSize(1);
    }

    private void assertScheduleReleasedAfterConcurrentCancellation(
            Booking before
    ) {

        Integer occupiedCount = jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                        FROM appointments
                        WHERE tenant_id = ?
                          AND professional_id = ?
                          AND occupied_start_at < ?
                          AND occupied_end_at > ?
                          AND status IN (
                              'PENDING_CONFIRMATION',
                              'CONFIRMED',
                              'COMPLETED'
                          )
                        """,
                Integer.class,
                before.tenantId(),
                before.professionalId(),
                Timestamp.from(before.occupiedEnd()),
                Timestamp.from(before.occupiedStart())
        );

        assertThat(occupiedCount)
                .as("O cancelamento deve liberar a ocupacao fisica")
                .isZero();
    }

    private int expireOverlappingBooking(
            Booking target
    ) {

        return expireProfessionalPendingBookingsUseCase.execute(
                target.tenantId(),
                target.professionalId(),
                target.occupiedStart(),
                target.occupiedEnd()
        );
    }

    private int expireOverlappingBookingInTransaction(
            Booking target
    ) {

        TransactionTemplate transaction =
                new TransactionTemplate(transactionManager);

        transaction.setTimeout(35);

        Integer expiredCount =
                transaction.execute(
                        status -> expireOverlappingBooking(target)
                );

        assertThat(expiredCount)
                .isNotNull();

        return expiredCount;
    }

    private void assertConcurrentExpirationIntegrity(
            Booking before,
            List<BookingStatusHistory> historyBefore,
            Instant lowerBound,
            Instant upperBound
    ) {

        Booking after =
                persistedBooking(booking);

        assertThat(before.status())
                .isEqualTo(
                        BookingStatus.PENDING_CONFIRMATION
                );

        assertThat(after.status())
                .isEqualTo(BookingStatus.EXPIRED);

        assertThat(after)
                .usingRecursiveComparison()
                .ignoringFields(
                        "status",
                        "updatedAt"
                )
                .isEqualTo(before);

        assertThat(after.scheduleRevision())
                .isEqualTo(before.scheduleRevision());

        assertThat(after.updatedAt())
                .isBetween(
                        lowerBound,
                        upperBound
                );

        assertThat(after.updatedAt())
                .isAfterOrEqualTo(
                        before.expiresAt()
                );

        assertThat(
                after.updatedAt().getNano() % 1000
        ).isZero();

        List<BookingStatusHistory> historyAfter =
                persistedHistory(booking);

        assertThat(historyAfter)
                .hasSize(historyBefore.size() + 1)
                .containsAll(historyBefore);

        List<BookingStatusHistory> newHistory =
                historyAfter.stream()
                        .filter(history ->
                                !historyBefore.contains(history))
                        .toList();

        assertThat(newHistory)
                .singleElement()
                .satisfies(history -> {

                    assertThat(history.tenantId())
                            .isEqualTo(before.tenantId());

                    assertThat(history.bookingId())
                            .isEqualTo(before.id());

                    assertThat(history.previousStatus())
                            .isEqualTo(
                                    BookingStatus.PENDING_CONFIRMATION
                            );

                    assertThat(history.newStatus())
                            .isEqualTo(
                                    BookingStatus.EXPIRED
                            );

                    assertThat(history.actorType())
                            .isEqualTo(
                                    BookingActorType.SYSTEM
                            );

                    assertThat(history.changedBy())
                            .isNull();

                    assertThat(history.actorCustomerId())
                            .isNull();

                    assertThat(history.reason())
                            .isEqualTo(
                                    "Prazo de confirmação expirado automaticamente."
                            );

                    assertThat(history.changedAt())
                            .isEqualTo(after.updatedAt());
                });

        assertThat(historyAfter.stream()
                .filter(history ->
                        history.newStatus()
                                == BookingStatus.EXPIRED)
                .count()
        ).isEqualTo(1L);

        assertThat(historyAfter.stream()
                .filter(history ->
                        history.newStatus()
                                == BookingStatus.CANCELLED)
                .count()
        ).isZero();
    }

    private void assertGlobalExpirationDuringCancellation(
            boolean publicCancellation,
            boolean rollbackCancellation
    ) throws Exception {

        UUID administratorId = publicCancellation
                ? null
                : createCancellationAdministrator();

        String token = publicCancellation
                ? issueValidToken(booking)
                : null;

        String reason = publicCancellation
                ? "Cancelamento concorrente com expiracao global"
                : null;

        // Agendamento adicional para demonstrar que o worker
        // continua processando outros registros elegiveis.

        var independentFixture = createFixture();

        PublicBookingFixture independentBooking =
                createPublicBooking(independentFixture);

        Instant deadline =
                newLockBoundaryDeadline();

        setPendingExpiration(deadline);

        // O segundo agendamento pertence a outro tenant
        // e já esta elegivel para expiracao.

        int updated = jdbc.update(
                """
                        UPDATE appointments
                        SET status = 'PENDING_CONFIRMATION',
                            expires_at = ?,
                            updated_at = clock_timestamp()
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                Timestamp.from(
                        databaseNow()
                                .minusSeconds(1)
                                .truncatedTo(ChronoUnit.MICROS)
                ),
                independentBooking.tenantId(),
                independentBooking.bookingId()
        );

        assertThat(updated)
                .isEqualTo(1);

        Booking before =
                persistedBooking(booking);

        Booking independentBefore =
                persistedBooking(independentBooking);

        List<BookingStatusHistory> historyBefore =
                persistedHistory(booking);

        List<BookingStatusHistory> independentHistoryBefore =
                persistedHistory(independentBooking);

        assertThat(before.status())
                .isEqualTo(
                        BookingStatus.PENDING_CONFIRMATION
                );

        assertThat(independentBefore.status())
                .isEqualTo(
                        BookingStatus.PENDING_CONFIRMATION
                );

        assertThat(independentBefore.tenantId())
                .isNotEqualTo(before.tenantId());

        int quotaBefore =
                cancellationQuotaConsumption();

        Instant lowerBound =
                databaseNow();

        AtomicReference<Booking> cancelledBooking =
                new AtomicReference<>();

        Runnable cancellation = () -> {

            if (publicCancellation) {

                var result =
                        cancelPublicBookingUseCase.execute(
                                booking.slug(),
                                booking.bookingId(),
                                token,
                                reason
                        );

                assertThat(result.status())
                        .isEqualTo(
                                BookingStatus.CANCELLED
                        );

            } else {

                Booking result =
                        cancelBookingUseCase.execute(
                                booking.tenantId(),
                                booking.bookingId(),
                                administratorId
                        );

                assertThat(result.status())
                        .isEqualTo(
                                BookingStatus.CANCELLED
                        );
            }

            Booking cancelled =
                    persistedBooking(booking);

            assertThat(cancelled.status())
                    .isEqualTo(
                            BookingStatus.CANCELLED
                    );

            assertThat(cancelled.updatedAt())
                    .isBefore(deadline);

            cancelledBooking.set(cancelled);
        };

        executeGlobalExpirationWhileCancellationIsOpen(
                cancellation,
                before,
                historyBefore,
                independentBooking,
                deadline,
                rollbackCancellation
        );

        Instant cancellationFinishedAt =
                databaseNow();

        assertThat(cancelledBooking.get())
                .isNotNull();

        // O agendamento independente precisa de ter sido
        // expirado mesmo com a primeira transacao aberta.

        Booking independentAfter =
                persistedBooking(independentBooking);

        assertThat(independentAfter.status())
                .isEqualTo(BookingStatus.EXPIRED);

        assertThat(independentAfter)
                .usingRecursiveComparison()
                .ignoringFields(
                        "status",
                        "updatedAt"
                )
                .isEqualTo(independentBefore);

        List<BookingStatusHistory> independentHistoryAfter =
                persistedHistory(independentBooking);

        assertThat(independentHistoryAfter)
                .hasSize(
                        independentHistoryBefore.size() + 1
                )
                .containsAll(independentHistoryBefore);

        assertThat(
                independentHistoryAfter.stream()
                        .filter(history ->
                                !independentHistoryBefore.contains(
                                        history
                                ))
                        .toList()
        ).singleElement()
                .satisfies(history -> {

                    assertThat(history.previousStatus())
                            .isEqualTo(
                                    BookingStatus.PENDING_CONFIRMATION
                            );

                    assertThat(history.newStatus())
                            .isEqualTo(
                                    BookingStatus.EXPIRED
                            );

                    assertThat(history.actorType())
                            .isEqualTo(
                                    BookingActorType.SYSTEM
                            );

                    assertThat(history.changedBy())
                            .isNull();

                    assertThat(history.actorCustomerId())
                            .isNull();

                    assertThat(history.tenantId())
                            .isEqualTo(
                                    independentBefore.tenantId()
                            );

                    assertThat(history.bookingId())
                            .isEqualTo(
                                    independentBefore.id()
                            );

                    assertThat(history.changedAt())
                            .isEqualTo(
                                    independentAfter.updatedAt()
                            );

                    assertThat(history.changedAt())
                            .isAfterOrEqualTo(
                                    independentBefore.expiresAt()
                            );
                });

        if (rollbackCancellation) {

            // O rollback precisa de restaurar integralmente
            // o estado anterior ao cancelamento.

            assertThat(persistedBooking(booking))
                    .isEqualTo(before);

            assertThat(persistedHistory(booking))
                    .containsExactlyElementsOf(
                            historyBefore
                    );

            assertThat(cancellationHistory(booking))
                    .isEmpty();

            assertThat(databaseNow())
                    .isAfterOrEqualTo(deadline);

            // Uma nova execucao precisa de recuperar o registro
            // que havia sido ignorado pelo SKIP LOCKED.

            Instant expirationLowerBound =
                    databaseNow();

            expirePendingBookingsUseCase.execute(500);

            Instant expirationUpperBound =
                    databaseNow();

            assertConcurrentExpirationIntegrity(
                    before,
                    historyBefore,
                    expirationLowerBound,
                    expirationUpperBound
            );

        } else {

            // O cancelamento confirmado não pode ser
            // sobrescrito pela proxima execucao do worker.

            assertConcurrentCancellationIntegrity(
                    before,
                    historyBefore,
                    publicCancellation
                            ? BookingActorType.PUBLIC_CUSTOMER
                            : BookingActorType.ADMIN_USER,
                    administratorId,
                    publicCancellation
                            ? before.customerId()
                            : null,
                    reason,
                    lowerBound,
                    cancellationFinishedAt
            );

            Booking committedCancellation =
                    persistedBooking(booking);

            List<BookingStatusHistory> committedHistory =
                    persistedHistory(booking);

            assertThat(committedCancellation)
                    .isEqualTo(cancelledBooking.get());

            expirePendingBookingsUseCase.execute(500);

            assertThat(persistedBooking(booking))
                    .isEqualTo(committedCancellation);

            assertThat(persistedHistory(booking))
                    .containsExactlyElementsOf(
                            committedHistory
                    );
        }

        // Uma nova execucao não pode duplicar historicos.

        Booking finalBooking =
                persistedBooking(booking);

        List<BookingStatusHistory> finalHistory =
                persistedHistory(booking);

        expirePendingBookingsUseCase.execute(500);

        assertThat(persistedBooking(booking))
                .isEqualTo(finalBooking);

        assertThat(persistedHistory(booking))
                .containsExactlyElementsOf(finalHistory);

        assertThat(persistedBooking(independentBooking))
                .isEqualTo(independentAfter);

        assertThat(persistedHistory(independentBooking))
                .containsExactlyElementsOf(
                        independentHistoryAfter
                );

        // A quota publica deve sobreviver inclusive
        // ao rollback da transacao de cancelamento.

        assertThat(cancellationQuotaConsumption())
                .isEqualTo(
                        quotaBefore +
                                (publicCancellation ? 1 : 0)
                );

        assertScheduleReleasedAfterConcurrentCancellation(
                before
        );

        assertScheduleReleasedAfterConcurrentCancellation(
                independentBefore
        );
    }

    private void executeGlobalExpirationWhileCancellationIsOpen(
            Runnable cancellation,
            Booking before,
            List<BookingStatusHistory> historyBefore,
            PublicBookingFixture independentBooking,
            Instant deadline,
            boolean rollbackCancellation
    ) throws Exception {

        CountDownLatch cancellationExecuted =
                new CountDownLatch(1);

        CountDownLatch releaseCancellation =
                new CountDownLatch(1);

        AtomicReference<Integer> cancellationPid =
                new AtomicReference<>();

        TransactionTemplate cancellationTransaction =
                new TransactionTemplate(transactionManager);

        cancellationTransaction.setTimeout(45);

        TransactionTemplate expirationTransaction =
                new TransactionTemplate(transactionManager);

        expirationTransaction.setTimeout(10);

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

        Future<?> cancellationOperation = null;

        Future<Integer> expirationOperation = null;

        try {

            // TRANSACAO A - CANCELAMENTO

            cancellationOperation =
                    executor.submit(() -> {

                        cancellationTransaction
                                .executeWithoutResult(transaction -> {

                                    cancellationPid.set(
                                            PostgresConcurrencyTestSupport
                                                    .currentBackendPid(jdbc)
                                    );

                                    cancellation.run();

                                    Booking cancelled =
                                            persistedBooking(booking);

                                    assertThat(cancelled.status())
                                            .isEqualTo(
                                                    BookingStatus.CANCELLED
                                            );

                                    assertThat(cancelled.updatedAt())
                                            .isBefore(deadline);

                                    assertThat(cancellationHistory(booking))
                                            .hasSize(1);

                                    cancellationExecuted.countDown();

                                    // Mantem a transacao aberta até
                                    // a expiracao global finalizar.

                                    PostgresConcurrencyTestSupport
                                            .awaitLatch(
                                                    releaseCancellation,
                                                    LOCK_RELEASE_TIMEOUT
                                            );

                                    if (rollbackCancellation) {

                                        transaction.setRollbackOnly();
                                    }
                                });
                    });

            PostgresConcurrencyTestSupport.awaitLatch(
                    cancellationExecuted,
                    LOCK_OBSERVATION_TIMEOUT
            );

            assertThat(cancellationPid.get())
                    .isNotNull()
                    .isPositive();

            assertThat(cancellationOperation.isDone())
                    .isFalse();

            // Aguarda o vencimento utilizando o relogio
            // real do PostgreSQL.

            awaitSqlBoundary(deadline);

            assertThat(databaseNow())
                    .isAfterOrEqualTo(deadline);

            // Outra conexao ainda deve enxergar
            // o estado anterior ao cancelamento.

            assertThat(persistedBooking(booking))
                    .isEqualTo(before);

            assertThat(persistedHistory(booking))
                    .containsExactlyElementsOf(historyBefore);

            // TRANSACAO B - EXPIRACAO GLOBAL

            expirationOperation =
                    executor.submit(() -> {

                        Integer expiredCount =
                                expirationTransaction.execute(
                                        transaction -> {

                                            // Evita que uma regressao no
                                            // SKIP LOCKED provoque espera longa.

                                            jdbc.execute(
                                                    """
                                                            SET LOCAL lock_timeout = '3s'
                                                            """
                                            );

                                            jdbc.execute(
                                                    """
                                                            SET LOCAL statement_timeout = '8s'
                                                            """
                                            );

                                            return expirePendingBookingsUseCase
                                                    .execute(500);
                                        }
                                );

                        assertThat(expiredCount)
                                .isNotNull();

                        return expiredCount;
                    });

            // A expiracao deve terminar ANTES da liberacao
            // da transacao de cancelamento.

            Integer expiredCount =
                    expirationOperation.get(
                            12,
                            TimeUnit.SECONDS
                    );

            assertThat(expiredCount)
                    .as(
                            "O worker deve expirar pelo menos "
                                    + "o agendamento independente"
                    )
                    .isGreaterThanOrEqualTo(1);

            assertThat(cancellationOperation.isDone())
                    .as(
                            "O cancelamento ainda deve manter "
                                    + "sua transacao aberta"
                    )
                    .isFalse();

            assertThat(releaseCancellation.getCount())
                    .isEqualTo(1L);

            // Confirma que o agendamento bloqueado
            // não foi modificado pela expiracao.

            assertThat(persistedBooking(booking))
                    .isEqualTo(before);

            assertThat(persistedHistory(booking))
                    .containsExactlyElementsOf(historyBefore);

            // Confirma que outro registro foi processado.

            assertThat(
                    persistedBooking(independentBooking)
                            .status()
            ).isEqualTo(BookingStatus.EXPIRED);

            assertThat(
                    PostgresConcurrencyTestSupport
                            .blockedSessionCount(
                                    jdbc,
                                    cancellationPid.get()
                            )
            ).isZero();

            // Somente agora o cancelamento pode
            // realizar commit ou rollback.

            releaseCancellation.countDown();

            cancellationOperation.get(
                    CONCURRENT_RESULT_TIMEOUT.toSeconds(),
                    TimeUnit.SECONDS
            );

        } finally {

            releaseCancellation.countDown();

            executor.shutdown();

            try {

                if (!executor.awaitTermination(
                        CONCURRENT_RESULT_TIMEOUT.toSeconds(),
                        TimeUnit.SECONDS
                )) {

                    if (cancellationOperation != null) {

                        cancellationOperation.cancel(true);
                    }

                    if (expirationOperation != null) {

                        expirationOperation.cancel(true);
                    }

                    executor.shutdownNow();

                    if (!executor.awaitTermination(
                            10,
                            TimeUnit.SECONDS
                    )) {

                        throw new AssertionError(
                                "As operações concorrentes "
                                        + "nao finalizaram"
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

    private <T> T executeOrderedCredentialCancellationRace(
            Runnable firstMutation,
            boolean rollbackFirstMutation,
            Callable<T> concurrentMutation
    ) throws Exception {

        CompletableFuture<Integer> firstMutationExecuted =
                new CompletableFuture<>();

        CountDownLatch releaseFirstTransaction =
                new CountDownLatch(1);

        TransactionTemplate firstTransaction =
                new TransactionTemplate(transactionManager);

        firstTransaction.setTimeout(45);

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

        Future<?> firstOperation = null;

        Future<T> secondOperation = null;

        try {

            // =============================================
            // TRANSACAO A
            // =============================================

            firstOperation = executor.submit(() -> {

                try {

                    firstTransaction.executeWithoutResult(
                            transaction -> {

                                int pid =
                                        PostgresConcurrencyTestSupport
                                                .currentBackendPid(jdbc);

                                firstMutation.run();

                                firstMutationExecuted.complete(pid);

                                PostgresConcurrencyTestSupport.awaitLatch(
                                        releaseFirstTransaction,
                                        LOCK_RELEASE_TIMEOUT
                                );

                                if (rollbackFirstMutation) {

                                    transaction.setRollbackOnly();
                                }
                            }
                    );

                } catch (RuntimeException | Error exception) {

                    firstMutationExecuted.completeExceptionally(
                            exception
                    );

                    throw exception;
                }
            });

            int blockingPid =
                    firstMutationExecuted.get(
                            LOCK_OBSERVATION_TIMEOUT.toSeconds(),
                            TimeUnit.SECONDS
                    );

            assertThat(blockingPid)
                    .isPositive();

            assertThat(firstOperation.isDone())
                    .isFalse();

            // =============================================
            // TRANSACAO B
            // =============================================

            secondOperation =
                    executor.submit(concurrentMutation);

            PostgresConcurrencyTestSupport.awaitBlockedSessions(
                    jdbc,
                    blockingPid,
                    1,
                    LOCK_OBSERVATION_TIMEOUT
            );

            assertThat(firstOperation.isDone())
                    .as("A primeira transacao deve permanecer aberta")
                    .isFalse();

            assertThat(secondOperation.isDone())
                    .as("A segunda operacao deve aguardar o bloqueio")
                    .isFalse();

            assertThat(
                    PostgresConcurrencyTestSupport
                            .blockedSessionCount(
                                    jdbc,
                                    blockingPid
                            )
            ).isGreaterThanOrEqualTo(1);

            // =============================================
            // LIBERACAO CONTROLADA
            // =============================================

            releaseFirstTransaction.countDown();

            firstOperation.get(
                    CONCURRENT_RESULT_TIMEOUT.toSeconds(),
                    TimeUnit.SECONDS
            );

            return secondOperation.get(
                    CONCURRENT_RESULT_TIMEOUT.toSeconds(),
                    TimeUnit.SECONDS
            );

        } finally {

            releaseFirstTransaction.countDown();

            executor.shutdown();

            try {

                if (!executor.awaitTermination(
                        CONCURRENT_RESULT_TIMEOUT.toSeconds(),
                        TimeUnit.SECONDS
                )) {

                    if (firstOperation != null) {

                        firstOperation.cancel(true);
                    }

                    if (secondOperation != null) {

                        secondOperation.cancel(true);
                    }

                    executor.shutdownNow();

                    if (!executor.awaitTermination(
                            10,
                            TimeUnit.SECONDS
                    )) {

                        throw new AssertionError(
                                "As operacoes concorrentes nao finalizaram."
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

    private PublicBookingAccessToken persistedCancellationCredential(
            String rawToken
    ) {

        return persistedCancellationCredential(
                booking,
                rawToken
        );
    }

    private PublicBookingAccessToken persistedCancellationCredential(
            PublicBookingFixture target,
            String rawToken
    ) {

        PublicBookingAccessToken credential =
                transactions.execute(
                        transaction -> tokens.find(
                                target.tenantId(),
                                target.bookingId(),
                                crypto.hashToken(rawToken)
                        ).orElseThrow()
                );

        assertThat(credential)
                .isNotNull();

        return credential;
    }

    private Instant revokeCancellationCredential(
            PublicBookingAccessToken credential
    ) {

        PublicBookingAccessToken lockedCredential =
                tokens.findForUpdate(
                        credential.tenantId(),
                        credential.bookingId(),
                        credential.tokenHash()
                ).orElseThrow();

        assertThat(lockedCredential.id())
                .isEqualTo(credential.id());

        assertThat(lockedCredential.revokedAt())
                .isNull();

        Instant revokedAt =
                databaseNow();

        assertThat(
                lockedCredential.isActiveAt(revokedAt)
        ).isTrue();

        boolean revoked =
                tokens.revoke(
                        lockedCredential.tenantId(),
                        lockedCredential.bookingId(),
                        lockedCredential.id(),
                        revokedAt
                );

        assertThat(revoked)
                .isTrue();

        PublicBookingAccessToken persisted =
                tokens.find(
                        credential.tenantId(),
                        credential.bookingId(),
                        credential.tokenHash()
                ).orElseThrow();

        assertThat(persisted.revokedAt())
                .isEqualTo(revokedAt);

        return revokedAt;
    }

    private Instant revokeCredentialInIndependentTransaction(
            PublicBookingAccessToken credential
    ) {

        TransactionTemplate transaction =
                new TransactionTemplate(transactionManager);

        transaction.setTimeout(35);

        Instant revokedAt =
                transaction.execute(
                        status -> revokeCancellationCredential(
                                credential
                        )
                );

        assertThat(revokedAt)
                .isNotNull();

        return revokedAt;
    }

    private void executePublicCancellationInsideCredentialRace(
            String rawToken,
            String reason
    ) {

        CancelPublicBookingUseCase.Result result =
                cancelPublicBookingUseCase.execute(
                        booking.slug(),
                        booking.bookingId(),
                        rawToken,
                        reason
                );

        assertThat(result.bookingId())
                .isEqualTo(booking.bookingId());

        assertThat(result.status())
                .isEqualTo(BookingStatus.CANCELLED);

        assertThat(
                persistedBooking(booking).status()
        ).isEqualTo(BookingStatus.CANCELLED);
    }

    private void assertCancellationCredentialRevoked(
            PublicBookingAccessToken before,
            String rawToken,
            Instant expectedRevokedAt
    ) {

        assertThat(expectedRevokedAt)
                .isNotNull();

        PublicBookingAccessToken after =
                persistedCancellationCredential(rawToken);

        assertThat(after)
                .usingRecursiveComparison()
                .ignoringFields("revokedAt")
                .isEqualTo(before);

        assertThat(after.revokedAt())
                .isEqualTo(expectedRevokedAt);

        assertThat(after.revokedAt())
                .isAfterOrEqualTo(after.createdAt());

        assertThat(after.revokedAt())
                .isBeforeOrEqualTo(databaseNow());

        assertThat(after.revokedAt().getNano() % 1000)
                .isZero();

        assertThat(
                after.isActiveAt(databaseNow())
        ).isFalse();
    }

    private void assertPhysicalOccupancyPreservedAfterCredentialRace(
            Booking before
    ) {

        Integer occupiedCount =
                jdbc.queryForObject(
                        """
                                SELECT COUNT(*)
                                FROM appointments
                                WHERE tenant_id = ?
                                  AND professional_id = ?
                                  AND occupied_start_at < ?
                                  AND occupied_end_at > ?
                                  AND status IN (
                                      'PENDING_CONFIRMATION',
                                      'CONFIRMED',
                                      'COMPLETED'
                                  )
                                """,
                        Integer.class,
                        before.tenantId(),
                        before.professionalId(),
                        Timestamp.from(before.occupiedEnd()),
                        Timestamp.from(before.occupiedStart())
                );

        assertThat(occupiedCount)
                .as("A ocupacao fisica original deve ser preservada")
                .isEqualTo(1);

        assertThat(
                persistedBooking(booking)
        ).isEqualTo(before);
    }

    private int countUnrevokedCancellationCredentials() {

        Integer count =
                jdbc.queryForObject(
                        """
                                SELECT COUNT(*)
                                FROM public_booking_access_tokens
                                WHERE tenant_id = ?
                                  AND booking_id = ?
                                  AND revoked_at IS NULL
                                """,
                        Integer.class,
                        booking.tenantId(),
                        booking.bookingId()
                );

        assertThat(count)
                .isNotNull();

        return count;
    }

    private Instant revokeAllCancellationCredentials(
            int expectedCredentials
    ) {

        assertThat(expectedCredentials)
                .isGreaterThanOrEqualTo(2);

        Instant revokedAt =
                databaseNow();

        int revoked =
                tokens.revokeAll(
                        booking.tenantId(),
                        booking.bookingId(),
                        revokedAt
                );

        assertThat(revoked)
                .as("Todas as credenciais nao revogadas devem ser alteradas")
                .isEqualTo(expectedCredentials);

        assertThat(countUnrevokedCancellationCredentials())
                .isZero();

        Integer matchingTimestamp =
                jdbc.queryForObject(
                        """
                                SELECT COUNT(*)
                                FROM public_booking_access_tokens
                                WHERE tenant_id = ?
                                  AND booking_id = ?
                                  AND revoked_at = ?
                                """,
                        Integer.class,
                        booking.tenantId(),
                        booking.bookingId(),
                        Timestamp.from(revokedAt)
                );

        assertThat(matchingTimestamp)
                .isEqualTo(expectedCredentials);

        // A repeticao da revogacao coletiva nao deve
        // sobrescrever os timestamps anteriores.

        int repeated =
                tokens.revokeAll(
                        booking.tenantId(),
                        booking.bookingId(),
                        revokedAt.plusSeconds(1)
                );

        assertThat(repeated)
                .isZero();

        Integer preservedTimestamp =
                jdbc.queryForObject(
                        """
                                SELECT COUNT(*)
                                FROM public_booking_access_tokens
                                WHERE tenant_id = ?
                                  AND booking_id = ?
                                  AND revoked_at = ?
                                """,
                        Integer.class,
                        booking.tenantId(),
                        booking.bookingId(),
                        Timestamp.from(revokedAt)
                );

        assertThat(preservedTimestamp)
                .isEqualTo(expectedCredentials);

        return revokedAt;
    }

    private Instant revokeAllCredentialsInIndependentTransaction(
            int expectedCredentials
    ) {

        TransactionTemplate transaction =
                new TransactionTemplate(transactionManager);

        transaction.setTimeout(35);

        Instant revokedAt =
                transaction.execute(
                        status -> revokeAllCancellationCredentials(
                                expectedCredentials
                        )
                );

        assertThat(revokedAt)
                .isNotNull();

        return revokedAt;
    }

    private void assertIndependentCredentialRevocationAndCancellation(
            boolean rollbackRevocation
    ) throws Exception {

        setBookingStatus("CONFIRMED");

        String tokenA = issueValidToken(booking);
        String tokenB = issueValidToken(booking);

        PublicBookingAccessToken credentialA =
                persistedCancellationCredential(tokenA);

        PublicBookingAccessToken credentialB =
                persistedCancellationCredential(tokenB);

        assertThat(credentialA.id())
                .isNotEqualTo(credentialB.id());

        Booking before =
                persistedBooking(booking);

        List<BookingStatusHistory> historyBefore =
                persistedHistory(booking);

        int quotaBefore =
                cancellationQuotaConsumption();

        int credentialsBefore =
                countUnrevokedCancellationCredentials();

        AtomicReference<Instant> revokedAt =
                new AtomicReference<>();

        String reason =
                "Cancelamento com credencial independente";

        Instant lowerBound =
                databaseNow();

        ResultActions result =
                executeIndependentCredentialCancellationRace(
                        () -> {

                            revokedAt.set(
                                    revokeCancellationCredential(
                                            credentialA
                                    )
                            );

                            assertCancellationCredentialRevoked(
                                    credentialA,
                                    tokenA,
                                    revokedAt.get()
                            );

                            assertThat(
                                    persistedCancellationCredential(tokenB)
                            ).isEqualTo(credentialB);
                        },
                        rollbackRevocation,
                        () -> {

                            ResultActions response =
                                    cancel(
                                            booking,
                                            tokenB,
                                            reason
                                    );

                            assertCancelledResponse(
                                    response,
                                    booking
                            );

                            assertConcurrentCancellationIntegrity(
                                    before,
                                    historyBefore,
                                    BookingActorType.PUBLIC_CUSTOMER,
                                    null,
                                    before.customerId(),
                                    reason,
                                    lowerBound,
                                    databaseNow()
                            );

                            assertScheduleReleasedAfterConcurrentCancellation(
                                    before
                            );

                            return response;
                        }
                );

        assertCancelledResponse(
                result,
                booking
        );

        BookingStatusHistory cancellation =
                assertConcurrentCancellationIntegrity(
                        before,
                        historyBefore,
                        BookingActorType.PUBLIC_CUSTOMER,
                        null,
                        before.customerId(),
                        reason,
                        lowerBound,
                        databaseNow()
                );

        assertThat(
                persistedCancellationCredential(tokenB)
        ).isEqualTo(credentialB);

        assertThat(cancellationQuotaConsumption())
                .isEqualTo(quotaBefore + 1);

        assertScheduleReleasedAfterConcurrentCancellation(
                before
        );

        if (rollbackRevocation) {

            assertThat(
                    persistedCancellationCredential(tokenA)
            ).isEqualTo(credentialA);

            assertThat(countUnrevokedCancellationCredentials())
                    .isEqualTo(credentialsBefore);

            Booking cancelled =
                    persistedBooking(booking);

            assertCancelledResponse(
                    cancel(
                            booking,
                            tokenA,
                            "Cancelamento idempotente apos rollback"
                    ),
                    booking
            );

            assertThat(persistedBooking(booking))
                    .isEqualTo(cancelled);

            assertThat(cancellationQuotaConsumption())
                    .isEqualTo(quotaBefore + 2);

        } else {

            assertCancellationCredentialRevoked(
                    credentialA,
                    tokenA,
                    revokedAt.get()
            );

            assertThat(countUnrevokedCancellationCredentials())
                    .isEqualTo(credentialsBefore - 1);

            cancel(
                    booking,
                    tokenA,
                    "Tentativa com credencial revogada"
            ).andExpect(status().isUnauthorized());

            assertThat(cancellationQuotaConsumption())
                    .isEqualTo(quotaBefore + 1);
        }

        assertThat(cancellationHistory(booking))
                .containsExactly(cancellation);
    }

    private <T> T executeIndependentCredentialCancellationRace(
            Runnable firstMutation,
            boolean rollbackFirstMutation,
            Callable<T> independentMutation
    ) throws Exception {

        CompletableFuture<Integer> firstMutationExecuted =
                new CompletableFuture<>();

        CountDownLatch releaseFirstTransaction =
                new CountDownLatch(1);

        TransactionTemplate firstTransaction =
                new TransactionTemplate(transactionManager);

        firstTransaction.setTimeout(45);

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

        Future<?> firstOperation = null;

        Future<T> secondOperation = null;

        try {

            firstOperation = executor.submit(() -> {

                try {

                    firstTransaction.executeWithoutResult(
                            transaction -> {

                                int pid =
                                        PostgresConcurrencyTestSupport
                                                .currentBackendPid(jdbc);

                                firstMutation.run();

                                firstMutationExecuted.complete(pid);

                                PostgresConcurrencyTestSupport.awaitLatch(
                                        releaseFirstTransaction,
                                        LOCK_RELEASE_TIMEOUT
                                );

                                if (rollbackFirstMutation) {

                                    transaction.setRollbackOnly();
                                }
                            }
                    );

                } catch (RuntimeException | Error exception) {

                    firstMutationExecuted.completeExceptionally(
                            exception
                    );

                    throw exception;
                }
            });

            int blockingPid =
                    firstMutationExecuted.get(
                            LOCK_OBSERVATION_TIMEOUT.toSeconds(),
                            TimeUnit.SECONDS
                    );

            assertThat(blockingPid)
                    .isPositive();

            assertThat(firstOperation.isDone())
                    .isFalse();

            // A segunda operacao deve finalizar sem depender
            // da liberacao da primeira transacao.

            secondOperation =
                    executor.submit(independentMutation);

            T result;

            try {

                result = secondOperation.get(
                        15,
                        TimeUnit.SECONDS
                );

            } catch (TimeoutException exception) {

                int blockedSessions =
                        PostgresConcurrencyTestSupport
                                .blockedSessionCount(
                                        jdbc,
                                        blockingPid
                                );

                throw new AssertionError(
                        "A operacao independente nao finalizou. "
                                + "PID da primeira transacao: "
                                + blockingPid
                                + ". Sessoes bloqueadas: "
                                + blockedSessions,
                        exception
                );
            }

            assertThat(secondOperation.isDone())
                    .isTrue();

            assertThat(firstOperation.isDone())
                    .as("A primeira transacao deve continuar aberta")
                    .isFalse();

            assertThat(
                    PostgresConcurrencyTestSupport
                            .blockedSessionCount(
                                    jdbc,
                                    blockingPid
                            )
            ).isZero();

            // Somente depois da conclusao da segunda
            // operacao liberamos a primeira transacao.

            releaseFirstTransaction.countDown();

            firstOperation.get(
                    CONCURRENT_RESULT_TIMEOUT.toSeconds(),
                    TimeUnit.SECONDS
            );

            return result;

        } finally {

            releaseFirstTransaction.countDown();

            executor.shutdown();

            try {

                if (!executor.awaitTermination(
                        CONCURRENT_RESULT_TIMEOUT.toSeconds(),
                        TimeUnit.SECONDS
                )) {

                    if (firstOperation != null) {

                        firstOperation.cancel(true);
                    }

                    if (secondOperation != null) {

                        secondOperation.cancel(true);
                    }

                    executor.shutdownNow();

                    if (!executor.awaitTermination(
                            10,
                            TimeUnit.SECONDS
                    )) {

                        throw new AssertionError(
                                "As operacoes independentes nao finalizaram."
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

    private void assertIndependentBulkRevocationAndCancellation(
            PublicBookingFixture target
    ) throws Exception {

        setBookingStatus("CONFIRMED");

        int updated = jdbc.update(
                """
                        UPDATE appointments
                        SET status = 'CONFIRMED',
                            updated_at = clock_timestamp()
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                target.tenantId(),
                target.bookingId()
        );

        assertThat(updated)
                .isEqualTo(1);

        String tokenA = issueValidToken(booking);

        String tokenB = issueValidToken(booking);

        String targetToken = issueValidToken(target);

        PublicBookingAccessToken credentialA =
                persistedCancellationCredential(tokenA);

        PublicBookingAccessToken credentialB =
                persistedCancellationCredential(tokenB);

        PublicBookingAccessToken targetCredential =
                persistedCancellationCredential(
                        target,
                        targetToken
                );

        Booking sourceBefore =
                persistedBooking(booking);

        Booking targetBefore =
                persistedBooking(target);

        List<BookingStatusHistory> sourceHistoryBefore =
                persistedHistory(booking);

        List<BookingStatusHistory> targetHistoryBefore =
                persistedHistory(target);

        int quotaBefore =
                cancellationQuotaConsumption();

        int credentialsBefore =
                countUnrevokedCancellationCredentials();

        AtomicReference<Instant> revokedAt =
                new AtomicReference<>();

        String reason =
                "Cancelamento independente de revogacao coletiva";

        Instant lowerBound =
                databaseNow();

        ResultActions result =
                executeIndependentCredentialCancellationRace(
                        () -> {

                            revokedAt.set(
                                    revokeAllCancellationCredentials(
                                            credentialsBefore
                                    )
                            );

                            assertCancellationCredentialRevoked(
                                    credentialA,
                                    tokenA,
                                    revokedAt.get()
                            );

                            assertCancellationCredentialRevoked(
                                    credentialB,
                                    tokenB,
                                    revokedAt.get()
                            );

                            assertThat(
                                    persistedCancellationCredential(
                                            target,
                                            targetToken
                                    )
                            ).isEqualTo(targetCredential);
                        },
                        false,
                        () -> {

                            ResultActions response =
                                    cancel(
                                            target,
                                            targetToken,
                                            reason
                                    );

                            assertCancelledResponse(
                                    response,
                                    target
                            );

                            assertConcurrentCancellationIntegrity(
                                    target,
                                    targetBefore,
                                    targetHistoryBefore,
                                    BookingActorType.PUBLIC_CUSTOMER,
                                    null,
                                    targetBefore.customerId(),
                                    reason,
                                    lowerBound,
                                    databaseNow()
                            );

                            assertScheduleReleasedAfterConcurrentCancellation(
                                    targetBefore
                            );

                            // A revogacao coletiva ainda nao
                            // foi confirmada pela primeira transacao.

                            assertThat(
                                    persistedCancellationCredential(tokenA)
                            ).isEqualTo(credentialA);

                            assertThat(
                                    persistedCancellationCredential(tokenB)
                            ).isEqualTo(credentialB);

                            return response;
                        }
                );

        assertCancelledResponse(
                result,
                target
        );

        assertCancellationCredentialRevoked(
                credentialA,
                tokenA,
                revokedAt.get()
        );

        assertCancellationCredentialRevoked(
                credentialB,
                tokenB,
                revokedAt.get()
        );

        assertThat(countUnrevokedCancellationCredentials())
                .isZero();

        assertThat(
                persistedCancellationCredential(
                        target,
                        targetToken
                )
        ).isEqualTo(targetCredential);

        // O agendamento que sofreu a revogacao
        // nao pode ter sido alterado.

        assertThat(persistedBooking(booking))
                .isEqualTo(sourceBefore);

        assertThat(persistedHistory(booking))
                .containsExactlyElementsOf(sourceHistoryBefore);

        assertThat(cancellationHistory(booking))
                .isEmpty();

        BookingStatusHistory cancellation =
                assertConcurrentCancellationIntegrity(
                        target,
                        targetBefore,
                        targetHistoryBefore,
                        BookingActorType.PUBLIC_CUSTOMER,
                        null,
                        targetBefore.customerId(),
                        reason,
                        lowerBound,
                        databaseNow()
                );

        assertScheduleReleasedAfterConcurrentCancellation(
                targetBefore
        );

        assertThat(cancellationQuotaConsumption())
                .isEqualTo(quotaBefore + 1);

        // Credenciais revogadas não podem cancelar
        // o agendamento original.

        cancel(
                booking,
                tokenA,
                "Tentativa com credencial revogada"
        ).andExpect(status().isUnauthorized());

        cancel(
                booking,
                tokenB,
                "Segunda tentativa com credencial revogada"
        ).andExpect(status().isUnauthorized());

        assertThat(cancellationQuotaConsumption())
                .isEqualTo(quotaBefore + 1);

        assertThat(persistedBooking(booking))
                .isEqualTo(sourceBefore);

        assertThat(persistedHistory(booking))
                .containsExactlyElementsOf(sourceHistoryBefore);

        assertThat(cancellationHistory(target))
                .containsExactly(cancellation);
    }

    private void assertCancellationAfterOutOfScopeRevocation(
            PublicBookingFixture anotherBooking,
            UUID requestedTenantId,
            UUID requestedBookingId
    ) throws Exception {

        setBookingStatus("CONFIRMED");

        String token = issueValidToken(booking);

        String anotherToken =
                issueValidToken(anotherBooking);

        PublicBookingAccessToken credential =
                persistedCancellationCredential(token);

        PublicBookingAccessToken anotherCredential =
                persistedCancellationCredential(
                        anotherBooking,
                        anotherToken
                );

        Booking before =
                persistedBooking(booking);

        Booking anotherBefore =
                persistedBooking(anotherBooking);

        List<BookingStatusHistory> historyBefore =
                persistedHistory(booking);

        List<BookingStatusHistory> anotherHistoryBefore =
                persistedHistory(anotherBooking);

        int quotaBefore =
                cancellationQuotaConsumption();

        int credentialsBefore =
                countUnrevokedCancellationCredentials();

        assertThat(
                requestedTenantId.equals(credential.tenantId())
                        && requestedBookingId.equals(
                        credential.bookingId()
                )
        ).isFalse();

        transactions.executeWithoutResult(transaction -> {

            Instant revokedAt =
                    databaseNow();

            boolean revoked = tokens.revoke(
                    requestedTenantId,
                    requestedBookingId,
                    credential.id(),
                    revokedAt
            );

            assertThat(revoked)
                    .as("A revogação individual fora do escopo deve falhar")
                    .isFalse();

            assertThat(
                    persistedCancellationCredential(token)
            ).isEqualTo(credential);

            assertThat(
                    persistedCancellationCredential(
                            anotherBooking,
                            anotherToken
                    )
            ).isEqualTo(anotherCredential);

            // Uma combinação tenant/agendamento inexistente
            // não deve revogar nenhuma credencial.

            int affected = tokens.revokeAll(
                    requestedTenantId,
                    UUID.randomUUID(),
                    revokedAt
            );

            assertThat(affected)
                    .isZero();

            // Se o tenant estiver incorreto para o
            // agendamento original, a revogação coletiva
            // também deve afetar zero registers.

            if (!requestedTenantId.equals(booking.tenantId())) {

                int wrongTenantAffected = tokens.revokeAll(
                        requestedTenantId,
                        booking.bookingId(),
                        revokedAt
                );

                assertThat(wrongTenantAffected)
                        .isZero();
            }
        });

        assertThat(
                persistedCancellationCredential(token)
        ).isEqualTo(credential);

        assertThat(
                persistedCancellationCredential(
                        anotherBooking,
                        anotherToken
                )
        ).isEqualTo(anotherCredential);

        assertThat(countUnrevokedCancellationCredentials())
                .isEqualTo(credentialsBefore);

        assertThat(persistedBooking(booking))
                .isEqualTo(before);

        assertThat(persistedHistory(booking))
                .containsExactlyElementsOf(historyBefore);

        assertThat(persistedBooking(anotherBooking))
                .isEqualTo(anotherBefore);

        assertThat(persistedHistory(anotherBooking))
                .containsExactlyElementsOf(anotherHistoryBefore);

        assertThat(cancellationQuotaConsumption())
                .isEqualTo(quotaBefore);

        // A credencial original continua valida
        // após as tentativas de revogação incorretas.

        Instant lowerBound =
                databaseNow();

        String reason =
                "Cancelamento apos revogação fora do escopo";

        assertCancelledResponse(
                cancel(
                        booking,
                        token,
                        reason
                ),
                booking
        );

        BookingStatusHistory cancellation =
                assertConcurrentCancellationIntegrity(
                        before,
                        historyBefore,
                        BookingActorType.PUBLIC_CUSTOMER,
                        null,
                        before.customerId(),
                        reason,
                        lowerBound,
                        databaseNow()
                );

        assertScheduleReleasedAfterConcurrentCancellation(
                before
        );

        assertThat(cancellationQuotaConsumption())
                .isEqualTo(quotaBefore + 1);

        assertThat(cancellationHistory(booking))
                .containsExactly(cancellation);

        // O segundo agendamento permanece integralmente
        // preservado, inclusive a sua credencial.

        assertThat(persistedBooking(anotherBooking))
                .isEqualTo(anotherBefore);

        assertThat(persistedHistory(anotherBooking))
                .containsExactlyElementsOf(anotherHistoryBefore);

        assertThat(
                persistedCancellationCredential(
                        anotherBooking,
                        anotherToken
                )
        ).isEqualTo(anotherCredential);

        assertThat(
                persistedCancellationCredential(token)
        ).isEqualTo(credential);
    }

    private int prepareLastCancellationQuota(
            PublicBookingFixture target
    ) {

        int limit = rateLimitProperties
                .policy(CANCEL_BOOKING_POLICY)
                .limit();

        assertThat(limit)
                .isGreaterThan(1);

        String subject =
                target.tenantId()
                        + ":"
                        + target.bookingId();

        int consumedBefore =
                cancellationQuotaConsumption();

        for (int i = 0; i < limit - 1; i++) {

            rateLimit.enforce(
                    CANCEL_BOOKING_POLICY,
                    subject
            );
        }

        assertThat(cancellationQuotaConsumption())
                .isEqualTo(
                        consumedBefore + limit - 1
                );

        return limit;
    }

    private void assertConcurrentCancellationWithLastQuota(
            String firstToken,
            String secondToken
    ) throws Exception {

        Booking before = persistedBooking(booking);

        List<BookingStatusHistory> historyBefore =
                persistedHistory(booking);

        assertThat(before.status())
                .isEqualTo(BookingStatus.CONFIRMED);

        assertThat(cancellationHistory(booking))
                .isEmpty();

        int quotaBefore =
                cancellationQuotaConsumption();

        int limit =
                prepareLastCancellationQuota(booking);

        int ipLimit = rateLimitProperties
                .policy(CANCEL_IP_POLICY)
                .limit();

        assertThat(ipLimit)
                .isGreaterThanOrEqualTo(2);

        Instant lowerBound = databaseNow();

        CountDownLatch ready = new CountDownLatch(2);

        CountDownLatch start = new CountDownLatch(1);

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

        Future<ResultActions> first = null;

        Future<ResultActions> second = null;

        try {

            first = executor.submit(() -> {

                ready.countDown();

                PostgresConcurrencyTestSupport.awaitLatch(
                        start,
                        Duration.ofSeconds(15)
                );

                return cancel(
                        booking,
                        firstToken,
                        "Cancelamento concorrente pela primeira requisicao"
                );
            });

            second = executor.submit(() -> {

                ready.countDown();

                PostgresConcurrencyTestSupport.awaitLatch(
                        start,
                        Duration.ofSeconds(15)
                );

                return cancel(
                        booking,
                        secondToken,
                        "Cancelamento concorrente pela segunda requisicao"
                );
            });

            assertThat(
                    ready.await(15, TimeUnit.SECONDS)
            ).isTrue();

            start.countDown();

            ResultActions firstResult =
                    first.get(
                            50,
                            TimeUnit.SECONDS
                    );

            ResultActions secondResult =
                    second.get(
                            50,
                            TimeUnit.SECONDS
                    );

            int firstStatus = firstResult
                    .andReturn()
                    .getResponse()
                    .getStatus();

            int secondStatus = secondResult
                    .andReturn()
                    .getResponse()
                    .getStatus();

            assertThat(
                    List.of(firstStatus, secondStatus)
            ).containsExactlyInAnyOrder(
                    200,
                    429
            );

            ResultActions successfulResult =
                    firstStatus == 200
                            ? firstResult
                            : secondResult;

            ResultActions rejectedResult =
                    firstStatus == 429
                            ? firstResult
                            : secondResult;

            successfulResult
                    .andExpect(status().isOk())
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
                    )
                    .andExpect(
                            header().string(
                                    HttpHeaders.CACHE_CONTROL,
                                    "no-store"
                            )
                    );

            assertRateLimited(rejectedResult);

            Instant upperBound = databaseNow();

            Booking after =
                    persistedBooking(booking);

            assertThat(after.status())
                    .isEqualTo(BookingStatus.CANCELLED);

            assertThat(after)
                    .usingRecursiveComparison()
                    .ignoringFields(
                            "status",
                            "updatedAt"
                    )
                    .isEqualTo(before);

            assertDatabaseCancellation(
                    before,
                    lowerBound,
                    upperBound
            );

            List<BookingStatusHistory> historyAfter =
                    persistedHistory(booking);

            assertThat(historyAfter)
                    .hasSize(historyBefore.size() + 1)
                    .containsAll(historyBefore);

            List<BookingStatusHistory> cancellations =
                    cancellationHistory(booking);

            assertThat(cancellations)
                    .hasSize(1);

            BookingStatusHistory cancellation =
                    cancellations.getFirst();

            String expectedReason =
                    firstStatus == 200
                            ? "Cancelamento concorrente pela primeira requisicao"
                            : "Cancelamento concorrente pela segunda requisicao";

            assertThat(cancellation.reason())
                    .isEqualTo(expectedReason);

            assertThat(cancellation.actorType())
                    .isEqualTo(
                            BookingActorType.PUBLIC_CUSTOMER
                    );

            assertThat(cancellation.actorCustomerId())
                    .isEqualTo(before.customerId());

            assertThat(cancellation.changedBy())
                    .isNull();

            assertThat(cancellation.changedAt())
                    .isEqualTo(after.updatedAt());

            assertThat(cancellationQuotaConsumption())
                    .isEqualTo(quotaBefore + limit);

            // A repeticao idempotente tambem precisa respeitar
            // a politica de rate limiting.

            assertRateLimited(
                    cancel(
                            booking,
                            firstToken,
                            "Tentativa adicional apos esgotamento"
                    )
            );

            assertThat(persistedBooking(booking))
                    .isEqualTo(after);

            assertThat(persistedHistory(booking))
                    .containsExactlyElementsOf(historyAfter);

            assertThat(cancellationQuotaConsumption())
                    .isEqualTo(quotaBefore + limit);

        } finally {

            start.countDown();

            if (first != null && !first.isDone()) {
                first.cancel(true);
            }

            if (second != null && !second.isDone()) {
                second.cancel(true);
            }

            executor.shutdown();

            try {

                if (!executor.awaitTermination(
                        50,
                        TimeUnit.SECONDS
                )) {

                    executor.shutdownNow();

                    if (!executor.awaitTermination(
                            10,
                            TimeUnit.SECONDS
                    )) {

                        throw new AssertionError(
                                "Executor de cancelamento nao finalizado."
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
}
