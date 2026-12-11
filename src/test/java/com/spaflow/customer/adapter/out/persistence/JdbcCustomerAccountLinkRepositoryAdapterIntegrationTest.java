package com.spaflow.customer.adapter.out.persistence;

import com.spaflow.customer.domain.model.CustomerAccountLink;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
class JdbcCustomerAccountLinkRepositoryAdapterIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:17.7")
                    .withDatabaseName("spaflow_test")
                    .withUsername("spaflow")
                    .withPassword("spaflow_test");

    private static final String UNIQUE_VIOLATION = "23505";

    private static final String FOREIGN_KEY_VIOLATION = "23503";

    private static JdbcTemplate jdbc;

    private JdbcCustomerAccountLinkRepositoryAdapter repository;

    private UUID tenantA;
    private UUID tenantB;

    private UUID userA;
    private UUID userB;

    private UUID customerA;
    private UUID customerB;

    private Instant now;

    @BeforeAll
    static void initializeDatabase() {

        DriverManagerDataSource dataSource =
                new DriverManagerDataSource();

        dataSource.setDriverClassName(
                "org.postgresql.Driver"
        );

        dataSource.setUrl(
                POSTGRES.getJdbcUrl()
        );

        dataSource.setUsername(
                POSTGRES.getUsername()
        );

        dataSource.setPassword(
                POSTGRES.getPassword()
        );

        Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration")
                .load()
                .migrate();

        jdbc = new JdbcTemplate(dataSource);

        jdbc.setQueryTimeout(15);
    }

    @BeforeEach
    void setUp() {

        repository =
                new JdbcCustomerAccountLinkRepositoryAdapter(jdbc);

        now = Instant.now()
                .truncatedTo(ChronoUnit.MICROS);

        tenantA = createTenant();
        tenantB = createTenant();

        userA = createUser();
        userB = createUser();

        customerA = createCustomer(tenantA);
        customerB = createCustomer(tenantB);
    }

    // =====================================================
    // PERSISTÊNCIA
    // =====================================================

    @Test
    void shouldPersistAndRetrieveCustomerAccountLink() {

        CustomerAccountLink link = createLink(
                userA,
                tenantA,
                customerA
        );

        repository.save(link);

        CustomerAccountLink persisted =
                repository.findByUserIdAndTenantId(
                        userA,
                        tenantA
                ).orElseThrow();

        assertEquals(link, persisted);
    }

    @Test
    void shouldFindLinkByTenantAndCustomer() {

        CustomerAccountLink link = createLink(
                userA,
                tenantA,
                customerA
        );

        repository.save(link);

        CustomerAccountLink persisted =
                repository.findByTenantIdAndCustomerId(
                        tenantA,
                        customerA
                ).orElseThrow();

        assertEquals(link, persisted);
    }

    // =====================================================
    // RELACIONAMENTO GLOBAL
    // =====================================================

    @Test
    void shouldAllowSameUserInDifferentTenants() {

        CustomerAccountLink first = createLink(
                userA,
                tenantA,
                customerA
        );

        CustomerAccountLink second = createLink(
                userA,
                tenantB,
                customerB
        );

        repository.save(first);
        repository.save(second);

        assertEquals(
                first,
                repository.findByUserIdAndTenantId(
                        userA,
                        tenantA
                ).orElseThrow()
        );

        assertEquals(
                second,
                repository.findByUserIdAndTenantId(
                        userA,
                        tenantB
                ).orElseThrow()
        );

        assertEquals(2L, countLinksByUser(userA));
    }

    @Test
    void shouldAllowDifferentUsersInSameTenant() {

        UUID anotherCustomer =
                createCustomer(tenantA);

        repository.save(
                createLink(
                        userA,
                        tenantA,
                        customerA
                )
        );

        repository.save(
                createLink(
                        userB,
                        tenantA,
                        anotherCustomer
                )
        );

        assertEquals(
                customerA,
                repository.findByUserIdAndTenantId(
                        userA,
                        tenantA
                ).orElseThrow().customerId()
        );

        assertEquals(
                anotherCustomer,
                repository.findByUserIdAndTenantId(
                        userB,
                        tenantA
                ).orElseThrow().customerId()
        );
    }

    // =====================================================
    // ISOLAMENTO MULTI-TENANT
    // =====================================================

    @Test
    void shouldNotFindUserLinkInAnotherTenant() {

        repository.save(
                createLink(
                        userA,
                        tenantA,
                        customerA
                )
        );

        assertTrue(
                repository.findByUserIdAndTenantId(
                        userA,
                        tenantB
                ).isEmpty()
        );
    }

    @Test
    void shouldNotFindCustomerLinkInAnotherTenant() {

        repository.save(
                createLink(
                        userA,
                        tenantA,
                        customerA
                )
        );

        assertTrue(
                repository.findByTenantIdAndCustomerId(
                        tenantB,
                        customerA
                ).isEmpty()
        );
    }

    @Test
    void shouldNotFindLinkForDifferentUser() {

        repository.save(
                createLink(
                        userA,
                        tenantA,
                        customerA
                )
        );

        assertTrue(
                repository.findByUserIdAndTenantId(
                        userB,
                        tenantA
                ).isEmpty()
        );
    }

    @Test
    void shouldRejectCustomerFromDifferentTenant() {

        CustomerAccountLink invalidLink = createLink(
                userA,
                tenantA,
                customerB
        );

        assertForeignKeyViolation(
                () -> repository.save(invalidLink)
        );

        assertEquals(0L, countLinksByUser(userA));
    }

    // =====================================================
    // UNICIDADE
    // =====================================================

    @Test
    void shouldRejectDuplicateUserTenantLink() {

        CustomerAccountLink original = createLink(
                userA,
                tenantA,
                customerA
        );

        repository.save(original);

        UUID anotherCustomer =
                createCustomer(tenantA);

        CustomerAccountLink duplicate = createLink(
                userA,
                tenantA,
                anotherCustomer
        );

        assertUniqueViolation(
                () -> repository.save(duplicate)
        );

        assertEquals(
                original,
                repository.findByUserIdAndTenantId(
                        userA,
                        tenantA
                ).orElseThrow()
        );
    }

    @Test
    void shouldRejectCustomerLinkedToAnotherUser() {

        CustomerAccountLink original = createLink(
                userA,
                tenantA,
                customerA
        );

        repository.save(original);

        CustomerAccountLink duplicate = createLink(
                userB,
                tenantA,
                customerA
        );

        assertUniqueViolation(
                () -> repository.save(duplicate)
        );

        assertEquals(
                original,
                repository.findByTenantIdAndCustomerId(
                        tenantA,
                        customerA
                ).orElseThrow()
        );
    }

    @Test
    void shouldRejectDuplicateLinkId() {

        CustomerAccountLink original = createLink(
                userA,
                tenantA,
                customerA
        );

        repository.save(original);

        CustomerAccountLink duplicate =
                new CustomerAccountLink(
                        original.id(),
                        userB,
                        tenantB,
                        customerB,
                        now
                );

        assertUniqueViolation(
                () -> repository.save(duplicate)
        );
    }

    // =====================================================
    // INTEGRIDADE REFERENCIAL
    // =====================================================

    @Test
    void shouldRejectNonexistentUser() {

        CustomerAccountLink invalidLink = createLink(
                UUID.randomUUID(),
                tenantA,
                customerA
        );

        assertForeignKeyViolation(
                () -> repository.save(invalidLink)
        );
    }

    @Test
    void shouldRejectNonexistentTenant() {

        CustomerAccountLink invalidLink = createLink(
                userA,
                UUID.randomUUID(),
                customerA
        );

        assertForeignKeyViolation(
                () -> repository.save(invalidLink)
        );
    }

    @Test
    void shouldRejectNonexistentCustomer() {

        CustomerAccountLink invalidLink = createLink(
                userA,
                tenantA,
                UUID.randomUUID()
        );

        assertForeignKeyViolation(
                () -> repository.save(invalidLink)
        );
    }

    @Test
    void shouldRejectExistingUserWithoutCustomerAccount() {

        UUID userWithoutAccount =
                createUserWithoutCustomerAccount();

        CustomerAccountLink invalidLink = createLink(
                userWithoutAccount,
                tenantA,
                customerA
        );

        DataIntegrityViolationException exception =
                assertThrows(
                        DataIntegrityViolationException.class,
                        () -> repository.save(invalidLink)
                );

        assertEquals(
                FOREIGN_KEY_VIOLATION,
                sqlState(exception)
        );

        assertTrue(
                exception.getMostSpecificCause()
                        .getMessage()
                        .contains(
                                "fk_customer_account_links_account"
                        )
        );

        assertEquals(
                0L,
                countLinksByUser(userWithoutAccount)
        );
    }

    @Test
    void shouldRejectDeletionOfCustomerAccountWithExistingLink() {

        CustomerAccountLink link = createLink(
                userA,
                tenantA,
                customerA
        );

        repository.save(link);

        assertForeignKeyViolation(
                () -> jdbc.update(
                        """
                                DELETE FROM customer_accounts
                                 WHERE user_id = ?
                                """,
                        userA
                )
        );

        assertEquals(
                link,
                repository.findByUserIdAndTenantId(
                        userA,
                        tenantA
                ).orElseThrow()
        );
    }

    // =====================================================
    // CLIENTES SEM CONTA
    // =====================================================

    @Test
    void shouldPreserveCustomerWithoutGlobalAccount() {

        assertTrue(
                repository.findByTenantIdAndCustomerId(
                        tenantA,
                        customerA
                ).isEmpty()
        );

        Long customerCount = jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                          FROM customers
                         WHERE tenant_id = ?
                           AND id = ?
                        """,
                Long.class,
                tenantA,
                customerA
        );

        assertEquals(1L, customerCount);
    }

    // =====================================================
    // INSERÇÃO CONDICIONAL
    // =====================================================

    @Test
    void shouldInsertLinkWhenAbsent() {

        CustomerAccountLink link = createLink(
                userA,
                tenantA,
                customerA
        );

        assertTrue(
                repository.insertIfAbsent(link)
        );

        assertEquals(
                link,
                repository.findByUserIdAndTenantId(
                        userA,
                        tenantA
                ).orElseThrow()
        );

        assertEquals(
                1L,
                countLinksByUser(userA)
        );
    }

    @Test
    void shouldReturnFalseForDuplicateConditionalInsert() {

        CustomerAccountLink link = createLink(
                userA,
                tenantA,
                customerA
        );

        assertTrue(
                repository.insertIfAbsent(link)
        );

        assertFalse(
                repository.insertIfAbsent(link)
        );

        assertEquals(
                1L,
                countLinksByUser(userA)
        );

        assertEquals(
                link,
                repository.findByUserIdAndTenantId(
                        userA,
                        tenantA
                ).orElseThrow()
        );
    }

    @Test
    void shouldNotReplaceExistingLinkOnConditionalInsert() {

        CustomerAccountLink original = createLink(
                userA,
                tenantA,
                customerA
        );

        assertTrue(
                repository.insertIfAbsent(original)
        );

        UUID anotherCustomer =
                createCustomer(tenantA);

        CustomerAccountLink conflicting = createLink(
                userA,
                tenantA,
                anotherCustomer
        );

        assertFalse(
                repository.insertIfAbsent(conflicting)
        );

        assertEquals(
                original,
                repository.findByUserIdAndTenantId(
                        userA,
                        tenantA
                ).orElseThrow()
        );

        assertTrue(
                repository.findByTenantIdAndCustomerId(
                        tenantA,
                        anotherCustomer
                ).isEmpty()
        );
    }

    @Test
    void shouldNotTransferCustomerToAnotherGlobalAccount() {

        CustomerAccountLink original = createLink(
                userA,
                tenantA,
                customerA
        );

        assertTrue(
                repository.insertIfAbsent(original)
        );

        CustomerAccountLink conflicting = createLink(
                userB,
                tenantA,
                customerA
        );

        assertFalse(
                repository.insertIfAbsent(conflicting)
        );

        assertEquals(
                original,
                repository.findByTenantIdAndCustomerId(
                        tenantA,
                        customerA
                ).orElseThrow()
        );

        assertEquals(
                0L,
                countLinksByUser(userB)
        );
    }

    @Test
    void shouldNotSuppressForeignKeyViolationOnConditionalInsert() {

        UUID userWithoutAccount =
                createUserWithoutCustomerAccount();

        CustomerAccountLink invalidLink = createLink(
                userWithoutAccount,
                tenantA,
                customerA
        );

        assertForeignKeyViolation(
                () -> repository.insertIfAbsent(invalidLink)
        );

        assertEquals(
                0L,
                countLinksByUser(userWithoutAccount)
        );
    }

    // =====================================================
    // CONCORRÊNCIA
    // =====================================================

    @Test
    void shouldAllowOnlyOneUserToClaimSameCustomerConcurrently()
            throws Exception {

        CustomerAccountLink first = createLink(
                userA,
                tenantA,
                customerA
        );

        CustomerAccountLink second = createLink(
                userB,
                tenantA,
                customerA
        );

        assertOnlyOneConcurrentInsertSucceeds(
                first,
                second
        );

        CustomerAccountLink persisted =
                repository.findByTenantIdAndCustomerId(
                        tenantA,
                        customerA
                ).orElseThrow();

        assertTrue(
                persisted.equals(first)
                        || persisted.equals(second)
        );

        Long count = jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                          FROM customer_account_links
                         WHERE tenant_id = ?
                           AND customer_id = ?
                        """,
                Long.class,
                tenantA,
                customerA
        );

        assertEquals(1L, count);
    }

    @Test
    void shouldAllowOnlyOneCustomerPerUserAndTenantConcurrently()
            throws Exception {

        UUID anotherCustomer =
                createCustomer(tenantA);

        CustomerAccountLink first = createLink(
                userA,
                tenantA,
                customerA
        );

        CustomerAccountLink second = createLink(
                userA,
                tenantA,
                anotherCustomer
        );

        assertOnlyOneConcurrentInsertSucceeds(
                first,
                second
        );

        assertEquals(
                1L,
                countLinksByUser(userA)
        );

        CustomerAccountLink persisted =
                repository.findByUserIdAndTenantId(
                        userA,
                        tenantA
                ).orElseThrow();

        assertTrue(
                persisted.equals(first)
                        || persisted.equals(second)
        );
    }

    // =====================================================
    // SUPORTE À CONCORRÊNCIA
    // =====================================================

    private void assertOnlyOneConcurrentInsertSucceeds(
            CustomerAccountLink first,
            CustomerAccountLink second
    ) throws Exception {

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

        CountDownLatch ready =
                new CountDownLatch(2);

        CountDownLatch start =
                new CountDownLatch(1);

        try {

            Future<Boolean> firstResult =
                    executor.submit(
                            concurrentInsert(
                                    first,
                                    ready,
                                    start
                            )
                    );

            Future<Boolean> secondResult =
                    executor.submit(
                            concurrentInsert(
                                    second,
                                    ready,
                                    start
                            )
                    );

            assertTrue(
                    ready.await(
                            10,
                            TimeUnit.SECONDS
                    )
            );

            start.countDown();

            boolean firstSucceeded =
                    firstResult.get(
                            30,
                            TimeUnit.SECONDS
                    );

            boolean secondSucceeded =
                    secondResult.get(
                            30,
                            TimeUnit.SECONDS
                    );

            assertNotEquals(
                    firstSucceeded,
                    secondSucceeded,
                    "Exatamente uma inserção deve ser aceita."
            );

        } finally {

            start.countDown();

            executor.shutdownNow();

            assertTrue(
                    executor.awaitTermination(
                            30,
                            TimeUnit.SECONDS
                    )
            );
        }
    }

    private Callable<Boolean> concurrentInsert(
            CustomerAccountLink link,
            CountDownLatch ready,
            CountDownLatch start
    ) {

        return () -> {

            ready.countDown();

            if (!start.await(
                    10,
                    TimeUnit.SECONDS
            )) {

                throw new IllegalStateException(
                        "Tempo de espera excedido."
                );
            }

            try {

                repository.save(link);

                return true;

            } catch (
                    DataIntegrityViolationException exception
            ) {

                if (!UNIQUE_VIOLATION.equals(
                        sqlState(exception)
                )) {

                    throw exception;
                }

                return false;
            }
        };
    }

    // =====================================================
    // VALIDAÇÃO DE ERROS POSTGRESQL
    // =====================================================

    private void assertForeignKeyViolation(
            Runnable operation
    ) {

        DataIntegrityViolationException exception =
                assertThrows(
                        DataIntegrityViolationException.class,
                        operation::run
                );

        assertEquals(
                FOREIGN_KEY_VIOLATION,
                sqlState(exception)
        );
    }

    private void assertUniqueViolation(
            Runnable operation
    ) {

        DataIntegrityViolationException exception =
                assertThrows(
                        DataIntegrityViolationException.class,
                        operation::run
                );

        assertEquals(
                UNIQUE_VIOLATION,
                sqlState(exception)
        );
    }

    private static String sqlState(Throwable throwable) {

        Throwable current = throwable;

        while (current != null) {

            if (current instanceof SQLException sqlException) {

                return sqlException.getSQLState();
            }

            current = current.getCause();
        }

        return null;
    }

    // =====================================================
    // FIXTURES
    // =====================================================

    private CustomerAccountLink createLink(
            UUID userId,
            UUID tenantId,
            UUID customerId
    ) {

        return CustomerAccountLink.create(
                userId,
                tenantId,
                customerId,
                now
        );
    }

    private UUID createTenant() {

        UUID id = UUID.randomUUID();

        jdbc.update(
                """
                        INSERT INTO tenants (
                            id,
                            name,
                            slug,
                            status,
                            timezone
                        )
                        VALUES (
                            ?, ?, ?, 'ACTIVE', 'America/Sao_Paulo'
                        )
                        """,
                id,
                "Spa Teste " + id,
                "spa-teste-" + id
        );

        return id;
    }

    private UUID createUser() {

        UUID id =
                createUserWithoutCustomerAccount();

        int affected = jdbc.update(
                """
                        INSERT INTO customer_accounts (
                            user_id,
                            status,
                            created_at,
                            updated_at
                        )
                        VALUES (?, 'ACTIVE', ?, ?)
                        """,
                id,
                Timestamp.from(now),
                Timestamp.from(now)
        );

        assertEquals(
                1,
                affected,
                "A conta global CUSTOMER deve ser criada."
        );

        return id;
    }

    private UUID createUserWithoutCustomerAccount() {

        UUID id = UUID.randomUUID();

        jdbc.update(
                """
                        INSERT INTO users (
                            id,
                            email,
                            password_hash,
                            full_name,
                            status,
                            email_verified_at
                        )
                        VALUES (?, ?, ?, ?, 'ACTIVE', NOW())
                        """,
                id,
                id + "@example.test",
                "test-fixture-not-a-real-password",
                "Usuário Teste"
        );

        return id;
    }

    private UUID createCustomer(UUID tenantId) {

        UUID id = UUID.randomUUID();

        String phone = "+55119"
                + UUID.randomUUID()
                .toString()
                .replace("-", "")
                .chars()
                .map(value -> '0' + value % 10)
                .limit(8)
                .collect(
                        StringBuilder::new,
                        StringBuilder::appendCodePoint,
                        StringBuilder::append
                );

        jdbc.update(
                """
                        INSERT INTO customers (
                            id,
                            tenant_id,
                            full_name,
                            phone,
                            email
                        )
                        VALUES (?, ?, ?, ?, ?)
                        """,
                id,
                tenantId,
                "Cliente Teste",
                phone,
                id + "@example.test"
        );

        return id;
    }

    private long countLinksByUser(UUID userId) {

        Long count = jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                          FROM customer_account_links
                         WHERE user_id = ?
                        """,
                Long.class,
                userId
        );

        return count == null ? 0L : count;
    }
}
