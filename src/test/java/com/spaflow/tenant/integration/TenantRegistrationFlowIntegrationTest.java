package com.spaflow.tenant.integration;

import com.spaflow.identity.application.port.out.CustomerIdentityEmailSenderPort;
import com.spaflow.notification.application.port.out.NotificationPayloadCryptoPort;
import com.spaflow.notification.domain.model.EncryptedNotificationPayload;
import com.spaflow.notification.domain.model.NotificationMessage;
import com.spaflow.tenant.adapter.out.persistence.JdbcTenantRegistrationOutboxRepository;
import com.spaflow.tenant.adapter.out.persistence.JdbcTenantRegistrationRepository;
import com.spaflow.tenant.application.port.in.TenantRegistrationUseCase;
import com.spaflow.tenant.application.usecase.TenantRegistrationApplicationService;
import com.spaflow.tenant.application.usecase.TenantRegistrationOutboxWorker;
import com.spaflow.tenant.application.usecase.TenantRegistrationTokenService;
import com.spaflow.tenant.application.usecase.TenantRegistrationVerificationMailFactory;
import com.spaflow.tenant.domain.model.EstablishmentSegment;
import com.spaflow.tenant.domain.model.TenantRegistrationData;
import com.spaflow.tenant.domain.model.RegistrationApplicantData;
import com.spaflow.tenant.adapter.out.persistence.JdbcTenantRegistrationManagementRepository;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@Testcontainers
class TenantRegistrationFlowIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:17.7");

    private static JdbcTemplate jdbc;

    private static TransactionTemplate transaction;

    private TenantRegistrationApplicationService service;

    private JdbcTenantRegistrationOutboxRepository outbox;

    private NotificationPayloadCryptoPort crypto;

    private CustomerIdentityEmailSenderPort sender;

    private TenantRegistrationOutboxWorker worker;

    private AtomicReference<NotificationMessage> lastMail;


    @BeforeAll
    static void configureDatabase() {

        var dataSource =
                new DriverManagerDataSource(
                        POSTGRES.getJdbcUrl(),
                        POSTGRES.getUsername(),
                        POSTGRES.getPassword()
                );

        dataSource.setDriverClassName(
                "org.postgresql.Driver"
        );

        Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration")
                .target("80")
                .load()
                .migrate();

        jdbc = new JdbcTemplate(dataSource);

        transaction =
                new TransactionTemplate(
                        new DataSourceTransactionManager(
                                dataSource
                        )
                );
    }

    @BeforeEach
    void setUp() {

        // Executado exclusivamente no Testcontainer.

        jdbc.execute(
                """
                        TRUNCATE TABLE
                            public.tenant_owner_invitations,
                            public.tenant_registration_outbox,
                            public.tenant_registration_history,
                            public.tenant_registration_verifications,
                            public.tenant_registration_requests
                        """
        );

        crypto =
                mock(NotificationPayloadCryptoPort.class);

        sender =
                mock(CustomerIdentityEmailSenderPort.class);

        lastMail = new AtomicReference<>();

        when(
                crypto.encrypt(
                        any(UUID.class),
                        any(UUID.class),
                        any(NotificationMessage.class)
                )
        ).thenAnswer(invocation -> {

            lastMail.set(
                    invocation.getArgument(
                            2,
                            NotificationMessage.class
                    )
            );

            return new EncryptedNotificationPayload(
                    "encrypted-test-payload",
                    "test-v1"
            );
        });

        var environment =
                new MockEnvironment()
                        .withProperty(
                                "spaflow.security.cors.allowed-origins",
                                "https://localhost:4200"
                        );

        outbox =
                new JdbcTenantRegistrationOutboxRepository(
                        jdbc
                );

        service =
                new TenantRegistrationApplicationService(
                        new JdbcTenantRegistrationRepository(
                                jdbc
                        ),
                        outbox,
                        new TenantRegistrationTokenService(),
                        new TenantRegistrationVerificationMailFactory(
                                environment
                        ),
                        crypto,
                        "v1"
                );

        worker =
                new TenantRegistrationOutboxWorker(
                        outbox,
                        crypto,
                        sender
                );
    }


    @Test
    void shouldRegisterAndEnqueueVerification() {

        var result = register(
                UUID.randomUUID()
        );

        assertFalse(
                result.replayed()
        );

        assertEquals(
                "PENDING_EMAIL_VERIFICATION",
                findStatus(result.registrationId())
        );

        assertEquals(
                1,
                count("tenant_registration_requests")
        );

        assertEquals(
                1,
                count("tenant_registration_verifications")
        );

        assertEquals(
                1,
                count("tenant_registration_outbox")
        );

        assertNotNull(lastMail.get());

        assertEquals(
                "owner@example.com",
                lastMail.get().destination()
        );

        String storedHash =
                jdbc.queryForObject(
                        """
                                SELECT token_hash
                                FROM public.tenant_registration_verifications
                                """,
                        String.class
                );

        assertNotEquals(
                rawToken(),
                storedHash
        );

        assertEquals(
                new TenantRegistrationTokenService()
                        .hash(rawToken()),
                storedHash
        );
    }


    @Test
    void shouldReplayRegistrationWithoutDuplicatingOutbox() {

        UUID key =
                UUID.randomUUID();

        var first = register(key);

        var second = register(key);

        assertEquals(
                first.registrationId(),
                second.registrationId()
        );

        assertTrue(
                second.replayed()
        );

        assertEquals(
                1,
                count("tenant_registration_requests")
        );

        assertEquals(
                1,
                count("tenant_registration_outbox")
        );
    }


    @Test
    void shouldRejectIdempotencyConflict() {

        UUID key =
                UUID.randomUUID();

        register(key);

        assertThrows(
                TenantRegistrationUseCase
                        .IdempotencyConflictException.class,

                () -> transaction.execute(status ->

                        service.register(
                                key,
                                data("different@example.com"),
                                true
                        )
                )
        );

        assertEquals(
                1,
                count("tenant_registration_requests")
        );
    }


    @Test
    void shouldRejectRegistrationWithoutTermsAcceptance() {

        assertThrows(
                IllegalArgumentException.class,

                () -> transaction.execute(status ->

                        service.register(
                                UUID.randomUUID(),
                                data("owner@example.com"),
                                false
                        )
                )
        );

        assertEquals(
                0,
                count("tenant_registration_requests")
        );
    }


    @Test
    void shouldVerifyEmailOnlyOnce() {

        var result =
                register(UUID.randomUUID());

        String token =
                rawToken();

        assertTrue(verify(token));

        assertFalse(verify(token));

        assertEquals(
                "PENDING_REVIEW",
                findStatus(result.registrationId())
        );

        assertEquals(
                2,
                count("tenant_registration_history")
        );
    }


    @Test
    void shouldRevokePreviousTokenOnResend() {

        var result =
                register(UUID.randomUUID());

        String previousToken =
                rawToken();

        transaction.executeWithoutResult(status ->

                service.resendVerification(
                        result.registrationId(),
                        "owner@example.com"
                )
        );

        String newToken =
                rawToken();

        assertNotEquals(
                previousToken,
                newToken
        );

        assertFalse(
                verify(previousToken)
        );

        assertTrue(
                verify(newToken)
        );

        assertEquals(
                2,
                count("tenant_registration_verifications")
        );
    }


    @Test
    void shouldNotResendForDifferentOwnerEmail() {

        var result =
                register(UUID.randomUUID());

        transaction.executeWithoutResult(status ->

                service.resendVerification(
                        result.registrationId(),
                        "different@example.com"
                )
        );

        assertEquals(
                1,
                count("tenant_registration_outbox")
        );
    }


    @Test
    void shouldPreventConcurrentDuplicateRegistration()
            throws Exception {

        UUID key =
                UUID.randomUUID();

        try (var executor =
                     Executors.newFixedThreadPool(2)) {

            var first =
                    executor.submit(
                            () -> register(key)
                    );

            var second =
                    executor.submit(
                            () -> register(key)
                    );

            var a = first.get(
                    20,
                    TimeUnit.SECONDS
            );

            var b = second.get(
                    20,
                    TimeUnit.SECONDS
            );

            assertEquals(
                    a.registrationId(),
                    b.registrationId()
            );

            assertNotEquals(
                    a.replayed(),
                    b.replayed()
            );
        }

        assertEquals(
                1,
                count("tenant_registration_requests")
        );

        assertEquals(
                1,
                count("tenant_registration_outbox")
        );
    }


    @Test
    void shouldPreventConcurrentTokenConsumption()
            throws Exception {

        var result =
                register(UUID.randomUUID());

        String token =
                rawToken();

        try (var executor =
                     Executors.newFixedThreadPool(2)) {

            var first =
                    executor.submit(
                            () -> verify(token)
                    );

            var second =
                    executor.submit(
                            () -> verify(token)
                    );

            assertNotEquals(
                    first.get(20, TimeUnit.SECONDS),
                    second.get(20, TimeUnit.SECONDS)
            );
        }

        assertEquals(
                "PENDING_REVIEW",
                findStatus(result.registrationId())
        );
    }


    @Test
    void shouldRollbackRegistrationWhenEncryptionFails() {

        when(
                crypto.encrypt(
                        any(UUID.class),
                        any(UUID.class),
                        any(NotificationMessage.class)
                )
        ).thenThrow(
                new IllegalStateException(
                        "Simulated encryption failure."
                )
        );

        assertThrows(
                IllegalStateException.class,
                () -> register(UUID.randomUUID())
        );

        assertEquals(
                0,
                count("tenant_registration_requests")
        );

        assertEquals(
                0,
                count("tenant_registration_verifications")
        );

        assertEquals(
                0,
                count("tenant_registration_outbox")
        );

        assertEquals(
                0,
                count("tenant_registration_history")
        );
    }


    @Test
    void shouldSendNotificationAndRemoveEncryptedPayload() {

        register(UUID.randomUUID());

        NotificationMessage message =
                lastMail.get();

        when(
                crypto.decrypt(
                        any(UUID.class),
                        any(UUID.class),
                        any(EncryptedNotificationPayload.class)
                )
        ).thenReturn(message);

        assertEquals(
                1,
                worker.processBatch()
        );

        Mockito.verify(sender).send(
                message.destination(),
                message.subject(),
                message.body()
        );

        assertEquals(
                "SENT",
                outboxStatus()
        );

        Boolean removed =
                jdbc.queryForObject(
                        """
                                SELECT encrypted_payload IS NULL
                                    AND key_version IS NULL
                                FROM public.tenant_registration_outbox
                                """,
                        Boolean.class
                );

        assertEquals(
                Boolean.TRUE,
                removed
        );
    }


    @Test
    void shouldScheduleRetryWhenSmtpFails() {

        register(UUID.randomUUID());

        NotificationMessage message =
                lastMail.get();

        when(
                crypto.decrypt(
                        any(UUID.class),
                        any(UUID.class),
                        any(EncryptedNotificationPayload.class)
                )
        ).thenReturn(message);

        doThrow(
                new IllegalStateException(
                        "Simulated SMTP failure."
                )
        ).when(sender).send(
                message.destination(),
                message.subject(),
                message.body()
        );

        assertEquals(
                1,
                worker.processBatch()
        );

        assertEquals(
                "PENDING",
                outboxStatus()
        );

        Integer attempts =
                jdbc.queryForObject(
                        """
                                SELECT attempts
                                FROM public.tenant_registration_outbox
                                """,
                        Integer.class
                );

        assertEquals(
                1,
                attempts
        );
    }


    @Test
    void shouldCancelObsoleteNotificationAfterVerification() {

        register(UUID.randomUUID());

        assertTrue(
                verify(rawToken())
        );

        assertEquals(
                0,
                worker.processBatch()
        );

        assertEquals(
                "CANCELLED",
                outboxStatus()
        );

        verifyNoInteractions(sender);
    }


    @Test
    void shouldPersistLegalEntityAndExposeApplicantForReview() {

        RegistrationApplicantData applicant =
                new RegistrationApplicantData(
                        RegistrationApplicantData.Type.LEGAL_ENTITY,
                        "11.222.333/0001-81",
                        "Empresa Teste LTDA",
                        "Spa de Teste",
                        "9602502"
                );

        UUID key = UUID.randomUUID();

        var original = transaction.execute(status ->
                service.register(
                        key,
                        data("owner@example.com", applicant),
                        true
                )
        );

        assertNotNull(original);

        var persisted = new JdbcTenantRegistrationRepository(jdbc)
                .findByIdempotencyKey(key)
                .orElseThrow();

        assertEquals(applicant, persisted.data().applicant());

        var management = new JdbcTenantRegistrationManagementRepository(jdbc)
                .find(original.registrationId(), false)
                .orElseThrow();

        assertEquals(applicant, management.applicant());

        var replay = transaction.execute(status ->
                service.register(
                        key,
                        data("owner@example.com", applicant),
                        true
                )
        );

        assertNotNull(replay);

        assertTrue(replay.replayed());

        assertEquals(
                original.registrationId(),
                replay.registrationId()
        );
    }

    @Test
    void shouldRejectChangedApplicantOnIdempotentReplay() {

        UUID key = UUID.randomUUID();

        RegistrationApplicantData original =
                new RegistrationApplicantData(
                        RegistrationApplicantData.Type.INDIVIDUAL,
                        null,
                        null,
                        null,
                        null
                );

        RegistrationApplicantData changed =
                new RegistrationApplicantData(
                        RegistrationApplicantData.Type.LEGAL_ENTITY,
                        "11222333000181",
                        "Empresa Teste LTDA",
                        null,
                        null
                );

        transaction.execute(status ->
                service.register(
                        key,
                        data("owner@example.com", original),
                        true
                )
        );

        assertThrows(
                TenantRegistrationUseCase.IdempotencyConflictException.class,
                () -> transaction.execute(status ->
                        service.register(
                                key,
                                data("owner@example.com", changed),
                                true
                        )
                )
        );

        assertEquals(
                1,
                count("tenant_registration_requests")
        );
    }

    @Test
    void shouldRejectDirectApplicantMutation() {

        var result = register(UUID.randomUUID());

        assertThrows(
                org.springframework.dao.DataAccessException.class,
                () -> jdbc.update(
                        """
                        UPDATE public.tenant_registration_requests
                        SET applicant_type = 'INDIVIDUAL'
                        WHERE id = ?
                        """,
                        result.registrationId()
                )
        );
    }

    @Test
    void shouldPreserveAcceptedTermsVersionAndOriginalCreationDate() {

        UUID key = UUID.randomUUID();

        var first = register(key);

        assertNotNull(first);

        var original = jdbc.queryForMap(
                """
                SELECT terms_version, created_at
                FROM public.tenant_registration_requests
                WHERE id = ?
                """,
                first.registrationId()
        );

        assertEquals(
                "v1",
                original.get("terms_version")
        );

        assertNotNull(original.get("created_at"));

        var replay = register(key);

        assertNotNull(replay);

        assertTrue(replay.replayed());

        assertEquals(
                first.registrationId(),
                replay.registrationId()
        );

        var persisted = jdbc.queryForMap(
                """
                SELECT terms_version, created_at
                FROM public.tenant_registration_requests
                WHERE id = ?
                """,
                replay.registrationId()
        );

        assertEquals(original, persisted);

        assertEquals(
                1,
                count("tenant_registration_requests")
        );
    }

    private TenantRegistrationUseCase.SubmissionResult register(
            UUID key
    ) {

        return transaction.execute(status ->

                service.register(
                        key,
                        data("owner@example.com"),
                        true
                )
        );
    }

    private boolean verify(String token) {

        return Boolean.TRUE.equals(

                transaction.execute(status ->

                        service.verifyEmail(token)
                )
        );
    }

    private TenantRegistrationData data(
            String email
    ) {

        return data(email, null);
    }

    private TenantRegistrationData data(
            String email,
            RegistrationApplicantData applicant
    ) {

        return new TenantRegistrationData(
                "Spa de Homologacao",
                "spa-homologacao",
                EstablishmentSegment.SPA,
                "Responsavel Teste",
                email,
                "+5511999999999",
                null,
                null,
                "Sao Paulo",
                "SP",
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                "America/Sao_Paulo",
                "v1",
                applicant
        );
    }

    private String rawToken() {

        String body =
                lastMail.get().body();

        int start =
                body.indexOf("#token=") + 7;

        return body.substring(
                start,
                start + 43
        );
    }

    private String findStatus(UUID id) {

        return jdbc.queryForObject(
                """
                        SELECT status
                        FROM public.tenant_registration_requests
                        WHERE id = ?
                        """,
                String.class,
                id
        );
    }

    private String outboxStatus() {

        return jdbc.queryForObject(
                """
                        SELECT status
                        FROM public.tenant_registration_outbox
                        """,
                String.class
        );
    }

    private int count(String table) {

        Integer result =
                jdbc.queryForObject(
                        "SELECT count(*)::integer "
                                + "FROM public." + table,
                        Integer.class
                );

        return result == null ? 0 : result;
    }
}
