package com.spaflow.availability.adapter.out.persistence;

import com.spaflow.booking.support.PublicBookingIntegrationTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.PessimisticLockingFailureException;

import java.sql.SQLException;
import java.sql.Time;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

class AvailabilityIntegrityIntegrationTest extends PublicBookingIntegrationTestSupport {

    private static final int MONDAY = 1;
    private static final int TUESDAY = 2;

    private static final String EXCLUSION_VIOLATION = "23P01";
    private static final String FOREIGN_KEY_VIOLATION = "23503";
    private static final String DEADLOCK_DETECTED = "40P01";
    private static final int MAX_CONCURRENT_INSERT_ATTEMPTS = 3;

    private Fixture fixture;

    @BeforeEach
    void prepareAvailability() {

        fixture = createFixture();

        jdbc.update("""
                        DELETE FROM availability_weekly_hours
                        WHERE tenant_id = ?
                        """,
                fixture.tenantId()
        );
    }

    // ========================================================
    // INT-01 - Consecutive spa hours
    // ========================================================

    @Test
    void shouldAllowConsecutiveSpaHours() {

        insertHours(
                fixture.tenantId(),
                null,
                MONDAY,
                "08:00:00",
                "12:00:00"
        );

        insertHours(
                fixture.tenantId(),
                null,
                MONDAY,
                "12:00:00",
                "18:00:00"
        );

        assertThat(countHours(fixture.tenantId()))
                .isEqualTo(2);
    }

    // ========================================================
    // INT-02 - Overlapping spa hours
    // ========================================================

    @Test
    void shouldRejectOverlappingSpaHours() {

        insertHours(
                fixture.tenantId(),
                null,
                MONDAY,
                "08:00:00",
                "12:00:00"
        );

        assertDatabaseViolation(
                () -> insertHours(
                        fixture.tenantId(),
                        null,
                        MONDAY,
                        "10:00:00",
                        "14:00:00"
                ),
                EXCLUSION_VIOLATION,
                "ex_weekly_hours_spa_overlap"
        );

        assertThat(countHours(fixture.tenantId()))
                .isEqualTo(1);
    }

    // ========================================================
    // INT-03 - Consecutive professional hours
    // ========================================================

    @Test
    void shouldAllowConsecutiveProfessionalHours() {

        insertHours(
                fixture.tenantId(),
                fixture.professionalId(),
                MONDAY,
                "08:00:00",
                "12:00:00"
        );

        insertHours(
                fixture.tenantId(),
                fixture.professionalId(),
                MONDAY,
                "12:00:00",
                "18:00:00"
        );

        assertThat(countHours(fixture.tenantId()))
                .isEqualTo(2);
    }

    // ========================================================
    // INT-04 - Overlapping professional hours
    // ========================================================

    @Test
    void shouldRejectOverlappingProfessionalHours() {

        insertHours(
                fixture.tenantId(),
                fixture.professionalId(),
                MONDAY,
                "08:00:00",
                "12:00:00"
        );

        assertDatabaseViolation(
                () -> insertHours(
                        fixture.tenantId(),
                        fixture.professionalId(),
                        MONDAY,
                        "10:00:00",
                        "14:00:00"
                ),
                EXCLUSION_VIOLATION,
                "ex_weekly_hours_professional_overlap"
        );

        assertThat(countHours(fixture.tenantId()))
                .isEqualTo(1);
    }

    // ========================================================
    // INT-05 - Different weekdays
    // ========================================================

    @Test
    void shouldAllowSameHoursOnDifferentDays() {

        insertHours(
                fixture.tenantId(),
                null,
                MONDAY,
                "08:00:00",
                "12:00:00"
        );

        insertHours(
                fixture.tenantId(),
                null,
                TUESDAY,
                "08:00:00",
                "12:00:00"
        );

        assertThat(countHours(fixture.tenantId()))
                .isEqualTo(2);
    }

    // ========================================================
    // INT-06 - Different tenants
    // ========================================================

    @Test
    void shouldAllowSameHoursForDifferentTenants() {

        Fixture anotherTenant = createFixture();

        jdbc.update("""
                        DELETE FROM availability_weekly_hours
                        WHERE tenant_id = ?
                        """,
                anotherTenant.tenantId()
        );

        insertHours(
                fixture.tenantId(),
                null,
                MONDAY,
                "08:00:00",
                "12:00:00"
        );

        insertHours(
                anotherTenant.tenantId(),
                null,
                MONDAY,
                "08:00:00",
                "12:00:00"
        );

        assertThat(countHours(fixture.tenantId()))
                .isEqualTo(1);

        assertThat(countHours(anotherTenant.tenantId()))
                .isEqualTo(1);
    }

    // ========================================================
    // INT-07 - Different professionals
    // ========================================================

    @Test
    void shouldAllowSameHoursForDifferentProfessionals() {

        UUID anotherProfessional =
                createProfessional(fixture.tenantId());

        insertHours(
                fixture.tenantId(),
                fixture.professionalId(),
                MONDAY,
                "08:00:00",
                "12:00:00"
        );

        insertHours(
                fixture.tenantId(),
                anotherProfessional,
                MONDAY,
                "08:00:00",
                "12:00:00"
        );

        assertThat(countHours(fixture.tenantId()))
                .isEqualTo(2);
    }

    // ========================================================
    // INT-08 - Spa and professional scopes
    // ========================================================

    @Test
    void shouldAllowOverlapBetweenSpaAndProfessional() {

        insertHours(
                fixture.tenantId(),
                null,
                MONDAY,
                "08:00:00",
                "18:00:00"
        );

        insertHours(
                fixture.tenantId(),
                fixture.professionalId(),
                MONDAY,
                "09:00:00",
                "17:00:00"
        );

        assertThat(countHours(fixture.tenantId()))
                .isEqualTo(2);
    }

    // ========================================================
    // INT-09 - Cross-tenant weekly hours
    // ========================================================

    @Test
    void shouldRejectProfessionalFromAnotherTenantInHours() {

        Fixture anotherTenant = createFixture();

        assertDatabaseViolation(
                () -> insertHours(
                        fixture.tenantId(),
                        anotherTenant.professionalId(),
                        MONDAY,
                        "08:00:00",
                        "12:00:00"
                ),
                FOREIGN_KEY_VIOLATION,
                "fk_weekly_hours_tenant_professional"
        );

        assertThat(countHours(fixture.tenantId()))
                .isZero();
    }

    // ========================================================
    // INT-10 - Cross-tenant time blocks
    // ========================================================

    @Test
    void shouldRejectProfessionalFromAnotherTenantInBlock() {

        Fixture anotherTenant = createFixture();

        Instant start = fixture.start();

        assertDatabaseViolation(
                () -> insertBlock(
                        fixture.tenantId(),
                        anotherTenant.professionalId(),
                        start,
                        start.plusSeconds(3600)
                ),
                FOREIGN_KEY_VIOLATION,
                "fk_blocks_tenant_professional"
        );

        assertThat(countBlocks(fixture.tenantId()))
                .isZero();
    }

    // ========================================================
    // INT-11 - General spa block
    // ========================================================

    @Test
    void shouldAllowSpaBlockWithoutProfessional() {

        Instant start = fixture.start();

        insertBlock(
                fixture.tenantId(),
                null,
                start,
                start.plusSeconds(3600)
        );

        assertThat(countBlocks(fixture.tenantId()))
                .isEqualTo(1);
    }

    // ========================================================
    // INT-12 - Conflicting update
    // ========================================================

    @Test
    void shouldRejectUpdateThatCreatesOverlap() {

        insertHours(
                fixture.tenantId(),
                fixture.professionalId(),
                MONDAY,
                "08:00:00",
                "12:00:00"
        );

        UUID secondId = insertHours(
                fixture.tenantId(),
                fixture.professionalId(),
                MONDAY,
                "13:00:00",
                "18:00:00"
        );

        assertDatabaseViolation(
                () -> jdbc.update("""
                                UPDATE availability_weekly_hours
                                SET start_time = ?
                                WHERE tenant_id = ?
                                  AND id = ?
                                """,
                        Time.valueOf("11:00:00"),
                        fixture.tenantId(),
                        secondId
                ),
                EXCLUSION_VIOLATION,
                "ex_weekly_hours_professional_overlap"
        );

        Time persistedStart = jdbc.queryForObject("""
                        SELECT start_time
                        FROM availability_weekly_hours
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                Time.class,
                fixture.tenantId(),
                secondId
        );

        assertThat(persistedStart)
                .isEqualTo(Time.valueOf("13:00:00"));

        assertThat(countHours(fixture.tenantId()))
                .isEqualTo(2);
    }

    // ========================================================
    // INT-13 and INT-14 - Concurrent insertions
    // ========================================================

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void shouldAllowOnlyOneConcurrentOverlappingInsertion(
            boolean professionalScope
    ) throws Exception {

        UUID professionalId = professionalScope
                ? fixture.professionalId()
                : null;

        String expectedConstraint = professionalScope
                ? "ex_weekly_hours_professional_overlap"
                : "ex_weekly_hours_spa_overlap";

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch release = new CountDownLatch(1);

        try (ExecutorService executor =
                     Executors.newFixedThreadPool(2)) {

            Future<Boolean> first = executor.submit(
                    concurrentInsertion(
                            professionalId,
                            "08:00:00",
                            "12:00:00",
                            expectedConstraint,
                            ready,
                            release
                    )
            );

            Future<Boolean> second = executor.submit(
                    concurrentInsertion(
                            professionalId,
                            "10:00:00",
                            "14:00:00",
                            expectedConstraint,
                            ready,
                            release
                    )
            );

            try {

                assertThat(
                        ready.await(10, TimeUnit.SECONDS)
                ).isTrue();

            } finally {

                release.countDown();
            }

            boolean firstSucceeded =
                    first.get(30, TimeUnit.SECONDS);

            boolean secondSucceeded =
                    second.get(30, TimeUnit.SECONDS);

            assertThat(firstSucceeded)
                    .isNotEqualTo(secondSucceeded);

        } finally {

            release.countDown();
        }

        assertThat(countHours(fixture.tenantId()))
                .isEqualTo(1);
    }

    // ========================================================
    // INT-15 - Legitimate overlapping blocks
    // ========================================================

    @Test
    void shouldAllowOverlappingTimeBlocks() {

        Instant start = fixture.start();

        insertBlock(
                fixture.tenantId(),
                fixture.professionalId(),
                start,
                start.plusSeconds(7200)
        );

        insertBlock(
                fixture.tenantId(),
                fixture.professionalId(),
                start.plusSeconds(3600),
                start.plusSeconds(10800)
        );

        assertThat(countBlocks(fixture.tenantId()))
                .isEqualTo(2);
    }

    // ========================================================
    // Helpers
    // ========================================================

    private UUID insertHours(
            UUID tenantId,
            UUID professionalId,
            int dayOfWeek,
            String start,
            String end
    ) {

        UUID id = UUID.randomUUID();

        jdbc.update("""
                        INSERT INTO availability_weekly_hours (
                            id,
                            tenant_id,
                            professional_id,
                            day_of_week,
                            start_time,
                            end_time
                        )
                        VALUES (?, ?, ?, ?, ?, ?)
                        """,
                id,
                tenantId,
                professionalId,
                dayOfWeek,
                Time.valueOf(start),
                Time.valueOf(end)
        );

        return id;
    }

    private UUID insertBlock(
            UUID tenantId,
            UUID professionalId,
            Instant start,
            Instant end
    ) {

        UUID id = UUID.randomUUID();

        jdbc.update("""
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
                id,
                tenantId,
                professionalId,
                Timestamp.from(start),
                Timestamp.from(end),
                "Bloqueio de teste"
        );

        return id;
    }

    private UUID createProfessional(UUID tenantId) {

        UUID id = UUID.randomUUID();

        Timestamp now = Timestamp.from(Instant.now());

        jdbc.update("""
                        INSERT INTO professionals (
                            id,
                            tenant_id,
                            full_name,
                            status,
                            public_visible,
                            created_at,
                            updated_at
                        )
                        VALUES (?, ?, ?, 'ACTIVE', TRUE, ?, ?)
                        """,
                id,
                tenantId,
                "Segundo profissional de teste",
                now,
                now
        );

        return id;
    }

    private long countHours(UUID tenantId) {

        Long count = jdbc.queryForObject("""
                        SELECT COUNT(*)
                        FROM availability_weekly_hours
                        WHERE tenant_id = ?
                        """,
                Long.class,
                tenantId
        );

        return count == null ? 0L : count;
    }

    private long countBlocks(UUID tenantId) {

        Long count = jdbc.queryForObject("""
                        SELECT COUNT(*)
                        FROM availability_blocks
                        WHERE tenant_id = ?
                        """,
                Long.class,
                tenantId
        );

        return count == null ? 0L : count;
    }

    private void assertDatabaseViolation(
            Runnable operation,
            String expectedSqlState,
            String expectedConstraint
    ) {

        DataIntegrityViolationException exception =
                catchThrowableOfType(
                        operation::run,
                        DataIntegrityViolationException.class
                );

        assertThat(exception).isNotNull();

        assertSqlViolation(
                exception,
                expectedSqlState,
                expectedConstraint
        );
    }

    private void assertSqlViolation(
            DataIntegrityViolationException exception,
            String expectedSqlState,
            String expectedConstraint
    ) {

        Throwable cause = exception.getMostSpecificCause();

        assertThat(cause)
                .isInstanceOf(SQLException.class);

        SQLException sqlException = (SQLException) cause;

        assertThat(sqlException.getSQLState())
                .isEqualTo(expectedSqlState);

        assertThat(sqlException.getMessage())
                .contains(expectedConstraint);
    }

    private Callable<Boolean> concurrentInsertion(
            UUID professionalId,
            String start,
            String end,
            String expectedConstraint,
            CountDownLatch ready,
            CountDownLatch release
    ) {

        return () -> {

            ready.countDown();

            if (!release.await(10, TimeUnit.SECONDS)) {

                throw new IllegalStateException(
                        "Timeout aguardando início concorrente"
                );
            }

            for (int attempt = 1;
                 attempt <= MAX_CONCURRENT_INSERT_ATTEMPTS;
                 attempt++) {

                try {

                    transactions.executeWithoutResult(status -> {

                        jdbc.execute("""
                                SET LOCAL lock_timeout = '10s'
                                """);

                        jdbc.execute("""
                                SET LOCAL statement_timeout = '15s'
                                """);

                        insertHours(
                                fixture.tenantId(),
                                professionalId,
                                MONDAY,
                                start,
                                end
                        );
                    });

                    return true;

                } catch (DataIntegrityViolationException exception) {

                    assertSqlViolation(
                            exception,
                            EXCLUSION_VIOLATION,
                            expectedConstraint
                    );

                    return false;

                } catch (PessimisticLockingFailureException exception) {

                    boolean deadlock = hasSqlState(
                            exception,
                            DEADLOCK_DETECTED
                    );

                    if (!deadlock
                            || attempt == MAX_CONCURRENT_INSERT_ATTEMPTS) {

                        throw exception;
                    }
                }
            }

            throw new IllegalStateException(
                    "Tentativas de inserção concorrente esgotadas."
            );
        };
    }

    private boolean hasSqlState(
            Throwable exception,
            String expectedSqlState
    ) {

        Throwable current = exception;

        while (current != null) {

            if (current instanceof SQLException sqlException
                    && expectedSqlState.equals(
                    sqlException.getSQLState()
            )) {

                return true;
            }

            current = current.getCause();
        }

        return false;
    }
}
