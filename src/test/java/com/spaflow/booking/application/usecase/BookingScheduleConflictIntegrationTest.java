package com.spaflow.booking.application.usecase;

import com.spaflow.booking.application.port.out.BookingRepositoryPort;
import com.spaflow.booking.domain.exception.BookingConflictException;
import com.spaflow.booking.domain.model.Booking;
import com.spaflow.booking.support.ScheduleConcurrencyTestSupport;
import com.spaflow.shared.application.port.out.ScheduleLockPort;
import com.spaflow.shared.support.TestJwtKeys;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.sql.Time;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
@SpringBootTest(properties = "spaflow.booking.expiration.enabled=false")
@DirtiesContext(
        classMode = DirtiesContext.ClassMode.AFTER_CLASS
)
class BookingScheduleConflictIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17");

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);

        TestJwtKeys.register(registry);
    }

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private CreateBookingUseCase createBooking;

    @Autowired
    private RescheduleBookingUseCase rescheduleBooking;

    @Autowired
    private BookingRepositoryPort bookingRepository;

    @Autowired
    private ScheduleLockPort scheduleLock;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private final List<UUID> tenants = new ArrayList<>();
    private UUID tenantId;
    private UUID customerId;
    private UUID professionalId;
    private UUID serviceId;
    private UUID changedBy;
    private Instant requestedStart;
    private UUID bookingId;

    @BeforeEach
    void setUp() {
        tenantId = UUID.randomUUID();
        customerId = UUID.randomUUID();
        professionalId = UUID.randomUUID();
        serviceId = UUID.randomUUID();
        changedBy = UUID.randomUUID();
        LocalDate date = LocalDate.now(ZoneId.of("America/Sao_Paulo")).plusDays(7);
        requestedStart = date.atTime(14, 0).atZone(ZoneId.of("America/Sao_Paulo")).toInstant();
        insertFixtures(tenantId, customerId, professionalId, serviceId, date);
        bookingId = createBooking.execute(tenantId, customerId, professionalId, serviceId,
                requestedStart, "Reserva original", null).id();
    }

    @AfterEach
    void cleanUp() {
        for (UUID tenant : tenants) {
            jdbc.update("DELETE FROM appointment_status_history WHERE tenant_id = ?", tenant);
            jdbc.update("DELETE FROM appointment_reschedule_history WHERE tenant_id = ?", tenant);
            jdbc.update("DELETE FROM appointments WHERE tenant_id = ?", tenant);
            jdbc.update("DELETE FROM availability_blocks WHERE tenant_id = ?", tenant);
            jdbc.update("DELETE FROM availability_weekly_hours WHERE tenant_id = ?", tenant);
            jdbc.update("DELETE FROM professional_services WHERE tenant_id = ?", tenant);
            jdbc.update("DELETE FROM professionals WHERE tenant_id = ?", tenant);
            jdbc.update("DELETE FROM spa_services WHERE tenant_id = ?", tenant);
            jdbc.update("DELETE FROM service_categories WHERE tenant_id = ?", tenant);
            jdbc.update("DELETE FROM customers WHERE tenant_id = ?", tenant);
            jdbc.update("DELETE FROM tenant_settings WHERE tenant_id = ?", tenant);
            jdbc.update("DELETE FROM tenants WHERE id = ?", tenant);
        }
        tenants.clear();
    }

    @Test
    void shouldRescheduleAndWriteExactlyOneHistory() {
        Instant target = requestedStart.plusSeconds(3600);
        Booking result = rescheduleBooking.execute(tenantId, bookingId, target,
                changedBy, "Solicitacao do cliente");
        assertEquals(target, result.start());
        assertEquals(target, persisted().start());
        assertEquals(1, count("appointment_reschedule_history", tenantId));
        assertEquals(1, count("appointment_status_history", tenantId));
    }

    @Test
    void shouldRejectOccupiedTargetWithoutChangingScheduleOrHistory() {
        Instant target = requestedStart.plusSeconds(3600);
        createBooking.execute(tenantId, customerId, professionalId, serviceId,
                target, null, null);
        assertThrows(BookingConflictException.class,
                () -> rescheduleBooking.execute(tenantId, bookingId, target, changedBy, "Conflito"));
        assertEquals(requestedStart, persisted().start());
        assertEquals(0, count("appointment_reschedule_history", tenantId));
    }

    @Test
    void staleCompareAndSwapMustNotOverwriteNewSchedule() {
        Booking before = persisted();
        Instant firstTarget = requestedStart.plusSeconds(3600);
        Instant staleTarget = requestedStart.plusSeconds(7200);
        rescheduleBooking.execute(tenantId, bookingId, firstTarget, changedBy, "Primeira alteracao");

        boolean staleWrite = bookingRepository.updateScheduleIfCurrent(
                tenantId,
                bookingId,
                before.status(),
                before.start(),
                before.updatedAt(),
                before.scheduleRevision(),
                staleTarget,
                staleTarget.plusSeconds(3600),
                staleTarget,
                staleTarget.plusSeconds(3600),
                Instant.now());

        assertFalse(staleWrite);
        assertEquals(firstTarget, persisted().start());
        assertEquals(1, count("appointment_reschedule_history", tenantId));
    }

    @Test
    void concurrentReschedulesMustHaveOneWinnerAndOneHistory()
            throws Exception {

        Instant targetA = requestedStart.plusSeconds(3600);

        Instant targetB = requestedStart.plusSeconds(7200);

        Booking original = persisted();

        var results =
                ScheduleConcurrencyTestSupport.executeCompetingOperations(
                        tenantId,
                        scheduleLock,
                        transactionManager,
                        jdbc,
                        () -> attemptReschedule(targetA),
                        () -> attemptReschedule(targetB)
                );

        Instant outcomeA = results.first();

        Instant outcomeB = results.second();

        assertTrue(
                (outcomeA != null) ^ (outcomeB != null),
                "Somente um reagendamento concorrente pode vencer."
        );

        Instant winningStart = outcomeA != null
                ? outcomeA
                : outcomeB;

        Booking persisted = persisted();

        assertAll(
                () -> assertEquals(
                        winningStart,
                        persisted.start()
                ),
                () -> assertEquals(
                        original.scheduleRevision() + 1,
                        persisted.scheduleRevision()
                ),
                () -> assertEquals(
                        original.status(),
                        persisted.status()
                ),
                () -> assertEquals(
                        original.durationMinutesSnapshot(),
                        persisted.durationMinutesSnapshot()
                ),
                () -> assertEquals(
                        original.customerId(),
                        persisted.customerId()
                ),
                () -> assertEquals(
                        original.professionalId(),
                        persisted.professionalId()
                ),
                () -> assertEquals(
                        original.serviceId(),
                        persisted.serviceId()
                )
        );

        assertEquals(
                1,
                count("appointment_reschedule_history", tenantId),
                "Somente um histórico de reagendamento deve existir."
        );

        assertEquals(
                1,
                count("appointments", tenantId)
        );

        assertEquals(
                1,
                count("appointment_status_history", tenantId)
        );
    }

    @Test
    void jdbcScheduleUpdateMustTranslatePostgresExclusionViolationAndPreserveData() {
        Instant occupiedTarget = requestedStart.plusSeconds(3600);
        Booking other = createBooking.execute(tenantId, customerId, professionalId,
                serviceId, occupiedTarget, "Reserva concorrente", null);
        Booking original = persisted();
        Instant now = Instant.now();

        BookingConflictException conflict = assertThrows(BookingConflictException.class,
                () -> bookingRepository.updateScheduleIfCurrent(
                        tenantId,
                        bookingId,
                        original.status(),
                        original.start(),
                        original.updatedAt(),
                        original.scheduleRevision(),
                        occupiedTarget,
                        occupiedTarget.plusSeconds(3600),
                        occupiedTarget,
                        occupiedTarget.plusSeconds(3600),
                        now
                ));

        assertTrue(conflict.getMessage().contains("agendamento"));
        assertEquals(original.start(), persisted().start());
        assertEquals(occupiedTarget,
                bookingRepository.findById(tenantId, other.id()).orElseThrow().start());
        assertEquals(0, count("appointment_reschedule_history", tenantId));
        assertEquals(2, count("appointments", tenantId));
    }

    private Instant attemptReschedule(Instant target) {

        try {

            return rescheduleBooking.execute(
                    tenantId,
                    bookingId,
                    target,
                    changedBy,
                    "Reagendamento concorrente"
            ).start();

        } catch (BookingConflictException expected) {

            return null;
        }
    }

    private Booking persisted() {
        return bookingRepository.findById(tenantId, bookingId).orElseThrow();
    }

    private int count(String table, UUID tenant) {
        // Table names are fixed, internal test constants (never user input).
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE tenant_id = ?",
                Integer.class, tenant);
    }

    private void insertFixtures(UUID tenant, UUID customer, UUID professional,
                                UUID service, LocalDate date) {
        tenants.add(tenant);
        UUID category = UUID.randomUUID();
        Timestamp now = Timestamp.from(Instant.now());
        jdbc.update("INSERT INTO tenants (id, name, slug) VALUES (?, ?, ?)",
                tenant, "SpaFlow Create Integration", "create-integration-" + tenant);
        jdbc.update("INSERT INTO customers (id, tenant_id, full_name, phone) VALUES (?, ?, ?, ?)",
                customer, tenant, "Cliente Teste", "119" + customer.toString().replace("-", "").substring(0, 8));
        jdbc.update("""
                INSERT INTO service_categories(id,tenant_id,name,active,created_at,updated_at)
                VALUES (?,?,?,TRUE,?,?)
                """, category, tenant, "Massagens", now, now);
        jdbc.update("""
                        INSERT INTO spa_services(id,tenant_id,category_id,name,duration_minutes,price,status,created_at,updated_at)
                        VALUES (?,?,?,?,?,?,?,?,?)
                        """, service, tenant, category, "Massagem Relaxante", 60,
                new BigDecimal("150.00"), "ACTIVE", now, now);
        jdbc.update("""
                INSERT INTO professionals(id,tenant_id,full_name,status,created_at,updated_at)
                VALUES (?,?,?,'ACTIVE',?,?)
                """, professional, tenant, "Profissional Teste", now, now);
        jdbc.update("""
                INSERT INTO professional_services(tenant_id,professional_id,service_id,created_at)
                VALUES (?,?,?,?)
                """, tenant, professional, service, now);
        for (UUID owner : new UUID[]{null, professional}) {
            jdbc.update("""
                            INSERT INTO availability_weekly_hours
                              (id,tenant_id,professional_id,day_of_week,start_time,end_time)
                            VALUES (?,?,?,?,?,?)
                            """, UUID.randomUUID(), tenant, owner, date.getDayOfWeek().getValue(),
                    Time.valueOf("08:00:00"), Time.valueOf("20:00:00"));
        }
    }
}
