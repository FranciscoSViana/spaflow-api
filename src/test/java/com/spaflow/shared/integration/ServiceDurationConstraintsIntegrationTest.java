package com.spaflow.shared.integration;

import com.spaflow.shared.support.TestJwtKeys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.postgresql.util.PSQLException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

@SpringBootTest
@Testcontainers
@DirtiesContext(
        classMode = DirtiesContext.ClassMode.AFTER_CLASS
)
class ServiceDurationConstraintsIntegrationTest {

    private static final BigDecimal PRICE = new BigDecimal("150.00");

    @Container
    static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:17-alpine")
                    .withDatabaseName("spaflow_test")
                    .withUsername("spaflow")
                    .withPassword("spaflow");

    @DynamicPropertySource
    static void configureProperties(
            DynamicPropertyRegistry registry
    ) {

        registry.add(
                "spring.datasource.url",
                POSTGRES::getJdbcUrl
        );

        registry.add(
                "spring.datasource.username",
                POSTGRES::getUsername
        );

        registry.add(
                "spring.datasource.password",
                POSTGRES::getPassword
        );

        registry.add(
                "spring.flyway.enabled",
                () -> true
        );

        registry.add(
                "spring.jpa.hibernate.ddl-auto",
                () -> "validate"
        );

        registry.add(
                "spring.task.scheduling.enabled",
                () -> false
        );

        TestJwtKeys.register(registry);
    }

    @Autowired
    private JdbcTemplate jdbc;

    private UUID tenantId;

    private UUID categoryId;

    private UUID customerId;

    private UUID professionalId;

    private UUID serviceId;

    @BeforeEach
    void setUp() {

        tenantId = UUID.randomUUID();
        categoryId = UUID.randomUUID();
        customerId = UUID.randomUUID();
        professionalId = UUID.randomUUID();
        serviceId = UUID.randomUUID();

        Timestamp now = Timestamp.from(Instant.now());

        jdbc.update("""
                        INSERT INTO tenants (
                            id,
                            name,
                            slug
                        )
                        VALUES (?, ?, ?)
                        """,
                tenantId,
                "SpaFlow Duration Constraints",
                "duration-constraints-" + tenantId
        );

        jdbc.update("""
                        INSERT INTO service_categories (
                            id,
                            tenant_id,
                            name,
                            active,
                            created_at,
                            updated_at
                        )
                        VALUES (?, ?, ?, TRUE, ?, ?)
                        """,
                categoryId,
                tenantId,
                "Massagens",
                now,
                now
        );

        jdbc.update("""
                        INSERT INTO customers (
                            id,
                            tenant_id,
                            full_name,
                            phone
                        )
                        VALUES (?, ?, ?, ?)
                        """,
                customerId,
                tenantId,
                "Cliente Teste",
                "11912345678"
        );

        jdbc.update("""
                        INSERT INTO professionals (
                            id,
                            tenant_id,
                            full_name,
                            status,
                            created_at,
                            updated_at
                        )
                        VALUES (?, ?, ?, 'ACTIVE', ?, ?)
                        """,
                professionalId,
                tenantId,
                "Profissional Teste",
                now,
                now
        );

        insertService(
                serviceId,
                60,
                0,
                0
        );
    }

    // =========================================================
    // MIGRATION
    // =========================================================

    @Test
    void shouldHaveAppliedMigrationV036() {

        Boolean applied = jdbc.queryForObject("""
                        SELECT success
                        FROM flyway_schema_history
                        WHERE version = '036'
                        """,
                Boolean.class
        );

        assertThat(applied).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "ck_spa_services_duration",
            "ck_spa_services_buffer_before",
            "ck_spa_services_buffer_after",
            "ck_professional_services_duration",
            "ck_appointments_duration"
    })
    void shouldHaveValidatedCheckConstraint(
            String constraintName
    ) {

        Boolean validated = jdbc.queryForObject("""
                        SELECT convalidated
                        FROM pg_constraint
                        WHERE conname = ?
                          AND contype = 'c'
                          AND connamespace = 'public'::regnamespace
                        """,
                Boolean.class,
                constraintName
        );

        assertThat(validated).isTrue();
    }

    // =========================================================
    // SPA SERVICE - DURATION
    // =========================================================

    @ParameterizedTest
    @ValueSource(ints = {
            5,
            6,
            60,
            240,
            479,
            480
    })
    void shouldAcceptValidServiceDuration(
            int duration
    ) {

        UUID id = UUID.randomUUID();

        insertService(
                id,
                duration,
                0,
                0
        );

        Integer persisted = jdbc.queryForObject("""
                        SELECT duration_minutes
                        FROM spa_services
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                Integer.class,
                tenantId,
                id
        );

        assertThat(persisted)
                .isEqualTo(duration);
    }

    @ParameterizedTest
    @ValueSource(ints = {
            Integer.MIN_VALUE,
            -1,
            0,
            1,
            4,
            481,
            1440,
            Integer.MAX_VALUE
    })
    void shouldRejectInvalidServiceDuration(
            int duration
    ) {

        assertCheckViolation(
                "ck_spa_services_duration",
                () -> insertService(
                        UUID.randomUUID(),
                        duration,
                        0,
                        0
                )
        );
    }

    // =========================================================
    // SPA SERVICE - BUFFERS
    // =========================================================

    @ParameterizedTest
    @ValueSource(ints = {
            0,
            1,
            120,
            239,
            240
    })
    void shouldAcceptValidServiceBuffers(
            int buffer
    ) {

        UUID id = UUID.randomUUID();

        insertService(
                id,
                60,
                buffer,
                buffer
        );

        Integer total = jdbc.queryForObject("""
                        SELECT buffer_before_minutes
                             + buffer_after_minutes
                        FROM spa_services
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                Integer.class,
                tenantId,
                id
        );

        assertThat(total)
                .isEqualTo(buffer * 2);
    }

    @ParameterizedTest
    @ValueSource(ints = {
            Integer.MIN_VALUE,
            -1,
            241,
            Integer.MAX_VALUE
    })
    void shouldRejectInvalidServiceBufferBefore(
            int buffer
    ) {

        assertCheckViolation(
                "ck_spa_services_buffer_before",
                () -> insertService(
                        UUID.randomUUID(),
                        60,
                        buffer,
                        0
                )
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {
            Integer.MIN_VALUE,
            -1,
            241,
            Integer.MAX_VALUE
    })
    void shouldRejectInvalidServiceBufferAfter(
            int buffer
    ) {

        assertCheckViolation(
                "ck_spa_services_buffer_after",
                () -> insertService(
                        UUID.randomUUID(),
                        60,
                        0,
                        buffer
                )
        );
    }

    @Test
    void shouldAcceptMaximumServiceOccupation() {

        UUID id = UUID.randomUUID();

        insertService(
                id,
                480,
                240,
                240
        );

        Integer total = jdbc.queryForObject("""
                        SELECT duration_minutes
                             + buffer_before_minutes
                             + buffer_after_minutes
                        FROM spa_services
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                Integer.class,
                tenantId,
                id
        );

        assertThat(total)
                .isEqualTo(960);
    }

    // =========================================================
    // PROFESSIONAL SERVICE - CUSTOM DURATION
    // =========================================================

    @ParameterizedTest
    @NullSource
    @ValueSource(ints = {
            5,
            6,
            60,
            240,
            479,
            480
    })
    void shouldAcceptValidCustomDuration(
            Integer duration
    ) {

        insertProfessionalService(duration);

        Integer persisted = jdbc.queryForObject("""
                        SELECT custom_duration_minutes
                        FROM professional_services
                        WHERE tenant_id = ?
                          AND professional_id = ?
                          AND service_id = ?
                        """,
                Integer.class,
                tenantId,
                professionalId,
                serviceId
        );

        assertThat(persisted)
                .isEqualTo(duration);
    }

    @ParameterizedTest
    @ValueSource(ints = {
            Integer.MIN_VALUE,
            -1,
            0,
            1,
            4,
            481,
            1440,
            Integer.MAX_VALUE
    })
    void shouldRejectInvalidCustomDuration(
            int duration
    ) {

        assertCheckViolation(
                "ck_professional_services_duration",
                () -> insertProfessionalService(duration)
        );
    }

    // =========================================================
    // APPOINTMENT - SNAPSHOT DURATION
    // =========================================================

    @ParameterizedTest
    @ValueSource(ints = {
            5,
            6,
            60,
            240,
            479,
            480
    })
    void shouldAcceptValidBookingSnapshotDuration(
            int duration
    ) {

        UUID bookingId = insertAppointment(
                duration,
                0,
                0
        );

        Integer persisted = jdbc.queryForObject("""
                        SELECT duration_minutes_snapshot
                        FROM appointments
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                Integer.class,
                tenantId,
                bookingId
        );

        assertThat(persisted)
                .isEqualTo(duration);
    }

    @ParameterizedTest
    @ValueSource(ints = {
            Integer.MIN_VALUE,
            -1,
            0,
            1,
            4,
            481,
            1440,
            Integer.MAX_VALUE
    })
    void shouldRejectInvalidBookingSnapshotDuration(
            int duration
    ) {

        assertCheckViolation(
                "ck_appointments_duration",
                () -> insertAppointment(
                        duration,
                        0,
                        0
                )
        );
    }

    // =========================================================
    // APPOINTMENT - SNAPSHOT BUFFERS
    // =========================================================

    @ParameterizedTest
    @ValueSource(ints = {
            0,
            1,
            120,
            239,
            240
    })
    void shouldAcceptValidBookingSnapshotBuffers(
            int buffer
    ) {

        UUID bookingId = insertAppointment(
                60,
                buffer,
                buffer
        );

        Integer total = jdbc.queryForObject("""
                        SELECT buffer_before_minutes_snapshot
                             + buffer_after_minutes_snapshot
                        FROM appointments
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                Integer.class,
                tenantId,
                bookingId
        );

        assertThat(total)
                .isEqualTo(buffer * 2);
    }

    @ParameterizedTest
    @ValueSource(ints = {
            Integer.MIN_VALUE,
            -1,
            241,
            Integer.MAX_VALUE
    })
    void shouldRejectInvalidBookingBufferBefore(
            int buffer
    ) {

        assertCheckViolation(
                "ck_appointments_duration",
                () -> insertAppointment(
                        60,
                        buffer,
                        0
                )
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {
            Integer.MIN_VALUE,
            -1,
            241,
            Integer.MAX_VALUE
    })
    void shouldRejectInvalidBookingBufferAfter(
            int buffer
    ) {

        assertCheckViolation(
                "ck_appointments_duration",
                () -> insertAppointment(
                        60,
                        0,
                        buffer
                )
        );
    }

    @Test
    void shouldAcceptMaximumBookingOccupation() {

        UUID bookingId = insertAppointment(
                480,
                240,
                240
        );

        Long occupiedMinutes = jdbc.queryForObject("""
                        SELECT CAST(
                            EXTRACT(
                                EPOCH FROM (
                                    occupied_end_at
                                    - occupied_start_at
                                )
                            ) / 60 AS BIGINT
                        )
                        FROM appointments
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                Long.class,
                tenantId,
                bookingId
        );

        assertThat(occupiedMinutes)
                .isEqualTo(960L);
    }

    // =========================================================
    // UPDATE PROTECTION
    // =========================================================

    @Test
    void shouldRejectInvalidServiceDurationUpdate() {

        assertCheckViolation(
                "ck_spa_services_duration",
                () -> jdbc.update("""
                                UPDATE spa_services
                                SET duration_minutes = 481
                                WHERE tenant_id = ?
                                  AND id = ?
                                """,
                        tenantId,
                        serviceId
                )
        );

        Integer persisted = jdbc.queryForObject("""
                        SELECT duration_minutes
                        FROM spa_services
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                Integer.class,
                tenantId,
                serviceId
        );

        assertThat(persisted)
                .isEqualTo(60);
    }

    @Test
    void shouldRejectInvalidCustomDurationUpdate() {

        insertProfessionalService(60);

        assertCheckViolation(
                "ck_professional_services_duration",
                () -> jdbc.update("""
                                UPDATE professional_services
                                SET custom_duration_minutes = 481
                                WHERE tenant_id = ?
                                  AND professional_id = ?
                                  AND service_id = ?
                                """,
                        tenantId,
                        professionalId,
                        serviceId
                )
        );

        Integer persisted = jdbc.queryForObject("""
                        SELECT custom_duration_minutes
                        FROM professional_services
                        WHERE tenant_id = ?
                          AND professional_id = ?
                          AND service_id = ?
                        """,
                Integer.class,
                tenantId,
                professionalId,
                serviceId
        );

        assertThat(persisted)
                .isEqualTo(60);
    }

    @Test
    void shouldRejectInvalidBookingDurationUpdate() {

        UUID bookingId = insertAppointment(
                60,
                0,
                0
        );

        assertCheckViolation(
                "ck_appointments_duration",
                () -> jdbc.update("""
                                UPDATE appointments
                                SET duration_minutes_snapshot = 481
                                WHERE tenant_id = ?
                                  AND id = ?
                                """,
                        tenantId,
                        bookingId
                )
        );

        Integer persisted = jdbc.queryForObject("""
                        SELECT duration_minutes_snapshot
                        FROM appointments
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                Integer.class,
                tenantId,
                bookingId
        );

        assertThat(persisted)
                .isEqualTo(60);
    }

    @Test
    void shouldRejectInvalidBookingBufferBeforeUpdate() {

        UUID bookingId = insertAppointment(
                60,
                0,
                0
        );

        assertCheckViolation(
                "ck_appointments_duration",
                () -> jdbc.update("""
                                UPDATE appointments
                                SET buffer_before_minutes_snapshot = 241
                                WHERE tenant_id = ?
                                  AND id = ?
                                """,
                        tenantId,
                        bookingId
                )
        );

        Integer persisted = jdbc.queryForObject("""
                        SELECT buffer_before_minutes_snapshot
                        FROM appointments
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                Integer.class,
                tenantId,
                bookingId
        );

        assertThat(persisted)
                .isZero();
    }

    @Test
    void shouldRejectInvalidBookingBufferAfterUpdate() {

        UUID bookingId = insertAppointment(
                60,
                0,
                0
        );

        assertCheckViolation(
                "ck_appointments_duration",
                () -> jdbc.update("""
                                UPDATE appointments
                                SET buffer_after_minutes_snapshot = 241
                                WHERE tenant_id = ?
                                  AND id = ?
                                """,
                        tenantId,
                        bookingId
                )
        );

        Integer persisted = jdbc.queryForObject("""
                        SELECT buffer_after_minutes_snapshot
                        FROM appointments
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                Integer.class,
                tenantId,
                bookingId
        );

        assertThat(persisted)
                .isZero();
    }

    // =========================================================
    // SQL FIXTURES
    // =========================================================

    private void insertService(
            UUID id,
            int duration,
            int bufferBefore,
            int bufferAfter
    ) {

        Timestamp now = Timestamp.from(Instant.now());

        jdbc.update("""
                        INSERT INTO spa_services (
                            id,
                            tenant_id,
                            category_id,
                            name,
                            duration_minutes,
                            buffer_before_minutes,
                            buffer_after_minutes,
                            price,
                            status,
                            created_at,
                            updated_at
                        )
                        VALUES (
                            ?, ?, ?, ?, ?, ?, ?, ?,
                            'ACTIVE', ?, ?
                        )
                        """,
                id,
                tenantId,
                categoryId,
                "Serviço-" + id,
                duration,
                bufferBefore,
                bufferAfter,
                PRICE,
                now,
                now
        );
    }

    private void insertProfessionalService(
            Integer customDuration
    ) {

        jdbc.update("""
                        INSERT INTO professional_services (
                            tenant_id,
                            professional_id,
                            service_id,
                            custom_duration_minutes,
                            created_at
                        )
                        VALUES (?, ?, ?, ?, ?)
                        """,
                tenantId,
                professionalId,
                serviceId,
                customDuration,
                Timestamp.from(Instant.now())
        );
    }

    private UUID insertAppointment(
            int duration,
            int bufferBefore,
            int bufferAfter
    ) {

        UUID bookingId = UUID.randomUUID();

        Instant now = Instant.now();

        Instant start = now.plus(
                7,
                ChronoUnit.DAYS
        );

        /*
         * Para valores inválidos, mantemos os timestamps
         * estruturalmente válidos.
         *
         * Isso garante que o PostgreSQL rejeite a operação
         * pela constraint de duração, e não pela constraint
         * de integridade dos intervalos.
         */

        int safeDuration =
                duration >= 5 && duration <= 480
                        ? duration
                        : 60;

        int safeBufferBefore =
                bufferBefore >= 0 && bufferBefore <= 240
                        ? bufferBefore
                        : 0;

        int safeBufferAfter =
                bufferAfter >= 0 && bufferAfter <= 240
                        ? bufferAfter
                        : 0;

        Instant end = start.plus(
                safeDuration,
                ChronoUnit.MINUTES
        );

        Instant occupiedStart = start.minus(
                safeBufferBefore,
                ChronoUnit.MINUTES
        );

        Instant occupiedEnd = end.plus(
                safeBufferAfter,
                ChronoUnit.MINUTES
        );

        jdbc.update("""
                        INSERT INTO appointments (
                            id,
                            tenant_id,
                            customer_id,
                            professional_id,
                            service_id,
                            start_at,
                            end_at,
                            occupied_start_at,
                            occupied_end_at,
                            status,
                            service_name_snapshot,
                            duration_minutes_snapshot,
                            buffer_before_minutes_snapshot,
                            buffer_after_minutes_snapshot,
                            price_snapshot,
                            created_at,
                            updated_at,
                            schedule_revision
                        )
                        VALUES (
                            ?, ?, ?, ?, ?, ?, ?, ?, ?,
                            'CONFIRMED',
                            ?, ?, ?, ?, ?, ?, ?, 0
                        )
                        """,
                bookingId,
                tenantId,
                customerId,
                professionalId,
                serviceId,
                Timestamp.from(start),
                Timestamp.from(end),
                Timestamp.from(occupiedStart),
                Timestamp.from(occupiedEnd),
                "Massagem Relaxante",
                duration,
                bufferBefore,
                bufferAfter,
                PRICE,
                Timestamp.from(now),
                Timestamp.from(now)
        );

        return bookingId;
    }

    // =========================================================
    // ASSERTIONS
    // =========================================================

    private void assertCheckViolation(
            String expectedConstraint,
            Runnable operation
    ) {

        Throwable failure = catchThrowable(
                operation::run
        );

        assertThat(failure)
                .isInstanceOf(
                        DataIntegrityViolationException.class
                );

        Throwable current = failure;

        while (
                current != null
                        && !(current instanceof PSQLException)
        ) {
            current = current.getCause();
        }

        assertThat(current)
                .isInstanceOf(PSQLException.class);

        PSQLException postgresException =
                (PSQLException) current;

        assertThat(postgresException.getSQLState())
                .isEqualTo("23514");

        assertThat(
                postgresException.getServerErrorMessage()
        ).isNotNull();

        assertThat(
                postgresException
                        .getServerErrorMessage()
                        .getConstraint()
        ).isEqualTo(expectedConstraint);
    }
}
