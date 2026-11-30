package com.spaflow.booking.application.usecase;

import com.spaflow.availability.application.usecase.AvailabilityApplicationService;
import com.spaflow.booking.application.port.out.BookingRepositoryPort;
import com.spaflow.booking.application.port.out.PublicBookingAccessTokenRepositoryPort;
import com.spaflow.booking.domain.model.Booking;
import com.spaflow.booking.domain.model.PublicBookingAccessToken;
import com.spaflow.booking.support.PublicBookingIntegrationTestSupport;
import com.spaflow.professional.application.usecase.ProfessionalApplicationService;
import com.spaflow.service.application.port.in.ManageServiceCatalogUseCase;
import com.spaflow.service.domain.model.SpaService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalTime;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@TestPropertySource(properties = {
        "spaflow.security.rate-limit.policies[BOOKING_ACCESS_RESCHEDULE_IP].limit=30",
        "spaflow.security.rate-limit.policies[BOOKING_ACCESS_RESCHEDULE_IP].window=PT1H",
        "spaflow.security.rate-limit.policies[BOOKING_ACCESS_RESCHEDULE_BOOKING].limit=20",
        "spaflow.security.rate-limit.policies[BOOKING_ACCESS_RESCHEDULE_BOOKING].window=PT1H"
})
class PublicBookingBufferRescheduleIntegrationTest extends PublicBookingIntegrationTestSupport {

    @Autowired
    private BookingRepositoryPort bookings;

    @Autowired
    private PublicBookingAccessTokenRepositoryPort tokens;

    @Autowired
    private PublicBookingAccessTokenCryptoService crypto;

    @Autowired
    private ManageServiceCatalogUseCase catalog;

    @Autowired
    private ProfessionalApplicationService professionals;

    @Autowired
    private AvailabilityApplicationService availability;

    // =========================================================
    // REAGENDAMENTO E SNAPSHOTS
    // =========================================================

    @Test
    void shouldReschedulePublicBookingWithBothBuffers()
            throws Exception {

        Scenario scenario = prepareScenario(10, 15);

        Instant target = atTime(
                scenario.fixture(),
                LocalTime.of(16, 0)
        );

        rescheduleSuccessfully(
                scenario,
                target,
                UUID.randomUUID()
        );

        assertRescheduled(scenario, target);
    }

    @Test
    void shouldPreserveOriginalBuffersAfterCatalogUpdate()
            throws Exception {

        Scenario scenario = prepareScenario(10, 15);

        configureBuffers(
                scenario.fixture(),
                30,
                45
        );

        Instant target = atTime(
                scenario.fixture(),
                LocalTime.of(16, 0)
        );

        rescheduleSuccessfully(
                scenario,
                target,
                UUID.randomUUID()
        );

        assertRescheduled(scenario, target);

        Booking persisted = reload(scenario);

        assertThat(persisted.bufferBeforeMinutesSnapshot())
                .isEqualTo(10);

        assertThat(persisted.bufferAfterMinutesSnapshot())
                .isEqualTo(15);
    }

    @Test
    void shouldPreserveOriginalProfessionalCustomization()
            throws Exception {

        Fixture fixture = createFixture();

        configureBuffers(fixture, 10, 15);

        configureProfessionalService(
                fixture,
                new BigDecimal("220.00"),
                90
        );

        Scenario scenario = createScenario(fixture);

        assertThat(scenario.original().durationMinutesSnapshot())
                .isEqualTo(90);

        assertThat(scenario.original().priceSnapshot())
                .isEqualByComparingTo("220.00");

        configureProfessionalService(
                fixture,
                new BigDecimal("300.00"),
                120
        );

        Instant target = atTime(
                fixture,
                LocalTime.of(16, 0)
        );

        rescheduleSuccessfully(
                scenario,
                target,
                UUID.randomUUID()
        );

        assertRescheduled(scenario, target);

        Booking persisted = reload(scenario);

        assertThat(persisted.durationMinutesSnapshot())
                .isEqualTo(90);

        assertThat(persisted.priceSnapshot())
                .isEqualByComparingTo("220.00");
    }

    // =========================================================
    // CONFLITOS COM BUFFERS
    // =========================================================

    @Test
    void shouldRejectConflictOnlyWithBufferBefore()
            throws Exception {

        Scenario scenario = prepareScenario(15, 0);

        Instant target = atTime(
                scenario.fixture(),
                LocalTime.of(16, 0)
        );

        addBlock(
                scenario.fixture(),
                target.minusSeconds(15 * 60L),
                target
        );

        assertRejected(scenario, target, 409);
    }

    @Test
    void shouldRejectConflictOnlyWithBufferAfter()
            throws Exception {

        Scenario scenario = prepareScenario(0, 15);

        Instant target = atTime(
                scenario.fixture(),
                LocalTime.of(16, 0)
        );

        Instant serviceEnd = target.plusSeconds(60 * 60L);

        addBlock(
                scenario.fixture(),
                serviceEnd,
                serviceEnd.plusSeconds(15 * 60L)
        );

        assertRejected(scenario, target, 409);
    }

    // =========================================================
    // LIMITES DO EXPEDIENTE
    // =========================================================

    @Test
    void shouldRejectBufferBeforeOutsideWorkingHours()
            throws Exception {

        Scenario scenario = prepareScenario(15, 0);

        // O expediente começa às 08:00.
        // O intervalo operacional começaria às 07:45.

        Instant target = atTime(
                scenario.fixture(),
                LocalTime.of(8, 0)
        );

        assertRejected(scenario, target, 409);
    }

    @Test
    void shouldRejectBufferAfterOutsideWorkingHours()
            throws Exception {

        Scenario scenario = prepareScenario(0, 15);

        // Atendimento: 19:00 até 20:00.
        // Buffer posterior: 20:00 até 20:15.
        // O expediente termina às 20:00.

        Instant target = atTime(
                scenario.fixture(),
                LocalTime.of(19, 0)
        );

        assertRejected(scenario, target, 409);
    }

    // =========================================================
    // EXCLUSÃO DO PRÓPRIO AGENDAMENTO
    // =========================================================

    @Test
    void shouldAllowOverlapWithOwnPreviousOccupiedInterval()
            throws Exception {

        Scenario scenario = prepareScenario(10, 15);

        Instant target = scenario.original()
                .start()
                .plusSeconds(15 * 60L);

        assertThat(target)
                .isBefore(scenario.original().occupiedEnd());

        rescheduleSuccessfully(
                scenario,
                target,
                UUID.randomUUID()
        );

        assertRescheduled(scenario, target);
    }

    // =========================================================
    // IDEMPOTÊNCIA
    // =========================================================

    @Test
    void shouldReplayIdenticalRequestWithoutDuplicatingHistory()
            throws Exception {

        Scenario scenario = prepareScenario(10, 15);

        UUID key = UUID.randomUUID();

        Instant target = atTime(
                scenario.fixture(),
                LocalTime.of(16, 0)
        );

        rescheduleSuccessfully(scenario, target, key);

        Booking afterFirstRequest = reload(scenario);

        reschedule(
                scenario,
                target,
                key,
                scenario.token()
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.replayed").value(true))
                .andExpect(jsonPath("$.scheduleRevision")
                        .value(scenario.original()
                                .scheduleRevision() + 1));

        assertThat(reload(scenario))
                .isEqualTo(afterFirstRequest);

        assertRescheduled(scenario, target);
    }

    @Test
    void shouldRejectSameIdempotencyKeyWithDifferentTarget()
            throws Exception {

        Scenario scenario = prepareScenario(10, 15);

        UUID key = UUID.randomUUID();

        Instant firstTarget = atTime(
                scenario.fixture(),
                LocalTime.of(16, 0)
        );

        Instant secondTarget = atTime(
                scenario.fixture(),
                LocalTime.of(18, 0)
        );

        rescheduleSuccessfully(
                scenario,
                firstTarget,
                key
        );

        Booking afterFirstRequest = reload(scenario);

        reschedule(
                scenario,
                secondTarget,
                key,
                scenario.token()
        )
                .andExpect(status().isConflict());

        assertThat(reload(scenario))
                .isEqualTo(afterFirstRequest);

        assertRescheduled(scenario, firstTarget);
    }

    // =========================================================
    // ISOLAMENTO MULTI-TENANT
    // =========================================================

    @Test
    void shouldRejectAccessTokenFromAnotherTenant()
            throws Exception {

        Scenario tenantA = prepareScenario(10, 15);

        Scenario tenantB = prepareScenario(20, 30);

        Instant target = atTime(
                tenantA.fixture(),
                LocalTime.of(16, 0)
        );

        assertThat(tenantA.fixture().tenantId())
                .isNotEqualTo(tenantB.fixture().tenantId());

        reschedule(
                tenantA,
                target,
                UUID.randomUUID(),
                tenantB.token()
        )
                .andExpect(status().isUnauthorized());

        assertUnchanged(tenantA);
        assertUnchanged(tenantB);
    }

    // =========================================================
    // HELPERS — PREPARAÇÃO DOS CENÁRIOS
    // =========================================================

    private Scenario prepareScenario(
            int before,
            int after
    ) throws Exception {

        Fixture fixture = createFixture();

        configureBuffers(fixture, before, after);

        return createScenario(fixture);
    }

    private Scenario createScenario(
            Fixture fixture
    ) throws Exception {

        PublicBookingFixture publicBooking =
                createPublicBooking(fixture);

        int updated = jdbc.update(
                """
                        UPDATE appointments
                           SET status = 'CONFIRMED',
                               updated_at = clock_timestamp()
                         WHERE tenant_id = ?
                           AND id = ?
                           AND status = 'PENDING_CONFIRMATION'
                        """,
                publicBooking.tenantId(),
                publicBooking.bookingId()
        );

        assertThat(updated).isEqualTo(1);

        Booking original = bookings.findById(
                publicBooking.tenantId(),
                publicBooking.bookingId()
        ).orElseThrow();

        String token = issueToken(original);

        assertThat(original.scheduleRevision()).isZero();

        return new Scenario(
                fixture,
                original,
                token
        );
    }

    private String issueToken(Booking booking) {

        String rawToken = crypto.generateToken();

        Instant now = Instant.now();

        PublicBookingAccessToken accessToken =
                new PublicBookingAccessToken(
                        UUID.randomUUID(),
                        booking.tenantId(),
                        booking.id(),
                        crypto.hashToken(rawToken),
                        now.minusSeconds(1),
                        now.plusSeconds(1800),
                        null
                );

        transactions.executeWithoutResult(
                transaction -> tokens.save(accessToken)
        );

        return rawToken;
    }

    // =========================================================
    // HELPERS — REQUISIÇÕES HTTP
    // =========================================================

    private ResultActions reschedule(
            Scenario scenario,
            Instant target,
            UUID key,
            String token
    ) throws Exception {

        String body = mapper.writeValueAsString(
                Map.of(
                        "expectedStart",
                        scenario.original().start(),

                        "expectedScheduleRevision",
                        scenario.original().scheduleRevision(),

                        "start",
                        target,

                        "reason",
                        "Reagendamento público com buffers"
                )
        );

        return mvc.perform(
                post(
                        "/api/v1/public/{slug}/bookings/"
                                + "{bookingId}/reschedule",
                        scenario.fixture().slug(),
                        scenario.original().id()
                )
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                "Bearer " + token
                        )
                        .header(
                                "Idempotency-Key",
                                key.toString()
                        )
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body)
                        .with(request -> {

                            request.setRemoteAddr(
                                    "192.0.2.130"
                            );

                            return request;
                        })
        );
    }

    private void rescheduleSuccessfully(
            Scenario scenario,
            Instant target,
            UUID key
    ) throws Exception {

        reschedule(
                scenario,
                target,
                key,
                scenario.token()
        )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bookingId")
                        .value(scenario.original().id().toString()))
                .andExpect(jsonPath("$.status")
                        .value("CONFIRMED"))
                .andExpect(jsonPath("$.replayed")
                        .value(false))
                .andExpect(jsonPath("$.scheduleRevision")
                        .value(scenario.original()
                                .scheduleRevision() + 1));
    }

    // =========================================================
    // HELPERS — CATÁLOGO E DISPONIBILIDADE
    // =========================================================

    private void configureBuffers(
            Fixture fixture,
            int before,
            int after
    ) {

        SpaService current = catalog.getService(
                fixture.tenantId(),
                fixture.serviceId()
        );

        catalog.updateService(
                current.tenantId(),
                current.id(),
                current.categoryId(),
                current.name(),
                current.description(),
                current.durationMinutes(),
                before,
                after,
                current.price()
        );
    }

    private void configureProfessionalService(
            Fixture fixture,
            BigDecimal price,
            Integer duration
    ) {

        professionals.removeService(
                fixture.tenantId(),
                fixture.professionalId(),
                fixture.serviceId()
        );

        professionals.assignService(
                fixture.tenantId(),
                fixture.professionalId(),
                fixture.serviceId(),
                price,
                duration
        );
    }

    private void addBlock(
            Fixture fixture,
            Instant start,
            Instant end
    ) {

        availability.addBlock(
                fixture.tenantId(),
                fixture.professionalId(),
                start,
                end,
                "Bloqueio para teste público com buffers"
        );
    }

    private Instant atTime(
            Fixture fixture,
            LocalTime time
    ) {

        return fixture.start()
                .atZone(ZONE)
                .toLocalDate()
                .atTime(time)
                .atZone(ZONE)
                .toInstant();
    }

    // =========================================================
    // HELPERS — PERSISTÊNCIA E VALIDAÇÕES
    // =========================================================

    private Booking reload(Scenario scenario) {

        return bookings.findById(
                scenario.original().tenantId(),
                scenario.original().id()
        ).orElseThrow();
    }

    private void assertRescheduled(
            Scenario scenario,
            Instant expectedStart
    ) {

        Booking original = scenario.original();

        Booking persisted = reload(scenario);

        Instant expectedEnd = expectedStart.plusSeconds(
                original.durationMinutesSnapshot() * 60L
        );

        Instant expectedOccupiedStart =
                expectedStart.minusSeconds(
                        original.bufferBeforeMinutesSnapshot() * 60L
                );

        Instant expectedOccupiedEnd =
                expectedEnd.plusSeconds(
                        original.bufferAfterMinutesSnapshot() * 60L
                );

        assertThat(persisted.start())
                .isEqualTo(expectedStart);

        assertThat(persisted.end())
                .isEqualTo(expectedEnd);

        assertThat(persisted.occupiedStart())
                .isEqualTo(expectedOccupiedStart);

        assertThat(persisted.occupiedEnd())
                .isEqualTo(expectedOccupiedEnd);

        assertThat(persisted.scheduleRevision())
                .isEqualTo(original.scheduleRevision() + 1);

        assertThat(persisted.updatedAt())
                .isAfterOrEqualTo(original.updatedAt());

        assertSnapshotPreserved(original, persisted);

        assertThat(historyCount(scenario)).isEqualTo(1);

        assertThat(idempotencyCount(scenario)).isEqualTo(1);

        assertThat(resultRevision(scenario))
                .isEqualTo(persisted.scheduleRevision());

        assertThat(historyActorType(scenario))
                .isEqualTo("PUBLIC_CUSTOMER");
    }

    private void assertSnapshotPreserved(
            Booking original,
            Booking current
    ) {

        assertThat(current.id())
                .isEqualTo(original.id());

        assertThat(current.tenantId())
                .isEqualTo(original.tenantId());

        assertThat(current.customerId())
                .isEqualTo(original.customerId());

        assertThat(current.professionalId())
                .isEqualTo(original.professionalId());

        assertThat(current.serviceId())
                .isEqualTo(original.serviceId());

        assertThat(current.status())
                .isEqualTo(original.status());

        assertThat(current.serviceNameSnapshot())
                .isEqualTo(original.serviceNameSnapshot());

        assertThat(current.durationMinutesSnapshot())
                .isEqualTo(original.durationMinutesSnapshot());

        assertThat(current.bufferBeforeMinutesSnapshot())
                .isEqualTo(original.bufferBeforeMinutesSnapshot());

        assertThat(current.bufferAfterMinutesSnapshot())
                .isEqualTo(original.bufferAfterMinutesSnapshot());

        assertThat(current.priceSnapshot())
                .isEqualByComparingTo(original.priceSnapshot());

        assertThat(current.customerMessage())
                .isEqualTo(original.customerMessage());

        assertThat(current.expiresAt())
                .isEqualTo(original.expiresAt());

        assertThat(current.createdAt())
                .isEqualTo(original.createdAt());
    }

    private void assertRejected(
            Scenario scenario,
            Instant target,
            int expectedStatus
    ) throws Exception {

        reschedule(
                scenario,
                target,
                UUID.randomUUID(),
                scenario.token()
        )
                .andExpect(status().is(expectedStatus));

        assertUnchanged(scenario);
    }

    private void assertUnchanged(Scenario scenario) {

        assertThat(reload(scenario))
                .isEqualTo(scenario.original());

        assertThat(historyCount(scenario)).isZero();

        assertThat(idempotencyCount(scenario)).isZero();
    }

    private long historyCount(Scenario scenario) {

        return jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                          FROM appointment_reschedule_history
                         WHERE tenant_id = ?
                           AND appointment_id = ?
                        """,
                Long.class,
                scenario.original().tenantId(),
                scenario.original().id()
        );
    }

    private long idempotencyCount(Scenario scenario) {

        return jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                          FROM public_booking_reschedule_idempotency
                         WHERE tenant_id = ?
                           AND booking_id = ?
                        """,
                Long.class,
                scenario.original().tenantId(),
                scenario.original().id()
        );
    }

    private long resultRevision(Scenario scenario) {

        return jdbc.queryForObject(
                """
                        SELECT result_schedule_revision
                          FROM public_booking_reschedule_idempotency
                         WHERE tenant_id = ?
                           AND booking_id = ?
                        """,
                Long.class,
                scenario.original().tenantId(),
                scenario.original().id()
        );
    }

    private String historyActorType(Scenario scenario) {

        return jdbc.queryForObject(
                """
                        SELECT actor_type
                          FROM appointment_reschedule_history
                         WHERE tenant_id = ?
                           AND appointment_id = ?
                        """,
                String.class,
                scenario.original().tenantId(),
                scenario.original().id()
        );
    }

    private record Scenario(
            Fixture fixture,
            Booking original,
            String token
    ) {
    }
}
