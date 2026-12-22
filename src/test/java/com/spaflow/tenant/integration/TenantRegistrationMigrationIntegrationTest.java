package com.spaflow.tenant.integration;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
class TenantRegistrationMigrationIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>(
                    "postgres:17.7"
            );

    private static JdbcTemplate jdbc;

    private static TransactionTemplate transaction;


    @BeforeAll
    static void setUp() {

        var dataSource =
                new DriverManagerDataSource(
                        POSTGRES.getJdbcUrl(),
                        POSTGRES.getUsername(),
                        POSTGRES.getPassword()
                );

        dataSource.setDriverClassName(
                "org.postgresql.Driver"
        );

        jdbc = new JdbcTemplate(dataSource);

        transaction =
                new TransactionTemplate(
                        new DataSourceTransactionManager(
                                dataSource
                        )
                );

        // Role exclusiva do PostgreSQL de testes.

        jdbc.execute(
                "CREATE ROLE spaflow_app NOLOGIN"
        );

        jdbc.execute(
                "GRANT USAGE ON SCHEMA public TO spaflow_app"
        );

        Flyway.configure()

                .dataSource(dataSource)

                .locations(
                        "classpath:db/migration"
                )

                .target("76")

                .load()

                .migrate();
    }


    @Test
    void shouldCreateRegistrationTables() {

        for (String table : List.of(

                "tenant_registration_requests",

                "tenant_registration_verifications",

                "tenant_registration_history"

        )) {

            String result =
                    jdbc.queryForObject(
                            """
                                    SELECT to_regclass(?)::text
                                    """,
                            String.class,
                            "public." + table
                    );

            assertNotNull(
                    result,
                    table
            );
        }
    }


    @Test
    void shouldCreatePendingRegistrationAndHistory() {

        UUID id = createRegistration();

        assertEquals(
                "PENDING_EMAIL_VERIFICATION",
                findStatus(id)
        );

        String eventType =
                jdbc.queryForObject(
                        """
                                SELECT event_type
                                FROM public.tenant_registration_history
                                WHERE registration_id = ?
                                """,
                        String.class,
                        id
                );

        assertEquals(
                "CREATED",
                eventType
        );

        assertEquals(
                1,
                countHistory(id)
        );
    }


    @Test
    void shouldRejectDuplicateIdempotencyKey() {

        UUID key = UUID.randomUUID();

        createRegistration(key);

        assertThrows(
                DataIntegrityViolationException.class,
                () -> createRegistration(key)
        );
    }


    @Test
    void shouldRejectReviewWithoutConsumedToken() {

        UUID id = createRegistration();

        assertThrows(
                DataIntegrityViolationException.class,
                () -> jdbc.update(
                        """
                                UPDATE public.tenant_registration_requests
                                SET status = 'PENDING_REVIEW',
                                    email_verified_at = clock_timestamp()
                                WHERE id = ?
                                """,
                        id
                )
        );

        assertEquals(
                "PENDING_EMAIL_VERIFICATION",
                findStatus(id)
        );

        assertEquals(
                1,
                countHistory(id)
        );
    }


    @Test
    void shouldRejectDirectApprovalBeforeVerification() {

        UUID id = createRegistration();

        assertThrows(
                DataIntegrityViolationException.class,
                () -> jdbc.update(
                        """
                                UPDATE public.tenant_registration_requests
                                SET status = 'APPROVED'
                                WHERE id = ?
                                """,
                        id
                )
        );
    }


    @Test
    void shouldAllowReviewAfterTokenConsumption() {

        UUID registrationId =
                createRegistration();

        String tokenHash =
                createVerification(registrationId);

        transaction.executeWithoutResult(status -> {

            lockRegistration(registrationId);

            consumeVerification(
                    registrationId,
                    tokenHash
            );

            moveToPendingReview(
                    registrationId
            );
        });

        assertEquals(
                "PENDING_REVIEW",
                findStatus(registrationId)
        );

        assertEquals(
                2,
                countHistory(registrationId)
        );
    }


    @Test
    void shouldRejectMultipleOpenVerifications() {

        UUID registrationId =
                createRegistration();

        createVerification(
                registrationId
        );

        assertThrows(
                DataIntegrityViolationException.class,
                () -> createVerification(
                        registrationId
                )
        );
    }


    @Test
    void shouldAllowNewVerificationAfterRevocation() {

        UUID registrationId =
                createRegistration();

        String tokenHash =
                createVerification(
                        registrationId
                );

        jdbc.update(
                """
                        UPDATE public.tenant_registration_verifications
                        SET revoked_at = clock_timestamp()
                        WHERE registration_id = ?
                          AND token_hash = ?
                        """,
                registrationId,
                tokenHash
        );

        assertDoesNotThrow(
                () -> createVerification(
                        registrationId
                )
        );
    }


    @Test
    void shouldRejectConsumptionAfterExpiration() {

        UUID registrationId =
                createRegistration();

        String tokenHash =
                generateTokenHash();

        jdbc.update(
                """
                        INSERT INTO public.tenant_registration_verifications (
                            registration_id,
                            token_hash,
                            created_at,
                            expires_at
                        )
                        VALUES (
                            ?,
                            ?,
                            now() - interval '2 hours',
                            now() - interval '1 hour'
                        )
                        """,
                registrationId,
                tokenHash
        );

        assertThrows(
                DataIntegrityViolationException.class,
                () -> jdbc.update(
                        """
                                UPDATE public.tenant_registration_verifications
                                SET consumed_at = clock_timestamp()
                                WHERE registration_id = ?
                                  AND token_hash = ?
                                """,
                        registrationId,
                        tokenHash
                )
        );
    }


    @Test
    void shouldRejectReopeningConsumedVerification() {

        UUID registrationId =
                createRegistration();

        String tokenHash =
                createVerification(
                        registrationId
                );

        transaction.executeWithoutResult(status -> {

            lockRegistration(
                    registrationId
            );

            consumeVerification(
                    registrationId,
                    tokenHash
            );

            moveToPendingReview(
                    registrationId
            );
        });

        assertThrows(
                DataIntegrityViolationException.class,
                () -> jdbc.update(
                        """
                                UPDATE public.tenant_registration_verifications
                                SET consumed_at = NULL
                                WHERE token_hash = ?
                                """,
                        tokenHash
                )
        );
    }


    @Test
    void shouldRejectChangesToOriginalRegistration() {

        UUID registrationId =
                createRegistration();

        assertThrows(
                DataIntegrityViolationException.class,
                () -> jdbc.update(
                        """
                                UPDATE public.tenant_registration_requests
                                SET owner_email = 'other@example.com'
                                WHERE id = ?
                                """,
                        registrationId
                )
        );
    }


    @Test
    void shouldAllowCancellationAndRejectReopening() {

        UUID registrationId =
                createRegistration();

        jdbc.update(
                """
                        UPDATE public.tenant_registration_requests
                        SET status = 'CANCELLED'
                        WHERE id = ?
                        """,
                registrationId
        );

        assertEquals(
                "CANCELLED",
                findStatus(registrationId)
        );

        assertEquals(
                2,
                countHistory(registrationId)
        );

        assertThrows(
                DataIntegrityViolationException.class,
                () -> jdbc.update(
                        """
                                UPDATE public.tenant_registration_requests
                                SET status = 'PENDING_EMAIL_VERIFICATION'
                                WHERE id = ?
                                """,
                        registrationId
                )
        );
    }


    @Test
    void shouldRollbackTokenConsumptionAndStatusTransition() {

        UUID registrationId =
                createRegistration();

        String tokenHash =
                createVerification(
                        registrationId
                );

        assertThrows(
                IllegalStateException.class,
                () -> transaction.executeWithoutResult(status -> {

                    lockRegistration(
                            registrationId
                    );

                    consumeVerification(
                            registrationId,
                            tokenHash
                    );

                    moveToPendingReview(
                            registrationId
                    );

                    throw new IllegalStateException(
                            "Falha simulada para rollback."
                    );
                })
        );

        assertEquals(
                "PENDING_EMAIL_VERIFICATION",
                findStatus(registrationId)
        );

        Boolean available =
                jdbc.queryForObject(
                        """
                                SELECT
                                    consumed_at IS NULL
                                    AND revoked_at IS NULL
                                FROM public.tenant_registration_verifications
                                WHERE token_hash = ?
                                """,
                        Boolean.class,
                        tokenHash
                );

        assertEquals(
                Boolean.TRUE,
                available
        );

        assertEquals(
                1,
                countHistory(registrationId)
        );
    }


    @Test
    void shouldRestrictApplicationRolePrivileges() {

        assertTrue(
                hasTablePrivilege(
                        "tenant_registration_requests",
                        "SELECT"
                )
        );

        assertTrue(
                hasTablePrivilege(
                        "tenant_registration_requests",
                        "INSERT"
                )
        );

        assertFalse(
                hasTablePrivilege(
                        "tenant_registration_requests",
                        "DELETE"
                )
        );

        assertTrue(
                hasColumnPrivilege(
                        "tenant_registration_requests",
                        "status",
                        "UPDATE"
                )
        );

        assertFalse(
                hasColumnPrivilege(
                        "tenant_registration_requests",
                        "owner_email",
                        "UPDATE"
                )
        );

        assertTrue(
                hasTablePrivilege(
                        "tenant_registration_history",
                        "SELECT"
                )
        );

        assertFalse(
                hasTablePrivilege(
                        "tenant_registration_history",
                        "INSERT"
                )
        );

        assertFalse(
                hasTablePrivilege(
                        "tenant_registration_history",
                        "UPDATE"
                )
        );

        assertFalse(
                hasTablePrivilege(
                        "tenant_registration_history",
                        "DELETE"
                )
        );
    }


    @Test
    void shouldRecordHistoryAutomaticallyUnderApplicationRole() {

        UUID registrationId =
                transaction.execute(status -> {

                    jdbc.execute(
                            "SET LOCAL ROLE spaflow_app"
                    );

                    return createRegistration();
                });

        assertNotNull(
                registrationId
        );

        assertEquals(
                "PENDING_EMAIL_VERIFICATION",
                findStatus(registrationId)
        );

        assertEquals(
                1,
                countHistory(registrationId)
        );
    }


    // ======================================================
    // METODOS AUXILIARES
    // ======================================================

    private UUID createRegistration() {

        return createRegistration(
                UUID.randomUUID()
        );
    }


    private UUID createRegistration(
            UUID idempotencyKey
    ) {

        UUID id =
                UUID.randomUUID();

        jdbc.update(
                """
                        INSERT INTO public.tenant_registration_requests
                        (
                            id,
                            idempotency_key,
                            establishment_name,
                            requested_slug,
                            segment,
                            owner_full_name,
                            owner_email,
                            phone,
                            city,
                            state,
                            terms_version,
                            terms_accepted_at
                        )
                        VALUES
                        (
                            ?,
                            ?,
                            'Spa de Homologacao',
                            'spa-homologacao',
                            'SPA',
                            'Responsavel Teste',
                            ?,
                            '+5511999999999',
                            'Sao Paulo',
                            'SP',
                            'test-v1',
                            now()
                        )
                        """,
                id,
                idempotencyKey,
                id + "@example.com"
        );

        return id;
    }


    private String createVerification(
            UUID registrationId
    ) {

        String tokenHash =
                generateTokenHash();

        jdbc.update(
                """
                        INSERT INTO public.tenant_registration_verifications
                        (
                            registration_id,
                            token_hash,
                            expires_at
                        )
                        VALUES
                        (
                            ?,
                            ?,
                            now() + interval '1 hour'
                        )
                        """,
                registrationId,
                tokenHash
        );

        return tokenHash;
    }


    private void lockRegistration(
            UUID registrationId
    ) {

        UUID lockedId =
                jdbc.queryForObject(
                        """
                                SELECT id
                                FROM public.tenant_registration_requests
                                WHERE id = ?
                                FOR UPDATE
                                """,
                        UUID.class,
                        registrationId
                );

        assertEquals(
                registrationId,
                lockedId
        );
    }


    private void consumeVerification(
            UUID registrationId,
            String tokenHash
    ) {

        int affectedRows =
                jdbc.update(
                        """
                                UPDATE public.tenant_registration_verifications
                                SET consumed_at = clock_timestamp()
                                WHERE registration_id = ?
                                  AND token_hash = ?
                                  AND consumed_at IS NULL
                                  AND revoked_at IS NULL
                                  AND expires_at > clock_timestamp()
                                """,
                        registrationId,
                        tokenHash
                );

        assertEquals(
                1,
                affectedRows
        );
    }


    private void moveToPendingReview(
            UUID registrationId
    ) {

        int affectedRows =
                jdbc.update(
                        """
                                UPDATE public.tenant_registration_requests r
                                SET status = 'PENDING_REVIEW',
                                    email_verified_at = (
                                        SELECT v.consumed_at
                                        FROM public.tenant_registration_verifications v
                                        WHERE v.registration_id = r.id
                                          AND v.consumed_at IS NOT NULL
                                    )
                                WHERE r.id = ?
                                  AND r.status =
                                      'PENDING_EMAIL_VERIFICATION'
                                """,
                        registrationId
                );

        assertEquals(
                1,
                affectedRows
        );
    }


    private String generateTokenHash() {

        return UUID.randomUUID()
                .toString()
                .replace("-", "")

                + UUID.randomUUID()
                .toString()
                .replace("-", "");
    }


    private String findStatus(
            UUID registrationId
    ) {

        return jdbc.queryForObject(
                """
                        SELECT status
                        FROM public.tenant_registration_requests
                        WHERE id = ?
                        """,
                String.class,
                registrationId
        );
    }


    private int countHistory(
            UUID registrationId
    ) {

        Integer count =
                jdbc.queryForObject(
                        """
                                SELECT count(*)::integer
                                FROM public.tenant_registration_history
                                WHERE registration_id = ?
                                """,
                        Integer.class,
                        registrationId
                );

        assertNotNull(count);

        return count;
    }


    private boolean hasTablePrivilege(
            String table,
            String privilege
    ) {

        Boolean result =
                jdbc.queryForObject(
                        """
                                SELECT has_table_privilege(
                                    'spaflow_app',
                                    ?,
                                    ?
                                )
                                """,
                        Boolean.class,
                        "public." + table,
                        privilege
                );

        return Boolean.TRUE.equals(result);
    }


    private boolean hasColumnPrivilege(
            String table,
            String column,
            String privilege
    ) {

        Boolean result =
                jdbc.queryForObject(
                        """
                                SELECT has_column_privilege(
                                    'spaflow_app',
                                    ?,
                                    ?,
                                    ?
                                )
                                """,
                        Boolean.class,
                        "public." + table,
                        column,
                        privilege
                );

        return Boolean.TRUE.equals(result);
    }
}
