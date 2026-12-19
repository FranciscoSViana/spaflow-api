package com.spaflow.shared.persistence;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
class GlobalRecordNumberMigrationIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:17.7");

    private static final List<String> SCOPED_TABLES = List.of(
            "tenant_memberships", "professionals", "service_categories",
            "spa_services", "appointments", "availability_weekly_hours",
            "availability_blocks", "access_support_grants");

    @Test
    void shouldMigrateBothScopesAndPreserveNumbersAcrossWrites() throws Exception {
        var ds = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        ds.setDriverClassName("org.postgresql.Driver");
        JdbcTemplate jdbc = new JdbcTemplate(ds);
        jdbc.setQueryTimeout(30);
        var tx = new TransactionTemplate(new DataSourceTransactionManager(ds));

        Flyway.configure().dataSource(ds).locations("classpath:db/migration")
                .target("73").load().migrate();

        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        Timestamp older = Timestamp.from(Instant.parse("2040-01-01T00:00:00Z"));
        Timestamp newer = Timestamp.from(Instant.parse("2040-01-02T00:00:00Z"));
        tenant(jdbc, b, newer);
        tenant(jdbc, a, older);

        // Ordem de insercao inversa para verificar backfill cronologico.
        Fixture a2 = fixture(jdbc, tx, a, 2, newer);
        Fixture a1 = fixture(jdbc, tx, a, 1, older);
        Fixture b1 = fixture(jdbc, tx, b, 1, older);
        long customerBefore = number(jdbc, "customers", a1.customer());
        long expectedA = rank(jdbc, "tenants", a);
        long expectedB = rank(jdbc, "tenants", b);
        long expectedUser = rank(jdbc, "users", a1.user());

        Flyway.configure().dataSource(ds).locations("classpath:db/migration")
                .target("74").load().migrate();

        assertEquals(expectedA, number(jdbc, "tenants", a));
        assertEquals(expectedB, number(jdbc, "tenants", b));
        assertEquals(expectedUser, number(jdbc, "users", a1.user()));
        assertEquals(customerBefore, number(jdbc, "customers", a1.customer()));

        for (String table : SCOPED_TABLES) {
            assertEquals(1L, number(jdbc, table, a1.ids().get(table)), table);
            assertEquals(2L, number(jdbc, table, a2.ids().get(table)), table);
            assertEquals(1L, number(jdbc, table, b1.ids().get(table)), table);
        }

        long tenantMax = max(jdbc, "tenants");
        UUID c = UUID.randomUUID();
        tenant(jdbc, c, newer);
        assertEquals(tenantMax + 1, number(jdbc, "tenants", c));

        long userMax = max(jdbc, "users");
        Fixture a3 = fixture(jdbc, tx, a, 3, newer);
        assertEquals(userMax + 1, number(jdbc, "users", a3.user()));
        Fixture b2 = fixture(jdbc, tx, b, 2, newer);
        for (String table : SCOPED_TABLES) {
            assertEquals(3L, number(jdbc, table, a3.ids().get(table)), table);
            assertEquals(2L, number(jdbc, table, b2.ids().get(table)), table);
        }

        // Todas as entidades impedem renumeracao direta.
        for (String table : SCOPED_TABLES) {
            UUID id = a1.ids().get(table);
            assertThrows(DataIntegrityViolationException.class, () ->
                    jdbc.update("UPDATE " + table + " SET record_number = 999999 WHERE id = ?", id),
                    table);
            assertEquals(1L, number(jdbc, table, id));
        }
        assertThrows(DataIntegrityViolationException.class, () ->
                jdbc.update("UPDATE tenants SET record_number = 999999 WHERE id = ?", a));
        assertThrows(DataIntegrityViolationException.class, () ->
                jdbc.update("UPDATE users SET record_number = 999999 WHERE id = ?", a1.user()));
        assertThrows(DataIntegrityViolationException.class, () ->
                jdbc.update("UPDATE professionals SET tenant_id = ? WHERE id = ?", b,
                        a1.ids().get("professionals")));
        assertThrows(DataIntegrityViolationException.class, () ->
                jdbc.update("UPDATE professionals SET id = ? WHERE id = ?", UUID.randomUUID(),
                        a1.ids().get("professionals")));

        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update("""
                INSERT INTO professionals
                    (id, tenant_id, full_name, created_at, updated_at, record_number)
                VALUES (?, ?, 'Numero indevido', ?, ?, 999)
                """, UUID.randomUUID(), a, newer, newer));

        UUID temporary = professional(jdbc, a, newer);
        long temporaryNumber = number(jdbc, "professionals", temporary);
        jdbc.update("DELETE FROM professionals WHERE id = ?", temporary);
        UUID subsequent = professional(jdbc, a, newer);
        assertEquals(temporaryNumber + 1, number(jdbc, "professionals", subsequent));

        // Rollback da reserva e do registro na mesma transacao.
        long committed = number(jdbc, "professionals", subsequent);
        UUID rolledBack = tx.execute(status -> {
            UUID id = professional(jdbc, a, newer);
            assertEquals(committed + 1, number(jdbc, "professionals", id));
            status.setRollbackOnly();
            return id;
        });
        assertEquals(0L, jdbc.queryForObject(
                "SELECT count(*) FROM professionals WHERE id = ?", Long.class, rolledBack));
        UUID afterRollback = professional(jdbc, a, newer);
        assertEquals(committed + 1, number(jdbc, "professionals", afterRollback));

        // Concorrencia: cada chamada usa sua propria conexao/transacao.
        long previousMax = number(jdbc, "professionals", afterRollback);
        try (var executor = Executors.newFixedThreadPool(6)) {
            List<Callable<Long>> tasks = new ArrayList<>();
            for (int i = 0; i < 12; i++) {
                tasks.add(() -> number(jdbc, "professionals", professional(jdbc, a, newer)));
            }
            var futures = executor.invokeAll(tasks, 90, TimeUnit.SECONDS);
            var allocated = new HashSet<Long>();
            for (var future : futures) {
                assertFalse(future.isCancelled());
                allocated.add(future.get());
            }
            assertEquals(12, allocated.size());
            for (long n = previousMax + 1; n <= previousMax + 12; n++) {
                assertTrue(allocated.contains(n), "Numero ausente: " + n);
            }
        }

        // Nenhuma colisao com registros do outro tenant ou sequencia V073.
        assertEquals(1L, number(jdbc, "professionals", b1.ids().get("professionals")));
        assertEquals(customerBefore, number(jdbc, "customers", a1.customer()));
        assertEquals(3L, number(jdbc, "customers", a3.customer()));
    }

    private static long rank(JdbcTemplate jdbc, String table, UUID id) {
        return jdbc.queryForObject(
                "SELECT n FROM (SELECT id, row_number() OVER (ORDER BY created_at, id) n FROM "
                        + table + ") ranked WHERE id = ?", Long.class, id);
    }

    private static long max(JdbcTemplate jdbc, String table) {
        return jdbc.queryForObject("SELECT max(record_number) FROM " + table, Long.class);
    }

    private static long number(JdbcTemplate jdbc, String table, UUID id) {
        return jdbc.queryForObject("SELECT record_number FROM " + table + " WHERE id = ?",
                Long.class, id);
    }

    private static void tenant(JdbcTemplate jdbc, UUID id, Timestamp created) {
        jdbc.update("INSERT INTO tenants (id,name,slug,created_at) VALUES (?,?,?,?)",
                id, "Spa de teste", "records-" + id, created);
    }

    private static UUID professional(JdbcTemplate jdbc, UUID tenant, Timestamp created) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO professionals (id, tenant_id, full_name, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?)
                """, id, tenant, "Profissional " + id, created, created);
        return id;
    }

    private static Fixture fixture(JdbcTemplate jdbc, TransactionTemplate tx, UUID tenant,
                                   int index, Timestamp created) {
        UUID user = UUID.randomUUID();
        UUID membership = UUID.randomUUID();
        UUID category = UUID.randomUUID();
        UUID service = UUID.randomUUID();
        UUID customer = UUID.randomUUID();
        UUID booking = UUID.randomUUID();
        UUID weekly = UUID.randomUUID();
        UUID block = UUID.randomUUID();
        UUID grant = UUID.randomUUID();

        jdbc.update("""
                INSERT INTO users (id,email,password_hash,full_name,created_at,updated_at)
                VALUES (?,?,?,?,?,?)
                """, user, user + "@example.test", "test-only-not-a-credential",
                "Usuario teste", created, created);

        jdbc.update("""
                INSERT INTO tenant_memberships (id,tenant_id,user_id,role,created_at,updated_at)
                VALUES (?,?,?,'TENANT_STAFF',?,?)
                """, membership, tenant, user, created, created);

        UUID professional = professional(jdbc, tenant, created);
        jdbc.update("""
                INSERT INTO service_categories (id,tenant_id,name,created_at,updated_at)
                VALUES (?,?,?,?,?)
                """, category, tenant, "Categoria " + index, created, created);
        jdbc.update("""
                INSERT INTO spa_services
                    (id,tenant_id,category_id,name,duration_minutes,price,created_at,updated_at)
                VALUES (?,?,?, ?,60,100,?,?)
                """, service, tenant, category, "Servico " + index, created, created);
        jdbc.update("""
                INSERT INTO customers (id,tenant_id,full_name,phone,created_at,updated_at)
                VALUES (?,?,?,?,?,?)
                """, customer, tenant, "Cliente " + index,
                "1191000000" + index, created, created);

        Timestamp end = Timestamp.from(created.toInstant().plusSeconds(3600));
        jdbc.update("""
                INSERT INTO appointments
                    (id,tenant_id,customer_id,professional_id,service_id,
                     start_at,end_at,occupied_start_at,occupied_end_at,status,
                     service_name_snapshot,duration_minutes_snapshot,
                     buffer_before_minutes_snapshot,buffer_after_minutes_snapshot,
                     price_snapshot,created_at,updated_at)
                VALUES (?,?,?,?,?,?,?,?,?,'CANCELLED','Servico teste',60,0,0,100,?,?)
                """, booking, tenant, customer, professional, service,
                created, end, created, end, created, created);
        jdbc.update("""
                INSERT INTO availability_weekly_hours
                    (id,tenant_id,professional_id,day_of_week,start_time,end_time,created_at)
                VALUES (?,?,?,1,TIME '09:00',TIME '10:00',?)
                """, weekly, tenant, professional, created);
        jdbc.update("""
                INSERT INTO availability_blocks
                    (id,tenant_id,professional_id,starts_at,ends_at,reason,created_at)
                VALUES (?,?,?,?,?,'Teste',?)
                """, block, tenant, professional, created, end, created);

        // V072 exige que a concessao e suas permissoes sejam criadas juntas.
        tx.executeWithoutResult(status -> {
            jdbc.update("""
                    INSERT INTO access_support_grants
                        (id,user_id,tenant_id,granted_by,reason,expires_at,created_at)
                    VALUES (?,?,?,?,'Teste migrations',?,?)
                    """, grant, user, tenant, user, end, created);
            jdbc.update("""
                    INSERT INTO access_support_grant_permissions (grant_id,permission_code)
                    VALUES (?,'tenant.bookings.read')
                    """, grant);
        });

        return new Fixture(user, customer, Map.of(
                "tenant_memberships", membership,
                "professionals", professional,
                "service_categories", category,
                "spa_services", service,
                "appointments", booking,
                "availability_weekly_hours", weekly,
                "availability_blocks", block,
                "access_support_grants", grant));
    }

    private record Fixture(UUID user, UUID customer, Map<String, UUID> ids) { }
}
