package com.spaflow.customer.adapter.out.persistence;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
class CustomerRecordNumberMigrationIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:17.7");

    @Test
    void shouldBackfillAndAllocateWithoutCollisionOrReuse() throws Exception {
        var ds = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        ds.setDriverClassName("org.postgresql.Driver");
        JdbcTemplate jdbc = new JdbcTemplate(ds);
        jdbc.setQueryTimeout(20);

        Flyway.configure().dataSource(ds).locations("classpath:db/migration")
                .target("72").load().migrate();

        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        jdbc.update("INSERT INTO tenants (id,name,slug) VALUES (?,?,?)", a, "Spa A", "record-a-" + a);
        jdbc.update("INSERT INTO tenants (id,name,slug) VALUES (?,?,?)", b, "Spa B", "record-b-" + b);
        UUID newest = UUID.randomUUID();
        UUID oldest = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        seed(jdbc, newest, a, "11910000002", Instant.parse("2026-01-02T00:00:00Z"));
        seed(jdbc, oldest, a, "11910000001", Instant.parse("2026-01-01T00:00:00Z"));
        seed(jdbc, other, b, "11910000001", Instant.parse("2026-01-01T00:00:00Z"));

        Flyway.configure().dataSource(ds).locations("classpath:db/migration").load().migrate();
        assertEquals(1L, number(jdbc, oldest));
        assertEquals(2L, number(jdbc, newest));
        assertEquals(1L, number(jdbc, other));

        ExecutorService executor = Executors.newFixedThreadPool(4);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Long>> tasks = new ArrayList<>();
        try {
            for (int i = 0; i < 8; i++) {
                int index = i;
                tasks.add(executor.submit(() -> {
                    if (!start.await(10, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("Start timeout");
                    }
                    UUID id = UUID.randomUUID();
                    seed(jdbc, id, a, String.format("119200000%02d", index), Instant.now());
                    return number(jdbc, id);
                }));
            }
            start.countDown();
            Set<Long> allocated = new HashSet<>();
            for (Future<Long> task : tasks) {
                assertTrue(allocated.add(task.get(40, TimeUnit.SECONDS)));
            }
            assertEquals(Set.of(3L, 4L, 5L, 6L, 7L, 8L, 9L, 10L), allocated);
        } finally {
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(20, TimeUnit.SECONDS));
        }

        jdbc.update("DELETE FROM customers WHERE id = ?", newest);
        UUID next = UUID.randomUUID();
        seed(jdbc, next, a, "11930000001", Instant.now());
        assertEquals(11L, number(jdbc, next));

        UUID nextB = UUID.randomUUID();
        seed(jdbc, nextB, b, "11930000001", Instant.now());
        assertEquals(2L, number(jdbc, nextB));

        assertThrows(DataIntegrityViolationException.class, () ->
                jdbc.update("UPDATE customers SET record_number = 99 WHERE id = ?", next));
        assertThrows(DataIntegrityViolationException.class, () ->
                jdbc.update("INSERT INTO customers(id,tenant_id,full_name,phone,record_number) VALUES (?,?,?,?,?)",
                        UUID.randomUUID(), a, "Manual", "11940000001", 500));
        assertThrows(DataIntegrityViolationException.class, () ->
                jdbc.update("UPDATE customers SET tenant_id = ? WHERE id = ?", b, next));
        assertEquals(11L, number(jdbc, next));
    }

    private static void seed(JdbcTemplate jdbc, UUID id, UUID tenant, String phone, Instant createdAt) {
        jdbc.update("INSERT INTO customers (id,tenant_id,full_name,phone,created_at) VALUES (?,?,?,?,?)",
                id, tenant, "Cliente Registro Teste", phone, Timestamp.from(createdAt));
    }

    private static long number(JdbcTemplate jdbc, UUID id) {
        Long result = jdbc.queryForObject("SELECT record_number FROM customers WHERE id = ?", Long.class, id);
        assertNotNull(result);
        return result;
    }
}
