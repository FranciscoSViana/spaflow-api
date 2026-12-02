package com.spaflow.booking.adapter.in.web;

import com.spaflow.booking.application.model.BookingPolicyOverride;
import com.spaflow.booking.application.port.out.BookingRepositoryPort;
import com.spaflow.booking.application.usecase.CancelBookingUseCase;
import com.spaflow.booking.domain.model.Booking;
import com.spaflow.booking.domain.model.BookingPolicy;
import com.spaflow.booking.domain.model.BookingStatus;
import com.spaflow.booking.support.PostgresConcurrencyTestSupport;
import com.spaflow.shared.support.MutableClock;
import com.spaflow.shared.support.MutableClockTestConfiguration;
import com.spaflow.shared.support.TestJwtKeys;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.sql.Time;
import java.sql.Timestamp;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Testcontainers
@SpringBootTest(properties = "spaflow.booking.expiration.enabled=false")
@AutoConfigureMockMvc
@Import(MutableClockTestConfiguration.class)
@DirtiesContext(
        classMode = DirtiesContext.ClassMode.AFTER_CLASS
)
class BookingPolicyOverrideHttpIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17");

    private static final Duration SQL_BOUNDARY_MARGIN = Duration.ofSeconds(8);

    private static final Duration SQL_BOUNDARY_TIMEOUT = Duration.ofSeconds(25);

    private static final Duration LOCK_DEADLINE_MARGIN = Duration.ofSeconds(12);

    private static final Duration LOCK_OBSERVATION_TIMEOUT = Duration.ofSeconds(8);

    private static final Duration LOCK_RELEASE_TIMEOUT = Duration.ofSeconds(40);

    private static final Duration CONCURRENT_RESULT_TIMEOUT = Duration.ofSeconds(50);

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);

        TestJwtKeys.register(registry);
    }

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    ObjectMapper objectMapper;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private CancelBookingUseCase cancelBookingUseCase;

    @MockitoSpyBean
    private BookingRepositoryPort bookingRepository;

    @Autowired
    private MutableClock mutableClock;

    private final List<Fixture> fixtures = new ArrayList<>();
    private Fixture primary;

    record Fixture(UUID tenant, UUID user, UUID customer, UUID professional,
                   UUID service, Instant start) {
    }

    @BeforeEach
    void setUp() {

        mutableClock.reset();

        primary = fixture();
    }

    @AfterEach
    void cleanUp() {
        for (Fixture f : fixtures) {
            jdbc.update("DELETE FROM booking_policy_override_audit WHERE tenant_id = ?", f.tenant());
            jdbc.update("DELETE FROM booking_idempotency WHERE tenant_id = ?", f.tenant());
            jdbc.update("DELETE FROM appointment_status_history WHERE tenant_id = ?", f.tenant());
            jdbc.update("DELETE FROM appointment_reschedule_history WHERE tenant_id = ?", f.tenant());
            jdbc.update("DELETE FROM appointments WHERE tenant_id = ?", f.tenant());
            jdbc.update("DELETE FROM availability_blocks WHERE tenant_id = ?", f.tenant());
            jdbc.update("DELETE FROM availability_weekly_hours WHERE tenant_id = ?", f.tenant());
            jdbc.update("DELETE FROM professional_services WHERE tenant_id = ?", f.tenant());
            jdbc.update("DELETE FROM professionals WHERE tenant_id = ?", f.tenant());
            jdbc.update("DELETE FROM spa_services WHERE tenant_id = ?", f.tenant());
            jdbc.update("DELETE FROM service_categories WHERE tenant_id = ?", f.tenant());
            jdbc.update("DELETE FROM customers WHERE tenant_id = ?", f.tenant());
            jdbc.update("DELETE FROM access_user_overrides WHERE tenant_id = ?", f.tenant());
            jdbc.update("DELETE FROM tenant_memberships WHERE tenant_id = ?", f.tenant());
            jdbc.update("DELETE FROM tenant_settings WHERE tenant_id = ?", f.tenant());
            jdbc.update("DELETE FROM tenants WHERE id = ?", f.tenant());
            jdbc.update("DELETE FROM users WHERE id = ?", f.user());
        }
        fixtures.clear();
    }

    @Test
    void authorizedOverrideCreatesBookingAndAudit() throws Exception {
        allowOverride(primary);
        mvc.perform(overrideRequest(primary, "override-create", "Autorizado pela gerência"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNotEmpty());
        assertCounts(primary, 1, 1, 1);
        assertEquals(1, count("booking_policy_override_audit", primary.tenant()));
        assertEquals("Autorizado pela gerência", jdbc.queryForObject(
                "SELECT reason FROM booking_policy_override_audit WHERE tenant_id = ?",
                String.class, primary.tenant()));
        assertEquals("CREATE", jdbc.queryForObject(
                "SELECT operation FROM booking_policy_override_audit WHERE tenant_id = ?",
                String.class, primary.tenant()));
        assertEquals(primary.user(), jdbc.queryForObject(
                "SELECT actor_user_id FROM booking_policy_override_audit WHERE tenant_id = ?",
                UUID.class, primary.tenant()));
    }

    @Test
    void overrideWithoutPermissionReturns403AndPersistsNothing() throws Exception {
        mvc.perform(overrideRequest(primary, "override-denied", "Sem permissão"))
                .andExpect(status().isForbidden());
        assertCounts(primary, 0, 0, 0);
        assertEquals(0, count("booking_policy_override_audit", primary.tenant()));
    }

    @Test
    void overrideWithoutReasonReturns400AndPersistsNothing() throws Exception {
        allowOverride(primary);
        mvc.perform(overrideRequest(primary, "override-no-reason", null))
                .andExpect(status().isBadRequest());
        assertCounts(primary, 0, 0, 0);
        assertEquals(0, count("booking_policy_override_audit", primary.tenant()));
    }

    @Test
    void replayDoesNotDuplicateAudit() throws Exception {
        allowOverride(primary);
        String first = mvc.perform(overrideRequest(primary, "override-replay", "Motivo registrado"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String second = mvc.perform(overrideRequest(primary, "override-replay", "Motivo registrado"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertEquals(objectMapper.readTree(first).get("id"), objectMapper.readTree(second).get("id"));
        assertCounts(primary, 1, 1, 1);
        assertEquals(1, count("booking_policy_override_audit", primary.tenant()));
    }

    @Test
    void differentOverrideReasonWithSameKeyReturns409() throws Exception {
        allowOverride(primary);
        mvc.perform(overrideRequest(primary, "override-conflict", "Motivo A"))
                .andExpect(status().isCreated());
        mvc.perform(overrideRequest(primary, "override-conflict", "Motivo B"))
                .andExpect(status().isConflict());
        assertCounts(primary, 1, 1, 1);
        assertEquals(1, count("booking_policy_override_audit", primary.tenant()));
    }

    @Test
    void overridePermissionFromAnotherTenantCannotBeUsed() throws Exception {
        Fixture other = fixture();
        allowOverride(other);
        mvc.perform(overrideRequest(primary, "override-other-tenant", "Permissão de outro tenant"))
                .andExpect(status().isForbidden());
        assertCounts(primary, 0, 0, 0);
        assertEquals(0, count("booking_policy_override_audit", primary.tenant()));
    }

    @Test
    void cancellationWithoutOverrideAfterDeadlineReturns409()
            throws Exception {

        allowManage(primary);

        UUID bookingId = createBookingForCancellation(primary);

        moveBookingStart(
                bookingId,
                Instant.now().plusSeconds(3600)
        );

        mvc.perform(cancelRequest(
                        primary,
                        bookingId,
                        false,
                        null
                ))
                .andExpect(status().isConflict());

        assertEquals(
                "PENDING_CONFIRMATION",
                bookingStatus(bookingId)
        );

        assertEquals(
                0,
                count("booking_policy_override_audit", primary.tenant())
        );
    }

    @Test
    void authorizedCancellationPersistsAudit() throws Exception {

        allowManage(primary);
        allowOverride(primary);

        UUID bookingId = createBookingForCancellation(primary);

        moveBookingStart(
                bookingId,
                Instant.now().plusSeconds(3600)
        );

        mvc.perform(cancelRequest(
                        primary,
                        bookingId,
                        true,
                        "Cancelamento autorizado pela gerência"
                ))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        assertEquals("CANCELLED", bookingStatus(bookingId));

        assertEquals(
                1,
                count("booking_policy_override_audit", primary.tenant())
        );

        assertEquals(
                "CANCEL",
                jdbc.queryForObject("""
                                SELECT operation
                                FROM booking_policy_override_audit
                                WHERE tenant_id = ?
                                """,
                        String.class,
                        primary.tenant())
        );

        assertEquals(
                "Cancelamento autorizado pela gerência",
                jdbc.queryForObject("""
                                SELECT reason
                                FROM booking_policy_override_audit
                                WHERE tenant_id = ?
                                """,
                        String.class,
                        primary.tenant())
        );

        assertAdministrativeCancellationHistory(
                primary,
                bookingId
        );
    }

    @Test
    void cancellationOverrideWithoutPermissionReturns403()
            throws Exception {

        allowManage(primary);

        UUID bookingId = createBookingForCancellation(primary);

        moveBookingStart(
                bookingId,
                Instant.now().plusSeconds(3600)
        );

        mvc.perform(cancelRequest(
                        primary,
                        bookingId,
                        true,
                        "Solicitação administrativa"
                ))
                .andExpect(status().isForbidden());

        assertEquals(
                "PENDING_CONFIRMATION",
                bookingStatus(bookingId)
        );
    }

    @Test
    void cancellationOverrideWithoutReasonReturns400()
            throws Exception {

        allowManage(primary);
        allowOverride(primary);

        UUID bookingId = createBookingForCancellation(primary);

        moveBookingStart(
                bookingId,
                Instant.now().plusSeconds(3600)
        );

        mvc.perform(cancelRequest(
                        primary,
                        bookingId,
                        true,
                        null
                ))
                .andExpect(status().isBadRequest());

        assertEquals(
                "PENDING_CONFIRMATION",
                bookingStatus(bookingId)
        );
    }

    @Test
    void cancellationOverrideCannotCancelStartedBooking()
            throws Exception {

        allowManage(primary);
        allowOverride(primary);

        UUID bookingId = createBookingForCancellation(primary);

        moveBookingStart(
                bookingId,
                Instant.now().minusSeconds(3600)
        );

        mvc.perform(cancelRequest(
                        primary,
                        bookingId,
                        true,
                        "Cancelamento excepcional"
                ))
                .andExpect(status().isConflict());

        assertEquals(
                "PENDING_CONFIRMATION",
                bookingStatus(bookingId)
        );

        assertEquals(
                0,
                count("booking_policy_override_audit", primary.tenant())
        );
    }

    @Test
    void normalRescheduleWithinDeadlineDoesNotCreateOverrideAudit()
            throws Exception {

        allowManage(primary);

        UUID bookingId = createBookingForReschedule(primary);

        Instant requestedStart = availableRescheduleStart(primary);

        mvc.perform(rescheduleRequest(
                        primary,
                        bookingId,
                        requestedStart,
                        false,
                        null
                ))
                .andExpect(status().isOk());

        assertEquals(
                requestedStart,
                persistedBookingStart(bookingId)
        );

        assertEquals(
                1,
                count(
                        "appointment_reschedule_history",
                        primary.tenant()
                )
        );

        assertEquals(
                0,
                count(
                        "booking_policy_override_audit",
                        primary.tenant()
                )
        );
    }

    @Test
    void authorizedReschedulePersistsOverrideAudit()
            throws Exception {

        allowManage(primary);
        allowOverride(primary);

        UUID bookingId = createBookingForReschedule(primary);

        moveBookingStart(
                bookingId,
                Instant.now().plusSeconds(3600)
        );

        Instant requestedStart = availableRescheduleStart(primary);

        mvc.perform(rescheduleRequest(
                        primary,
                        bookingId,
                        requestedStart,
                        true,
                        "Reagendamento excepcional autorizado"
                ))
                .andExpect(status().isOk());

        assertEquals(
                requestedStart,
                persistedBookingStart(bookingId)
        );

        assertEquals(
                1,
                count(
                        "appointment_reschedule_history",
                        primary.tenant()
                )
        );

        assertEquals(
                1,
                count(
                        "booking_policy_override_audit",
                        primary.tenant()
                )
        );

        assertEquals(
                "RESCHEDULE",
                jdbc.queryForObject("""
                                SELECT operation
                                FROM booking_policy_override_audit
                                WHERE tenant_id = ?
                                """,
                        String.class,
                        primary.tenant()
                )
        );

        assertEquals(
                "Reagendamento excepcional autorizado",
                jdbc.queryForObject("""
                                SELECT reason
                                FROM booking_policy_override_audit
                                WHERE tenant_id = ?
                                """,
                        String.class,
                        primary.tenant()
                )
        );
    }

    @Test
    void rescheduleOverrideWithoutReasonReturns400()
            throws Exception {

        allowManage(primary);
        allowOverride(primary);

        UUID bookingId = createBookingForReschedule(primary);

        Instant originalStart = persistedBookingStart(bookingId);

        mvc.perform(rescheduleRequest(
                        primary,
                        bookingId,
                        availableRescheduleStart(primary),
                        true,
                        null
                ))
                .andExpect(status().isBadRequest());

        assertEquals(
                originalStart,
                persistedBookingStart(bookingId)
        );

        assertEquals(
                0,
                count(
                        "booking_policy_override_audit",
                        primary.tenant()
                )
        );
    }

    @Test
    void rescheduleOverrideWithoutPermissionReturns403()
            throws Exception {

        allowManage(primary);

        UUID bookingId = createBookingForReschedule(primary);

        Instant originalStart = persistedBookingStart(bookingId);

        mvc.perform(rescheduleRequest(
                        primary,
                        bookingId,
                        availableRescheduleStart(primary),
                        true,
                        "Exceção sem permissão"
                ))
                .andExpect(status().isForbidden());

        assertEquals(
                originalStart,
                persistedBookingStart(bookingId)
        );

        assertEquals(
                0,
                count(
                        "booking_policy_override_audit",
                        primary.tenant()
                )
        );
    }

    @Test
    void rescheduleWithoutOverrideAfterDeadlineReturns409()
            throws Exception {

        allowManage(primary);

        UUID bookingId = createBookingForReschedule(primary);

        Instant currentStart = Instant.now()
                .truncatedTo(java.time.temporal.ChronoUnit.MICROS)
                .plusSeconds(3600);

        moveBookingStart(bookingId, currentStart);

        mvc.perform(rescheduleRequest(
                        primary,
                        bookingId,
                        availableRescheduleStart(primary),
                        false,
                        null
                ))
                .andExpect(status().isConflict());

        assertEquals(
                currentStart,
                persistedBookingStart(bookingId)
        );

        assertEquals(
                0,
                count(
                        "appointment_reschedule_history",
                        primary.tenant()
                )
        );

        assertEquals(
                0,
                count(
                        "booking_policy_override_audit",
                        primary.tenant()
                )
        );
    }

    @Test
    void normalCancellationPersistsConsistentHistoryWithoutOverrideAudit()
            throws Exception {

        allowManage(primary);

        UUID bookingId =
                createBookingForCancellation(primary);

        mvc.perform(
                        cancelRequest(
                                primary,
                                bookingId,
                                false,
                                null
                        )
                )
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.status")
                                .value("CANCELLED")
                );

        assertEquals(
                "CANCELLED",
                bookingStatus(bookingId)
        );

        assertEquals(
                0,
                count(
                        "booking_policy_override_audit",
                        primary.tenant()
                )
        );

        assertAdministrativeCancellationHistory(
                primary,
                bookingId
        );
    }

    @Test
    void authorizedOverrideCannotCancelExpiredPendingBooking()
            throws Exception {

        allowManage(primary);

        allowOverride(primary);

        UUID bookingId =
                createBookingForCancellation(primary);

        jdbc.update(
                """
                        UPDATE appointments
                        SET expires_at =
                                clock_timestamp() - INTERVAL '1 minute'
                        WHERE tenant_id = ?
                          AND id = ?
                          AND status = 'PENDING_CONFIRMATION'
                        """,
                primary.tenant(),
                bookingId
        );

        var audit =
                new com.spaflow.booking.support
                        .BookingExpirationAuditTestSupport(jdbc);

        var before = audit.readBooking(
                primary.tenant(),
                bookingId
        );

        mvc.perform(
                cancelRequest(
                        primary,
                        bookingId,
                        true,
                        "Solicitação excepcional"
                )
        ).andExpect(status().isConflict());

        assertEquals(
                before,
                audit.readBooking(
                        primary.tenant(),
                        bookingId
                )
        );

        assertEquals(
                0,
                count(
                        "booking_policy_override_audit",
                        primary.tenant()
                )
        );

        assertEquals(
                0,
                jdbc.queryForObject(
                        """
                                SELECT COUNT(*)
                                FROM appointment_status_history
                                WHERE tenant_id = ?
                                  AND appointment_id = ?
                                  AND new_status = 'CANCELLED'
                                """,
                        Integer.class,
                        primary.tenant(),
                        bookingId
                )
        );
    }

    // =========================================================
    // FRONTEIRAS TEMPORAIS DO CANCELAMENTO ADMINISTRATIVO
    // =========================================================

    @Test
    void shouldRejectAdministrativeCancellationWhenNoticeExpiresBeforeSqlUpdate()
            throws Exception {

        allowManage(primary);

        UUID bookingId =
                createBookingForCancellation(primary);

        setConfirmedBooking(bookingId);

        int minimumNoticeHours =
                BookingPolicy.defaults()
                        .minimumCancellationNoticeHours();

        assertThat(minimumNoticeHours)
                .isPositive();

        Instant deadline = newSqlBoundaryDeadline();

        Instant appointmentStart =
                deadline.plus(
                        minimumNoticeHours,
                        ChronoUnit.HOURS
                );

        moveBookingStart(
                bookingId,
                appointmentStart
        );

        Booking before =
                persistedBooking(bookingId);

        assertThat(before.start())
                .isEqualTo(appointmentStart);

        assertAdministrativeCancellationRejectedAtBoundary(
                before,
                deadline,
                minimumNoticeHours,
                false
        );

        assertThat(databaseNow())
                .isBefore(before.start());
    }

    @Test
    void shouldAllowAuthorizedOverrideWhenMinimumNoticeExpiresBeforeSqlUpdate() throws Exception {

        allowManage(primary);

        allowOverride(primary);

        UUID bookingId =
                createBookingForCancellation(primary);

        setConfirmedBooking(bookingId);

        int minimumNoticeHours =
                BookingPolicy.defaults()
                        .minimumCancellationNoticeHours();

        Instant deadline =
                newSqlBoundaryDeadline();

        Instant appointmentStart =
                deadline.plus(
                        minimumNoticeHours,
                        ChronoUnit.HOURS
                );

        moveBookingStart(
                bookingId,
                appointmentStart
        );

        Booking before =
                persistedBooking(bookingId);

        String reason =
                "Cancelamento excepcional autorizado pela gerencia";

        BookingRepositoryPort repositorySpy =
                AopTestUtils.getUltimateTargetObject(
                        bookingRepository
                );

        AtomicBoolean reachedSql = new AtomicBoolean(false);

        AtomicReference<Instant> executedCancellation = new AtomicReference<>();

        try {

            doAnswer(invocation -> {

                reachedSql.set(true);

                assertThat(databaseNow())
                        .isBefore(deadline);

                awaitSqlBoundary(deadline);

                Instant afterWaiting =
                        databaseNow();

                assertThat(afterWaiting)
                        .isAfter(deadline)
                        .isBefore(before.start());

                @SuppressWarnings("unchecked")
                Optional<Instant> result =
                        (Optional<Instant>)
                                invocation.callRealMethod();

                assertThat(result)
                        .isPresent();

                Instant cancelledAt =
                        result.orElseThrow();

                assertThat(cancelledAt)
                        .isAfter(deadline)
                        .isBefore(before.start());

                executedCancellation.set(cancelledAt);

                return result;

            }).when(repositorySpy).cancelIfAllowed(
                    primary.tenant(),
                    bookingId,
                    before.status(),
                    0
            );

            mvc.perform(
                    cancelRequest(
                            primary,
                            bookingId,
                            true,
                            reason
                    )
            ).andExpect(
                    status().isOk()
            ).andExpect(
                    jsonPath("$.status")
                            .value("CANCELLED")
            );

            assertThat(reachedSql.get())
                    .isTrue();

            assertThat(executedCancellation.get())
                    .isNotNull();

            verify(repositorySpy, times(1))
                    .cancelIfAllowed(
                            primary.tenant(),
                            bookingId,
                            before.status(),
                            0
                    );

            Booking after =
                    persistedBooking(bookingId);

            assertThat(after.status())
                    .isEqualTo(
                            BookingStatus.CANCELLED
                    );

            assertThat(after.updatedAt())
                    .isEqualTo(
                            executedCancellation.get()
                    );

            assertThat(after.scheduleRevision())
                    .isEqualTo(
                            before.scheduleRevision()
                    );

            assertThat(after.start())
                    .isEqualTo(before.start());

            assertThat(after.end())
                    .isEqualTo(before.end());

            assertThat(after.occupiedStart())
                    .isEqualTo(before.occupiedStart());

            assertThat(after.occupiedEnd())
                    .isEqualTo(before.occupiedEnd());

            assertThat(after.expiresAt())
                    .isEqualTo(before.expiresAt());

            assertThat(after.createdAt())
                    .isEqualTo(before.createdAt());

            assertAdministrativeCancellationHistory(
                    primary,
                    bookingId
            );

            assertCancellationOverrideAudit(
                    bookingId,
                    reason
            );

        } finally {

            reset(repositorySpy);
        }
    }

    @Test
    void shouldRejectAuthorizedOverrideWhenAppointmentStartsBeforeSqlUpdate()
            throws Exception {

        allowManage(primary);

        allowOverride(primary);

        UUID bookingId =
                createBookingForCancellation(primary);

        setConfirmedBooking(bookingId);

        Instant appointmentStart =
                newSqlBoundaryDeadline();

        moveBookingStart(
                bookingId,
                appointmentStart
        );

        Booking before =
                persistedBooking(bookingId);

        assertThat(before.start())
                .isEqualTo(appointmentStart);

        assertAdministrativeCancellationRejectedAtBoundary(
                before,
                appointmentStart,
                0,
                true
        );

        assertThat(databaseNow())
                .isAfter(before.start());
    }

    @Test
    void shouldRejectAuthorizedOverrideWhenPendingDeadlineExpiresBeforeSqlUpdate()
            throws Exception {

        allowManage(primary);

        allowOverride(primary);

        UUID bookingId =
                createBookingForCancellation(primary);

        Instant expiration =
                newSqlBoundaryDeadline();

        int updated = jdbc.update(
                """
                        UPDATE appointments
                        SET expires_at = ?,
                            updated_at = clock_timestamp()
                        WHERE tenant_id = ?
                          AND id = ?
                          AND status = 'PENDING_CONFIRMATION'
                        """,
                Timestamp.from(expiration),
                primary.tenant(),
                bookingId
        );

        assertThat(updated)
                .isEqualTo(1);

        Booking before =
                persistedBooking(bookingId);

        assertThat(before.status())
                .isEqualTo(
                        BookingStatus.PENDING_CONFIRMATION
                );

        assertThat(before.expiresAt())
                .isEqualTo(expiration);

        assertAdministrativeCancellationRejectedAtBoundary(
                before,
                expiration,
                0,
                true
        );

        assertThat(databaseNow())
                .isAfter(before.expiresAt());

        assertThat(databaseNow())
                .isBefore(before.start());
    }

    // =========================================================
// BLOQUEIOS REAIS NO CANCELAMENTO ADMINISTRATIVO
// =========================================================

    @Test
    void shouldAllowAuthorizedOverrideWhenMinimumNoticeExpiresWhileWaitingForBookingLock()
            throws Exception {

        allowManage(primary);

        allowOverride(primary);

        UUID bookingId =
                createBookingForCancellation(primary);

        setConfirmedBooking(bookingId);

        int minimumNoticeHours =
                BookingPolicy.defaults()
                        .minimumCancellationNoticeHours();

        assertThat(minimumNoticeHours)
                .isPositive();

        Instant deadline =
                newLockBoundaryDeadline();

        Instant appointmentStart =
                deadline.plus(
                        minimumNoticeHours,
                        ChronoUnit.HOURS
                );

        moveBookingStart(
                bookingId,
                appointmentStart
        );

        Booking before =
                persistedBooking(bookingId);

        List<Map<String, Object>> historyBefore =
                persistedHistory(bookingId);

        String reason =
                "Cancelamento excepcional autorizado durante bloqueio";

        assertThat(before.status())
                .isEqualTo(BookingStatus.CONFIRMED);

        assertThat(before.start())
                .isEqualTo(appointmentStart);

        assertThat(databaseNow())
                .isBefore(deadline);

        ResultActions result =
                executeCancellationAfterRealBookingLock(
                        bookingId,
                        deadline,
                        true,
                        reason
                );

        result.andExpect(
                status().isOk()
        ).andExpect(
                jsonPath("$.status")
                        .value("CANCELLED")
        );

        Instant upperBound =
                databaseNow();

        Booking after =
                persistedBooking(bookingId);

        assertThat(after.status())
                .isEqualTo(BookingStatus.CANCELLED);

        assertThat(after.updatedAt())
                .isAfter(deadline)
                .isBefore(before.start())
                .isBeforeOrEqualTo(upperBound);

        assertThat(after.updatedAt().getNano() % 1000)
                .isZero();

        assertThat(after)
                .usingRecursiveComparison()
                .ignoringFields(
                        "status",
                        "updatedAt"
                )
                .isEqualTo(before);

        List<Map<String, Object>> historyAfter =
                persistedHistory(bookingId);

        assertThat(historyAfter)
                .hasSize(historyBefore.size() + 1)
                .containsAll(historyBefore);

        assertAdministrativeCancellationHistory(
                primary,
                bookingId
        );

        assertCancellationOverrideAudit(
                bookingId,
                reason
        );
    }

    @Test
    void shouldRejectAuthorizedOverrideWhenAppointmentStartsWhileWaitingForBookingLock()
            throws Exception {

        allowManage(primary);

        allowOverride(primary);

        UUID bookingId =
                createBookingForCancellation(primary);

        setConfirmedBooking(bookingId);

        Instant appointmentStart =
                newLockBoundaryDeadline();

        moveBookingStart(
                bookingId,
                appointmentStart
        );

        Booking before =
                persistedBooking(bookingId);

        List<Map<String, Object>> historyBefore =
                persistedHistory(bookingId);

        assertThat(before.status())
                .isEqualTo(BookingStatus.CONFIRMED);

        assertThat(before.start())
                .isEqualTo(appointmentStart);

        assertThat(databaseNow())
                .isBefore(appointmentStart);

        ResultActions result =
                executeCancellationAfterRealBookingLock(
                        bookingId,
                        appointmentStart,
                        true,
                        "Tentativa de cancelamento excepcional"
                );

        result.andExpect(
                status().isConflict()
        );

        assertThat(databaseNow())
                .isAfter(before.start());

        assertAdministrativeLockCancellationUnchanged(
                before,
                historyBefore
        );

        assertThat(
                persistedBooking(bookingId).status()
        ).isEqualTo(
                BookingStatus.CONFIRMED
        );
    }

    @Test
    void shouldRejectAuthorizedOverrideWhenPendingDeadlineExpiresWhileWaitingForBookingLock()
            throws Exception {

        allowManage(primary);

        allowOverride(primary);

        UUID bookingId =
                createBookingForCancellation(primary);

        Instant deadline =
                newLockBoundaryDeadline();

        int updated = jdbc.update(
                """
                        UPDATE appointments
                           SET expires_at = ?,
                               updated_at = clock_timestamp()
                         WHERE tenant_id = ?
                           AND id = ?
                           AND status = 'PENDING_CONFIRMATION'
                        """,
                Timestamp.from(deadline),
                primary.tenant(),
                bookingId
        );

        assertThat(updated)
                .isEqualTo(1);

        Booking before =
                persistedBooking(bookingId);

        List<Map<String, Object>> historyBefore =
                persistedHistory(bookingId);

        assertThat(before.status())
                .isEqualTo(
                        BookingStatus.PENDING_CONFIRMATION
                );

        assertThat(before.expiresAt())
                .isEqualTo(deadline);

        assertThat(databaseNow())
                .isBefore(deadline);

        ResultActions result =
                executeCancellationAfterRealBookingLock(
                        bookingId,
                        deadline,
                        true,
                        "Tentativa de cancelar pendencia expirada"
                );

        result.andExpect(
                status().isConflict()
        );

        assertThat(databaseNow())
                .isAfter(before.expiresAt())
                .isBefore(before.start());

        assertAdministrativeLockCancellationUnchanged(
                before,
                historyBefore
        );

        assertThat(
                persistedBooking(bookingId).status()
        ).isEqualTo(
                BookingStatus.PENDING_CONFIRMATION
        );
    }

    @Test
    void shouldRollbackAdministrativeCancellationWithOuterTransaction()
            throws Exception {

        allowManage(primary);

        UUID bookingId =
                createBookingForCancellation(primary);

        setConfirmedBooking(bookingId);

        Booking before =
                persistedBooking(bookingId);

        List<Map<String, Object>> historyBefore =
                persistedHistory(bookingId);

        assertThat(before.status())
                .isEqualTo(BookingStatus.CONFIRMED);

        TransactionTemplate outerTransaction =
                new TransactionTemplate(transactionManager);

        outerTransaction.executeWithoutResult(transaction -> {

            Booking cancelled = cancelBookingUseCase.execute(
                    primary.tenant(),
                    bookingId,
                    primary.user()
            );

            assertThat(cancelled.status())
                    .isEqualTo(BookingStatus.CANCELLED);

            Booking insideTransaction =
                    persistedBooking(bookingId);

            assertThat(insideTransaction.status())
                    .isEqualTo(BookingStatus.CANCELLED);

            assertThat(insideTransaction)
                    .usingRecursiveComparison()
                    .ignoringFields("status", "updatedAt")
                    .isEqualTo(before);

            assertAdministrativeCancellationHistory(
                    primary,
                    bookingId
            );

            assertThat(count(
                    "booking_policy_override_audit",
                    primary.tenant()
            )).isZero();

            transaction.setRollbackOnly();
        });

        assertAdministrativeLockCancellationUnchanged(
                before,
                historyBefore
        );

        // A operação deve continuar disponível após o rollback.
        mvc.perform(
                        cancelRequest(
                                primary,
                                bookingId,
                                false,
                                null
                        )
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status")
                        .value("CANCELLED"));

        assertAdministrativeCancellationHistory(
                primary,
                bookingId
        );

        assertThat(count(
                "booking_policy_override_audit",
                primary.tenant()
        )).isZero();
    }

    @Test
    void shouldRollbackAdministrativeOverrideCancellationAndAudit() throws Exception {

        allowManage(primary);

        allowOverride(primary);

        UUID bookingId = createBookingForCancellation(primary);

        setConfirmedBooking(bookingId);

        int minimumNoticeHours =
                BookingPolicy.defaults()
                        .minimumCancellationNoticeHours();

        assertThat(minimumNoticeHours)
                .isGreaterThan(1);

        // Horário futuro, mas dentro da antecedência proibida.
        Instant appointmentStart =
                databaseNow()
                        .plus(
                                minimumNoticeHours - 1L,
                                ChronoUnit.HOURS
                        )
                        .truncatedTo(ChronoUnit.MICROS);

        moveBookingStart(
                bookingId,
                appointmentStart
        );

        Booking before =
                persistedBooking(bookingId);

        List<Map<String, Object>> historyBefore =
                persistedHistory(bookingId);

        String reason =
                "Cancelamento excepcional sujeito a rollback";

        assertThat(before.status())
                .isEqualTo(BookingStatus.CONFIRMED);

        assertThat(before.start())
                .isAfter(databaseNow());

        assertThat(databaseNow())
                .isAfter(
                        before.start().minus(
                                minimumNoticeHours,
                                ChronoUnit.HOURS
                        )
                );

        TransactionTemplate outerTransaction =
                new TransactionTemplate(transactionManager);

        outerTransaction.executeWithoutResult(transaction -> {

            Booking cancelled = cancelBookingUseCase.execute(
                    primary.tenant(),
                    bookingId,
                    primary.user(),
                    BookingPolicyOverride.authorized(reason)
            );

            assertThat(cancelled.status())
                    .isEqualTo(BookingStatus.CANCELLED);

            Booking insideTransaction =
                    persistedBooking(bookingId);

            assertThat(insideTransaction.status())
                    .isEqualTo(BookingStatus.CANCELLED);

            assertThat(insideTransaction)
                    .usingRecursiveComparison()
                    .ignoringFields("status", "updatedAt")
                    .isEqualTo(before);

            assertAdministrativeCancellationHistory(
                    primary,
                    bookingId
            );

            assertCancellationOverrideAudit(
                    bookingId,
                    reason
            );

            transaction.setRollbackOnly();
        });

        assertAdministrativeLockCancellationUnchanged(
                before,
                historyBefore
        );

        // Sem override, a antecedência continua a ser respeitada.
        mvc.perform(
                        cancelRequest(
                                primary,
                                bookingId,
                                false,
                                null
                        )
                )
                .andExpect(status().isConflict());

        assertAdministrativeLockCancellationUnchanged(
                before,
                historyBefore
        );

        // Nova tentativa com override autorizado.
        mvc.perform(
                        cancelRequest(
                                primary,
                                bookingId,
                                true,
                                reason
                        )
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status")
                        .value("CANCELLED"));

        assertAdministrativeCancellationHistory(
                primary,
                bookingId
        );

        assertCancellationOverrideAudit(
                bookingId,
                reason
        );
    }

    // =========================================================
// E.6.3 - CONSISTENCIA TEMPORAL ADMINISTRATIVA
// =========================================================

    @Test
    void shouldAllowAdministrativeCancellationWhenJvmClockIsAhead()
            throws Exception {

        allowManage(primary);

        UUID bookingId =
                createBookingForCancellation(primary);

        setConfirmedBooking(bookingId);

        int minimumNoticeHours =
                BookingPolicy.defaults()
                        .minimumCancellationNoticeHours();

        Instant appointmentStart =
                databaseNow()
                        .plus(
                                minimumNoticeHours + 2L,
                                ChronoUnit.HOURS
                        )
                        .truncatedTo(ChronoUnit.MICROS);

        moveBookingStart(
                bookingId,
                appointmentStart
        );

        Booking before =
                persistedBooking(bookingId);

        Instant cancellationDeadline =
                before.start().minus(
                        minimumNoticeHours,
                        ChronoUnit.HOURS
                );

        assertThat(databaseNow())
                .isBefore(cancellationDeadline);

        // A JVM considera que o atendimento ja iniciou.
        mutableClock.setInstant(
                before.start().plus(
                        1,
                        ChronoUnit.HOURS
                )
        );

        assertThat(mutableClock.instant())
                .isAfter(before.start());

        assertAdministrativeCancellationWithDatabaseClock(
                before,
                false,
                null
        );

        assertThat(
                persistedBooking(bookingId).updatedAt()
        ).isBeforeOrEqualTo(cancellationDeadline);
    }

    @Test
    void shouldRejectAdministrativeCancellationWhenJvmClockIsBehind()
            throws Exception {

        allowManage(primary);

        UUID bookingId =
                createBookingForCancellation(primary);

        setConfirmedBooking(bookingId);

        int minimumNoticeHours =
                BookingPolicy.defaults()
                        .minimumCancellationNoticeHours();

        assertThat(minimumNoticeHours)
                .isGreaterThan(1);

        Instant appointmentStart =
                databaseNow()
                        .plus(
                                minimumNoticeHours - 1L,
                                ChronoUnit.HOURS
                        )
                        .truncatedTo(ChronoUnit.MICROS);

        moveBookingStart(
                bookingId,
                appointmentStart
        );

        Booking before =
                persistedBooking(bookingId);

        Instant cancellationDeadline =
                before.start().minus(
                        minimumNoticeHours,
                        ChronoUnit.HOURS
                );

        assertThat(databaseNow())
                .isAfter(cancellationDeadline)
                .isBefore(before.start());

        // A JVM considera que ainda existe antecedencia.
        mutableClock.setInstant(
                cancellationDeadline.minus(
                        1,
                        ChronoUnit.HOURS
                )
        );

        assertThat(mutableClock.instant())
                .isBefore(cancellationDeadline);

        assertAdministrativeCancellationRejectedWithDatabaseClock(
                before,
                false,
                null
        );
    }

    @Test
    void shouldAllowAuthorizedCancellationOverrideWhenJvmClockIsAhead()
            throws Exception {

        allowManage(primary);

        allowOverride(primary);

        UUID bookingId =
                createBookingForCancellation(primary);

        setConfirmedBooking(bookingId);

        int minimumNoticeHours =
                BookingPolicy.defaults()
                        .minimumCancellationNoticeHours();

        assertThat(minimumNoticeHours)
                .isGreaterThan(1);

        Instant appointmentStart =
                databaseNow()
                        .plus(
                                minimumNoticeHours - 1L,
                                ChronoUnit.HOURS
                        )
                        .truncatedTo(ChronoUnit.MICROS);

        moveBookingStart(
                bookingId,
                appointmentStart
        );

        Booking before =
                persistedBooking(bookingId);

        Instant cancellationDeadline =
                before.start().minus(
                        minimumNoticeHours,
                        ChronoUnit.HOURS
                );

        assertThat(databaseNow())
                .isAfter(cancellationDeadline)
                .isBefore(before.start());

        mutableClock.setInstant(
                before.start().plus(
                        1,
                        ChronoUnit.HOURS
                )
        );

        assertThat(mutableClock.instant())
                .isAfter(before.start());

        String reason =
                "Cancelamento excepcional com divergencia temporal";

        assertAdministrativeCancellationWithDatabaseClock(
                before,
                true,
                reason
        );

        Booking after =
                persistedBooking(bookingId);

        assertThat(after.updatedAt())
                .isAfter(cancellationDeadline)
                .isBefore(before.start());
    }

    @Test
    void shouldRejectAuthorizedCancellationOverrideAfterStartWhenJvmClockIsBehind()
            throws Exception {

        allowManage(primary);

        allowOverride(primary);

        UUID bookingId =
                createBookingForCancellation(primary);

        setConfirmedBooking(bookingId);

        Instant appointmentStart =
                databaseNow()
                        .minus(
                                10,
                                ChronoUnit.MINUTES
                        )
                        .truncatedTo(ChronoUnit.MICROS);

        moveBookingStart(
                bookingId,
                appointmentStart
        );

        Booking before =
                persistedBooking(bookingId);

        assertThat(databaseNow())
                .isAfter(before.start())
                .isBefore(before.end());

        // A JVM ainda considera o atendimento futuro.
        mutableClock.setInstant(
                before.start().minus(
                        1,
                        ChronoUnit.HOURS
                )
        );

        assertThat(mutableClock.instant())
                .isBefore(before.start());

        assertAdministrativeCancellationRejectedWithDatabaseClock(
                before,
                true,
                "Tentativa excepcional apos inicio do atendimento"
        );
    }

    @Test
    void shouldAllowPendingAdministrativeCancellationWhenJvmClockIsAhead()
            throws Exception {

        allowManage(primary);

        UUID bookingId =
                createBookingForCancellation(primary);

        int minimumNoticeHours =
                BookingPolicy.defaults()
                        .minimumCancellationNoticeHours();

        Instant appointmentStart =
                databaseNow()
                        .plus(
                                minimumNoticeHours + 2L,
                                ChronoUnit.HOURS
                        )
                        .truncatedTo(ChronoUnit.MICROS);

        moveBookingStart(
                bookingId,
                appointmentStart
        );

        Instant expiration =
                databaseNow()
                        .plus(
                                10,
                                ChronoUnit.MINUTES
                        )
                        .truncatedTo(ChronoUnit.MICROS);

        setAdministrativeCancellationPendingExpiration(
                bookingId,
                expiration
        );

        Booking before =
                persistedBooking(bookingId);

        assertThat(before.status())
                .isEqualTo(
                        BookingStatus.PENDING_CONFIRMATION
                );

        assertThat(databaseNow())
                .isBefore(before.expiresAt());

        Instant cancellationDeadline =
                before.start().minus(
                        minimumNoticeHours,
                        ChronoUnit.HOURS
                );

        // A JVM considera a pendencia expirada,
        // mas a antecedencia de cancelamento ainda valida.
        mutableClock.setInstant(
                before.expiresAt().plus(
                        1,
                        ChronoUnit.MINUTES
                )
        );

        assertThat(mutableClock.instant())
                .isAfter(before.expiresAt())
                .isBefore(cancellationDeadline);

        assertAdministrativeCancellationWithDatabaseClock(
                before,
                false,
                null
        );

        assertThat(
                persistedBooking(bookingId).updatedAt()
        ).isBefore(before.expiresAt());
    }

    @Test
    void shouldRejectExpiredPendingAdministrativeCancellationWhenJvmClockIsBehind()
            throws Exception {

        allowManage(primary);

        UUID bookingId =
                createBookingForCancellation(primary);

        int minimumNoticeHours =
                BookingPolicy.defaults()
                        .minimumCancellationNoticeHours();

        Instant appointmentStart =
                databaseNow()
                        .plus(
                                minimumNoticeHours + 2L,
                                ChronoUnit.HOURS
                        )
                        .truncatedTo(ChronoUnit.MICROS);

        moveBookingStart(
                bookingId,
                appointmentStart
        );

        Instant expiration =
                databaseNow()
                        .minus(
                                1,
                                ChronoUnit.MINUTES
                        )
                        .truncatedTo(ChronoUnit.MICROS);

        setAdministrativeCancellationPendingExpiration(
                bookingId,
                expiration
        );

        Booking before =
                persistedBooking(bookingId);

        assertThat(before.status())
                .isEqualTo(
                        BookingStatus.PENDING_CONFIRMATION
                );

        Instant cancellationDeadline =
                before.start().minus(
                        minimumNoticeHours,
                        ChronoUnit.HOURS
                );

        // Apenas a regra de expiracao deve impedir
        // o cancelamento neste cenario.
        assertThat(databaseNow())
                .isAfter(before.expiresAt())
                .isBefore(cancellationDeadline)
                .isBefore(before.start());

        mutableClock.setInstant(
                before.expiresAt().minus(
                        1,
                        ChronoUnit.MINUTES
                )
        );

        assertThat(mutableClock.instant())
                .isBefore(before.expiresAt());

        assertAdministrativeCancellationRejectedWithDatabaseClock(
                before,
                false,
                null
        );
    }

    private Instant newLockBoundaryDeadline() {

        return databaseNow()
                .plus(LOCK_DEADLINE_MARGIN)
                .truncatedTo(ChronoUnit.MICROS);
    }

    private void lockAdministrativeBooking(
            UUID bookingId
    ) {

        Booking lockedBooking =
                bookingRepository.findByIdForUpdate(
                        primary.tenant(),
                        bookingId
                ).orElseThrow();

        assertThat(lockedBooking.id())
                .isEqualTo(bookingId);

        assertThat(lockedBooking.tenantId())
                .isEqualTo(primary.tenant());
    }

    private ResultActions executeCancellationAfterRealBookingLock(
            UUID bookingId,
            Instant deadline,
            boolean overrideRequested,
            String overrideReason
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

        Future<ResultActions> operation = null;

        try {

            // =============================================
            // TRANSACAO A: bloquear o agendamento
            // =============================================

            blocker = executor.submit(() -> {

                blockingTransaction.executeWithoutResult(
                        transactionStatus -> {

                            int pid =
                                    PostgresConcurrencyTestSupport
                                            .currentBackendPid(jdbc);

                            blockingPid.set(pid);

                            lockAdministrativeBooking(
                                    bookingId
                            );

                            lockAcquired.countDown();

                            PostgresConcurrencyTestSupport
                                    .awaitLatch(
                                            releaseLock,
                                            LOCK_RELEASE_TIMEOUT
                                    );
                        }
                );
            });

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
            // TRANSACAO B: cancelamento administrativo
            // =============================================

            operation = executor.submit(
                    () -> mvc.perform(
                            cancelRequest(
                                    primary,
                                    bookingId,
                                    overrideRequested,
                                    overrideReason
                            )
                    )
            );

            // Confirmar a existencia de bloqueio real.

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
                    .as("Prazo ainda valido durante o bloqueio")
                    .isBefore(deadline);

            // =============================================
            // ULTRAPASSAR A FRONTEIRA TEMPORAL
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
            ).as("A requisicao deve continuar bloqueada")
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
            // OBTER A RESPOSTA HTTP
            // =============================================

            return operation.get(
                    CONCURRENT_RESULT_TIMEOUT.toSeconds(),
                    TimeUnit.SECONDS
            );

        } finally {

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
                                "As threads administrativas "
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

    private void assertAdministrativeLockCancellationUnchanged(
            Booking before,
            List<Map<String, Object>> historyBefore
    ) {

        Booking after =
                persistedBooking(before.id());

        assertThat(after)
                .usingRecursiveComparison()
                .isEqualTo(before);

        assertThat(
                persistedHistory(before.id())
        ).containsExactlyElementsOf(
                historyBefore
        );

        Integer cancellationHistoryCount =
                jdbc.queryForObject(
                        """
                                SELECT COUNT(*)
                                FROM appointment_status_history
                                WHERE tenant_id = ?
                                  AND appointment_id = ?
                                  AND new_status = 'CANCELLED'
                                """,
                        Integer.class,
                        primary.tenant(),
                        before.id()
                );

        assertThat(cancellationHistoryCount)
                .isZero();

        Integer cancellationAuditCount =
                jdbc.queryForObject(
                        """
                                SELECT COUNT(*)
                                FROM booking_policy_override_audit
                                WHERE tenant_id = ?
                                  AND booking_id = ?
                                  AND operation = 'CANCEL'
                                """,
                        Integer.class,
                        primary.tenant(),
                        before.id()
                );

        assertThat(cancellationAuditCount)
                .isZero();
    }

    private Instant databaseNow() {

        OffsetDateTime result =
                jdbc.queryForObject(
                        "SELECT clock_timestamp()",
                        OffsetDateTime.class
                );

        return Objects.requireNonNull(result)
                .toInstant();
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

            Instant now =
                    databaseNow();

            if (now.isAfter(deadline)) {

                return;
            }

            long elapsed =
                    System.nanoTime() - startedAt;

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

    private Booking persistedBooking(UUID bookingId) {

        return bookingRepository.findById(
                primary.tenant(),
                bookingId
        ).orElseThrow();
    }

    private void setConfirmedBooking(UUID bookingId) {

        int updated = jdbc.update(
                """
                        UPDATE appointments
                        SET status = 'CONFIRMED',
                            updated_at = clock_timestamp()
                        WHERE tenant_id = ?
                          AND id = ?
                          AND status = 'PENDING_CONFIRMATION'
                        """,
                primary.tenant(),
                bookingId
        );

        assertThat(updated)
                .isEqualTo(1);

        assertThat(
                persistedBooking(bookingId).status()
        ).isEqualTo(
                BookingStatus.CONFIRMED
        );
    }

    private List<Map<String, Object>> persistedHistory(UUID bookingId) {

        return jdbc.queryForList(
                """
                        SELECT *
                        FROM appointment_status_history
                        WHERE tenant_id = ?
                          AND appointment_id = ?
                        ORDER BY changed_at, id
                        """,
                primary.tenant(),
                bookingId
        );
    }

    private void assertAdministrativeCancellationRejectedAtBoundary(
            Booking before,
            Instant deadline,
            int minimumNoticeHours,
            boolean overrideRequested
    ) throws Exception {

        UUID bookingId =
                before.id();

        List<Map<String, Object>> historyBefore =
                persistedHistory(bookingId);

        BookingRepositoryPort repositorySpy =
                AopTestUtils.getUltimateTargetObject(
                        bookingRepository
                );

        AtomicBoolean reachedSql =
                new AtomicBoolean(false);

        AtomicBoolean rejectedByDatabase =
                new AtomicBoolean(false);

        String reason = overrideRequested
                ? "Cancelamento excepcional autorizado"
                : null;

        try {

            doAnswer(invocation -> {

                reachedSql.set(true);

                Instant beforeWaiting =
                        databaseNow();

                assertThat(beforeWaiting)
                        .as("Prazo valido apos a validacao Java")
                        .isBefore(deadline);

                awaitSqlBoundary(deadline);

                Instant afterWaiting =
                        databaseNow();

                assertThat(afterWaiting)
                        .as("Prazo ultrapassado antes do UPDATE")
                        .isAfter(deadline);

                @SuppressWarnings("unchecked")
                Optional<Instant> result =
                        (Optional<Instant>)
                                invocation.callRealMethod();

                assertThat(result)
                        .as("O PostgreSQL deve rejeitar a transicao")
                        .isEmpty();

                rejectedByDatabase.set(true);

                return result;

            }).when(repositorySpy).cancelIfAllowed(
                    primary.tenant(),
                    bookingId,
                    before.status(),
                    minimumNoticeHours
            );

            mvc.perform(
                    cancelRequest(
                            primary,
                            bookingId,
                            overrideRequested,
                            reason
                    )
            ).andExpect(
                    status().isConflict()
            );

            assertThat(reachedSql.get())
                    .as("A validacao Java deve alcancar o SQL")
                    .isTrue();

            assertThat(rejectedByDatabase.get())
                    .as("A rejeicao deve ocorrer no PostgreSQL")
                    .isTrue();

            verify(repositorySpy, times(1))
                    .cancelIfAllowed(
                            primary.tenant(),
                            bookingId,
                            before.status(),
                            minimumNoticeHours
                    );

            assertAdministrativeCancellationUnchanged(
                    before,
                    historyBefore
            );

        } finally {

            reset(repositorySpy);
        }
    }

    private void assertCancellationOverrideAudit(
            UUID bookingId,
            String expectedReason
    ) {

        assertThat(
                count(
                        "booking_policy_override_audit",
                        primary.tenant()
                )
        ).isEqualTo(1);

        Integer matchingAuditCount =
                jdbc.queryForObject(
                        """
                                SELECT COUNT(*)
                                FROM booking_policy_override_audit
                                WHERE tenant_id = ?
                                  AND booking_id = ?
                                  AND actor_user_id = ?
                                  AND operation = 'CANCEL'
                                  AND reason = ?
                                """,
                        Integer.class,
                        primary.tenant(),
                        bookingId,
                        primary.user(),
                        expectedReason
                );

        assertThat(matchingAuditCount)
                .as("Deve existir exatamente uma auditoria "
                        + "do cancelamento excepcional autorizado")
                .isEqualTo(1);
    }

    private void assertAdministrativeCancellationUnchanged(
            Booking before,
            List<Map<String, Object>> historyBefore
    ) {

        Booking after =
                persistedBooking(before.id());

        assertThat(after)
                .isEqualTo(before);

        assertThat(
                persistedHistory(before.id())
        ).containsExactlyElementsOf(
                historyBefore
        );

        Integer cancellationHistoryCount =
                jdbc.queryForObject(
                        """
                                SELECT COUNT(*)
                                FROM appointment_status_history
                                WHERE tenant_id = ?
                                  AND appointment_id = ?
                                  AND new_status = 'CANCELLED'
                                """,
                        Integer.class,
                        primary.tenant(),
                        before.id()
                );

        assertThat(cancellationHistoryCount)
                .isZero();

        assertThat(
                count(
                        "booking_policy_override_audit",
                        primary.tenant()
                )
        ).isZero();
    }

    private void allowOverride(Fixture f) {
        jdbc.update("INSERT INTO access_user_overrides(user_id,tenant_id,permission_code,effect) " +
                        "VALUES (?,?,'tenant.bookings.policy.override','ALLOW')",
                f.user(), f.tenant());
    }

    private MockHttpServletRequestBuilder overrideRequest(
            Fixture f, String key, String reason) throws Exception {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("customerId", f.customer());
        data.put("professionalId", f.professional());
        data.put("serviceId", f.service());
        data.put("start", f.start());
        data.put("customerMessage", "Agendamento com exceção");
        data.put("overrideRequested", true);
        data.put("overrideReason", reason);
        return post("/api/v1/bookings")
                .with(identity(f))
                .header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(data));
    }

    private MockHttpServletRequestBuilder request(
            Fixture f, String key, String message) throws Exception {
        return post("/api/v1/bookings")
                .with(identity(f))
                .header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body(f, message));
    }

    private String body(Fixture f, String message) throws Exception {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("customerId", f.customer());
        data.put("professionalId", f.professional());
        data.put("serviceId", f.service());
        data.put("start", f.start());
        data.put("customerMessage", message);
        return objectMapper.writeValueAsString(data);
    }

    private org.springframework.test.web.servlet.request.RequestPostProcessor identity(Fixture f) {
        return jwt().jwt(token -> token.subject(f.user().toString())
                .claim("tenant_id", f.tenant().toString()));
    }

    private void assertCounts(Fixture f, int bookings, int history, int idempotency) {
        assertEquals(bookings, count("appointments", f.tenant()));
        assertEquals(history, count("appointment_status_history", f.tenant()));
        assertEquals(idempotency, count("booking_idempotency", f.tenant()));
    }

    private int count(String table, UUID tenant) {
        // Nomes de tabela constantes e internos aos testes.
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE tenant_id = ?",
                Integer.class, tenant);
    }

    private Fixture fixture() {
        UUID tenant = UUID.randomUUID();
        UUID user = UUID.randomUUID();
        UUID customer = UUID.randomUUID();
        UUID professional = UUID.randomUUID();
        UUID service = UUID.randomUUID();
        UUID category = UUID.randomUUID();
        LocalDate date = LocalDate.now(ZoneId.of("America/Sao_Paulo")).plusDays(7);
        Instant start = date.atTime(14, 0).atZone(ZoneId.of("America/Sao_Paulo")).toInstant();
        Fixture f = new Fixture(tenant, user, customer, professional, service, start);
        fixtures.add(f);
        Timestamp now = Timestamp.from(Instant.now());
        jdbc.update("INSERT INTO tenants(id,name,slug) VALUES (?,?,?)",
                tenant, "SpaFlow HTTP Idempotency", "http-idempotency-" + tenant);
        jdbc.update("INSERT INTO users(id,email,password_hash,full_name,status) VALUES (?,?,?,?,'ACTIVE')",
                user, "idempotency-" + user + "@example.test", "test-only", "Idempotency User");
        jdbc.update("INSERT INTO tenant_memberships(tenant_id,user_id,role,status) VALUES (?,?,'TENANT_STAFF','ACTIVE')",
                tenant, user);
        jdbc.update("INSERT INTO access_user_overrides(user_id,tenant_id,permission_code,effect) VALUES (?,?,'tenant.bookings.create','ALLOW')",
                user, tenant);
        jdbc.update("INSERT INTO customers(id,tenant_id,full_name,phone) VALUES (?,?,?,?)",
                customer, tenant, "Cliente Teste", "119" + customer.toString().replace("-", "").substring(0, 8));
        jdbc.update("INSERT INTO service_categories(id,tenant_id,name,active,created_at,updated_at) VALUES (?,?,?,TRUE,?,?)",
                category, tenant, "Massagens", now, now);
        jdbc.update("INSERT INTO spa_services(id,tenant_id,category_id,name,duration_minutes,price,status,created_at,updated_at) VALUES (?,?,?,?,?,?,?,?,?)",
                service, tenant, category, "Massagem Relaxante", 60, new BigDecimal("150.00"), "ACTIVE", now, now);
        jdbc.update("INSERT INTO professionals(id,tenant_id,full_name,status,created_at,updated_at) VALUES (?,?,?,'ACTIVE',?,?)",
                professional, tenant, "Profissional Teste", now, now);
        jdbc.update("INSERT INTO professional_services(tenant_id,professional_id,service_id,created_at) VALUES (?,?,?,?)",
                tenant, professional, service, now);
        for (UUID owner : new UUID[]{null, professional}) {
            jdbc.update("INSERT INTO availability_weekly_hours(id,tenant_id,professional_id,day_of_week,start_time,end_time) VALUES (?,?,?,?,?,?)",
                    UUID.randomUUID(), tenant, owner, date.getDayOfWeek().getValue(),
                    Time.valueOf("08:00:00"), Time.valueOf("20:00:00"));
        }
        return f;
    }


    private void allowManage(Fixture f) {
        jdbc.update("""
                INSERT INTO access_user_overrides(
                    user_id, tenant_id, permission_code, effect
                )
                VALUES (?, ?, 'tenant.bookings.manage', 'ALLOW')
                """, f.user(), f.tenant());
    }

    private UUID createBookingForCancellation(Fixture f)
            throws Exception {

        String response = mvc.perform(
                        request(
                                f,
                                "cancel-setup-" + UUID.randomUUID(),
                                "Agendamento para teste de cancelamento"
                        )
                )
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();

        return UUID.fromString(
                objectMapper.readTree(response)
                        .get("id")
                        .stringValue()
        );
    }

    private void moveBookingStart(UUID bookingId, Instant start) {
        Timestamp startAt = Timestamp.from(start);
        Timestamp endAt = Timestamp.from(
                start.plus(60, java.time.temporal.ChronoUnit.MINUTES)
        );

        jdbc.update("""
                        UPDATE appointments
                        SET start_at = ?,
                            end_at = ?,
                            occupied_start_at = ?,
                            occupied_end_at = ?
                        WHERE id = ?
                        """,
                startAt, endAt, startAt, endAt, bookingId);
    }

    private MockHttpServletRequestBuilder cancelRequest(
            Fixture f,
            UUID bookingId,
            boolean overrideRequested,
            String reason
    ) throws Exception {

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("overrideRequested", overrideRequested);
        data.put("overrideReason", reason);

        return patch("/api/v1/bookings/{id}/cancel", bookingId)
                .with(identity(f))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(data));
    }

    private String bookingStatus(UUID bookingId) {
        return jdbc.queryForObject(
                "SELECT status FROM appointments WHERE id = ?",
                String.class,
                bookingId
        );
    }

    private UUID createBookingForReschedule(Fixture f)
            throws Exception {

        return createBookingForCancellation(f);
    }

    private Instant availableRescheduleStart(Fixture f) {

        return f.start().plusSeconds(2 * 3600);
    }

    private MockHttpServletRequestBuilder rescheduleRequest(
            Fixture f,
            UUID bookingId,
            Instant requestedStart,
            boolean overrideRequested,
            String overrideReason
    ) throws Exception {

        Map<String, Object> data = new LinkedHashMap<>();

        data.put("start", requestedStart);
        data.put("reason", "Cliente solicitou reagendamento");
        data.put("overrideRequested", overrideRequested);
        data.put("overrideReason", overrideReason);

        return patch(
                "/api/v1/bookings/{id}/reschedule",
                bookingId
        )
                .with(identity(f))
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(data));
    }

    private Instant persistedBookingStart(UUID bookingId) {

        Timestamp timestamp = jdbc.queryForObject("""
                        SELECT start_at
                        FROM appointments
                        WHERE id = ?
                        """,
                Timestamp.class,
                bookingId
        );

        return java.util.Objects.requireNonNull(timestamp)
                .toInstant();
    }

    private void assertAdministrativeCancellationHistory(
            Fixture fixture,
            UUID bookingId
    ) {

        Integer matchingHistory = jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                        FROM appointment_status_history h
                        JOIN appointments a
                          ON a.tenant_id = h.tenant_id
                         AND a.id = h.appointment_id
                        WHERE h.tenant_id = ?
                          AND h.appointment_id = ?
                          AND a.status = 'CANCELLED'
                          AND h.new_status = 'CANCELLED'
                          AND h.previous_status IN (
                              'PENDING_CONFIRMATION',
                              'CONFIRMED'
                          )
                          AND h.actor_type = 'ADMIN_USER'
                          AND h.changed_by = ?
                          AND h.actor_customer_id IS NULL
                          AND h.changed_at = a.updated_at
                        """,
                Integer.class,
                fixture.tenant(),
                bookingId,
                fixture.user()
        );

        assertEquals(1, matchingHistory);

        Integer totalCancellationHistory = jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                        FROM appointment_status_history
                        WHERE tenant_id = ?
                          AND appointment_id = ?
                          AND new_status = 'CANCELLED'
                        """,
                Integer.class,
                fixture.tenant(),
                bookingId
        );

        assertEquals(1, totalCancellationHistory);
    }

    private void setAdministrativeCancellationPendingExpiration(
            UUID bookingId,
            Instant expiration
    ) {

        Instant expectedExpiration =
                expiration.truncatedTo(
                        ChronoUnit.MICROS
                );

        int updated = jdbc.update(
                """
                        UPDATE appointments
                           SET expires_at = ?,
                               updated_at = clock_timestamp()
                         WHERE tenant_id = ?
                           AND id = ?
                           AND status = 'PENDING_CONFIRMATION'
                        """,
                Timestamp.from(expectedExpiration),
                primary.tenant(),
                bookingId
        );

        assertThat(updated)
                .isEqualTo(1);

        Booking persisted =
                persistedBooking(bookingId);

        assertThat(persisted.status())
                .isEqualTo(
                        BookingStatus.PENDING_CONFIRMATION
                );

        assertThat(persisted.expiresAt())
                .isEqualTo(expectedExpiration);
    }

    private void assertAdministrativeCancellationWithDatabaseClock(
            Booking before,
            boolean overrideRequested,
            String overrideReason
    ) throws Exception {

        UUID bookingId =
                before.id();

        List<Map<String, Object>> historyBefore =
                persistedHistory(bookingId);

        Instant simulatedJvmTime =
                mutableClock.instant();

        Instant lowerBound =
                databaseNow();

        try {

            mvc.perform(
                            cancelRequest(
                                    primary,
                                    bookingId,
                                    overrideRequested,
                                    overrideReason
                            )
                    )
                    .andExpect(status().isOk())
                    .andExpect(
                            jsonPath("$.status")
                                    .value("CANCELLED")
                    );

            Instant upperBound =
                    databaseNow();

            Booking after =
                    persistedBooking(bookingId);

            assertThat(after.status())
                    .isEqualTo(
                            BookingStatus.CANCELLED
                    );

            // Somente status e updatedAt podem mudar.
            assertThat(after)
                    .usingRecursiveComparison()
                    .ignoringFields(
                            "status",
                            "updatedAt"
                    )
                    .isEqualTo(before);

            // O timestamp deve pertencer ao intervalo
            // real observado no PostgreSQL.
            assertThat(after.updatedAt())
                    .isBetween(
                            lowerBound,
                            upperBound
                    );

            assertThat(after.updatedAt())
                    .isNotEqualTo(simulatedJvmTime);

            assertThat(after.updatedAt())
                    .isBefore(before.start());

            assertThat(
                    after.updatedAt().getNano() % 1000
            ).isZero();

            assertThat(after.scheduleRevision())
                    .isEqualTo(
                            before.scheduleRevision()
                    );

            if (before.status()
                    == BookingStatus.PENDING_CONFIRMATION) {

                assertThat(before.expiresAt())
                        .isNotNull();

                assertThat(after.updatedAt())
                        .isBefore(before.expiresAt());
            }

            List<Map<String, Object>> historyAfter =
                    persistedHistory(bookingId);

            assertThat(historyAfter)
                    .hasSize(historyBefore.size() + 1)
                    .containsAll(historyBefore);

            // Reutiliza as verificacoes existentes:
            // ator administrativo, usuario, tenant,
            // transicao unica e timestamp consistente.
            assertAdministrativeCancellationHistory(
                    primary,
                    bookingId
            );

            if (overrideRequested) {

                assertCancellationOverrideAudit(
                        bookingId,
                        overrideReason
                );

            } else {

                assertThat(
                        count(
                                "booking_policy_override_audit",
                                primary.tenant()
                        )
                ).isZero();
            }

        } finally {

            mutableClock.reset();
        }
    }

    private void assertAdministrativeCancellationRejectedWithDatabaseClock(
            Booking before,
            boolean overrideRequested,
            String overrideReason
    ) throws Exception {

        UUID bookingId =
                before.id();

        List<Map<String, Object>> historyBefore =
                persistedHistory(bookingId);

        try {

            mvc.perform(
                            cancelRequest(
                                    primary,
                                    bookingId,
                                    overrideRequested,
                                    overrideReason
                            )
                    )
                    .andExpect(status().isConflict());

            assertAdministrativeLockCancellationUnchanged(
                    before,
                    historyBefore
            );

            Booking after =
                    persistedBooking(bookingId);

            assertThat(after)
                    .usingRecursiveComparison()
                    .isEqualTo(before);

            assertThat(after.scheduleRevision())
                    .isEqualTo(
                            before.scheduleRevision()
                    );

            assertThat(after.updatedAt())
                    .isEqualTo(
                            before.updatedAt()
                    );

            assertThat(after.expiresAt())
                    .isEqualTo(
                            before.expiresAt()
                    );

        } finally {

            mutableClock.reset();
        }
    }
}
