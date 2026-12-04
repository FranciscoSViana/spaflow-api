package com.spaflow.booking.application.usecase;

import com.spaflow.booking.support.OrderedScheduleConcurrencyTestSupport;
import com.spaflow.booking.support.PostgresConcurrencyTestSupport;
import com.spaflow.booking.support.PublicBookingIntegrationTestSupport;
import com.spaflow.professional.application.port.in.ManageProfessionalsUseCase;
import com.spaflow.service.application.port.in.ManageServiceCatalogUseCase;
import com.spaflow.shared.application.port.out.ScheduleLockPort;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

class PublicBookingCatalogConcurrencyIntegrationTest extends PublicBookingIntegrationTestSupport {

    @Autowired
    private ManageProfessionalsUseCase professionals;

    @Autowired
    private ManageServiceCatalogUseCase catalog;

    @Autowired
    private ScheduleLockPort scheduleLock;

    @PersistenceContext
    private EntityManager entityManager;

    // =========================================================
    // CON-07
    // DESPUBLICAÇÃO DA PROFISSIONAL ANTES DO AGENDAMENTO
    // =========================================================

    @Test
    void professionalUnpublicationBeforeBookingMustRejectBooking()
            throws Exception {

        Fixture fixture = createFixture();

        VerifiedToken verification =
                createVerifiedToken(fixture);

        UUID idempotencyKey = UUID.randomUUID();

        assertTrue(
                professionals.get(
                        fixture.tenantId(),
                        fixture.professionalId()
                ).publicVisible()
        );

        var result = executeOrdered(
                fixture,

                () -> professionals.changeVisibility(
                        fixture.tenantId(),
                        fixture.professionalId(),
                        false
                ),

                () -> requestBooking(
                        fixture,
                        verification,
                        idempotencyKey
                )
        );

        assertFalse(result.first().publicVisible());

        assertBookingRejected(
                fixture,
                verification,
                result.second()
        );

        assertFalse(
                professionals.get(
                        fixture.tenantId(),
                        fixture.professionalId()
                ).publicVisible()
        );
    }

    // =========================================================
    // CON-08
    // AGENDAMENTO ANTES DA DESPUBLICAÇÃO DA PROFISSIONAL
    // =========================================================

    @Test
    void bookingBeforeProfessionalUnpublicationMustBePreserved()
            throws Exception {

        Fixture fixture = createFixture();

        VerifiedToken verification =
                createVerifiedToken(fixture);

        UUID idempotencyKey = UUID.randomUUID();

        var result = executeOrdered(
                fixture,

                () -> createBookingInsideTransaction(
                        fixture,
                        verification,
                        idempotencyKey
                ),

                () -> professionals.changeVisibility(
                        fixture.tenantId(),
                        fixture.professionalId(),
                        false
                )
        );

        assertFalse(result.second().publicVisible());

        assertBookingPreserved(
                fixture,
                verification,
                result.first()
        );

        assertFalse(
                professionals.get(
                        fixture.tenantId(),
                        fixture.professionalId()
                ).publicVisible()
        );

        assertNewBookingRejected(fixture);
    }

    // =========================================================
    // CON-09
    // DESPUBLICAÇÃO DO SERVIÇO ANTES DO AGENDAMENTO
    // =========================================================

    @Test
    void serviceUnpublicationBeforeBookingMustRejectBooking()
            throws Exception {

        Fixture fixture = createFixture();

        VerifiedToken verification =
                createVerifiedToken(fixture);

        UUID idempotencyKey = UUID.randomUUID();

        assertTrue(
                catalog.getService(
                        fixture.tenantId(),
                        fixture.serviceId()
                ).publicVisible()
        );

        var result = executeOrdered(
                fixture,

                () -> catalog.changeVisibility(
                        fixture.tenantId(),
                        fixture.serviceId(),
                        false
                ),

                () -> requestBooking(
                        fixture,
                        verification,
                        idempotencyKey
                )
        );

        assertFalse(result.first().publicVisible());

        assertBookingRejected(
                fixture,
                verification,
                result.second()
        );

        assertFalse(
                catalog.getService(
                        fixture.tenantId(),
                        fixture.serviceId()
                ).publicVisible()
        );
    }

    // =========================================================
    // CON-10
    // AGENDAMENTO ANTES DA DESPUBLICAÇÃO DO SERVIÇO
    // =========================================================

    @Test
    void bookingBeforeServiceUnpublicationMustBePreserved()
            throws Exception {

        Fixture fixture = createFixture();

        VerifiedToken verification =
                createVerifiedToken(fixture);

        UUID idempotencyKey = UUID.randomUUID();

        var result = executeOrdered(
                fixture,

                () -> createBookingInsideTransaction(
                        fixture,
                        verification,
                        idempotencyKey
                ),

                () -> catalog.changeVisibility(
                        fixture.tenantId(),
                        fixture.serviceId(),
                        false
                )
        );

        assertFalse(result.second().publicVisible());

        assertBookingPreserved(
                fixture,
                verification,
                result.first()
        );

        assertFalse(
                catalog.getService(
                        fixture.tenantId(),
                        fixture.serviceId()
                ).publicVisible()
        );

        assertNewBookingRejected(fixture);
    }

    // =========================================================
    // CON-11
    // REMOÇÃO DA ASSOCIAÇÃO ANTES DO AGENDAMENTO
    // =========================================================

    @Test
    void associationRemovalBeforeBookingMustRejectBooking()
            throws Exception {

        Fixture fixture = createFixture();

        VerifiedToken verification =
                createVerifiedToken(fixture);

        UUID idempotencyKey = UUID.randomUUID();

        assertEquals(
                1,
                countAssociations(fixture)
        );

        var result = executeOrdered(
                fixture,

                () -> removeAssociation(fixture),

                () -> requestBooking(
                        fixture,
                        verification,
                        idempotencyKey
                )
        );

        assertTrue(result.first());

        assertBookingRejected(
                fixture,
                verification,
                result.second()
        );

        assertEquals(
                0,
                countAssociations(fixture)
        );

        assertEntitiesRemainPublished(fixture);
    }

    // =========================================================
    // CON-12
    // AGENDAMENTO ANTES DA REMOÇÃO DA ASSOCIAÇÃO
    // =========================================================

    @Test
    void bookingBeforeAssociationRemovalMustBePreserved()
            throws Exception {

        Fixture fixture = createFixture();

        VerifiedToken verification =
                createVerifiedToken(fixture);

        UUID idempotencyKey = UUID.randomUUID();

        assertEquals(
                1,
                countAssociations(fixture)
        );

        var result = executeOrdered(
                fixture,

                () -> createBookingInsideTransaction(
                        fixture,
                        verification,
                        idempotencyKey
                ),

                () -> removeAssociation(fixture)
        );

        assertTrue(result.second());

        assertBookingPreserved(
                fixture,
                verification,
                result.first()
        );

        assertEquals(
                0,
                countAssociations(fixture)
        );

        assertEntitiesRemainPublished(fixture);

        assertNewBookingRejected(fixture);
    }

    // =========================================================
    // CON-13
    // INDEPENDÊNCIA TRANSACIONAL ENTRE TENANTS
    // =========================================================

    @Test
    void tenantScheduleLockMustNotBlockAnotherTenantBooking()
            throws Exception {

        Fixture tenantA = createFixture();

        Fixture tenantB = createFixture();

        assertNotEquals(
                tenantA.tenantId(),
                tenantB.tenantId()
        );

        VerifiedToken verificationB =
                createVerifiedToken(tenantB);

        UUID idempotencyKey = UUID.randomUUID();

        CompletableFuture<Boolean> firstMutation =
                new CompletableFuture<>();

        CountDownLatch releaseTenantA =
                new CountDownLatch(1);

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

        try {

            Future<Boolean> first = executor.submit(() -> {

                try {

                    TransactionTemplate transaction =
                            new TransactionTemplate(
                                    transactionManager
                            );

                    transaction.setTimeout(60);

                    return transaction.execute(status -> {

                        jdbc.execute(
                                "SET LOCAL lock_timeout = '20s'"
                        );

                        jdbc.execute(
                                "SET LOCAL statement_timeout = '30s'"
                        );

                        scheduleLock.acquire(
                                tenantA.tenantId()
                        );

                        var updated =
                                professionals.changeVisibility(
                                        tenantA.tenantId(),
                                        tenantA.professionalId(),
                                        false
                                );

                        entityManager.flush();

                        assertFalse(
                                updated.publicVisible()
                        );

                        firstMutation.complete(true);

                        PostgresConcurrencyTestSupport.awaitLatch(
                                releaseTenantA,
                                Duration.ofSeconds(30)
                        );

                        return updated.publicVisible();
                    });

                } catch (RuntimeException | Error exception) {

                    firstMutation.completeExceptionally(
                            exception
                    );

                    throw exception;
                }
            });

            assertTrue(
                    firstMutation.get(
                            15,
                            TimeUnit.SECONDS
                    )
            );

            Future<MvcResult> second =
                    executor.submit(() ->
                            requestBooking(
                                    tenantB,
                                    verificationB,
                                    idempotencyKey
                            )
                    );

            // O tenant B deve concluir a operação
            // antes de liberarmos a transação do tenant A.

            MvcResult bookingResult = second.get(
                    15,
                    TimeUnit.SECONDS
            );

            assertEquals(
                    201,
                    bookingResult.getResponse().getStatus(),
                    "O lock do tenant A não deve bloquear o tenant B."
            );

            assertFalse(
                    first.isDone(),
                    "A transação do tenant A deve continuar aberta."
            );

            UUID bookingId = UUID.fromString(
                    mapper.readTree(
                            bookingResult.getResponse()
                                    .getContentAsString()
                    ).get("bookingId").stringValue()
            );

            assertBookingPreserved(
                    tenantB,
                    verificationB,
                    bookingId
            );

            assertEquals(
                    0,
                    countBookings(tenantA)
            );

            // Somente agora liberamos a primeira transação.

            releaseTenantA.countDown();

            assertEquals(
                    Boolean.FALSE,
                    first.get(
                            20,
                            TimeUnit.SECONDS
                    )
            );

            assertFalse(
                    professionals.get(
                            tenantA.tenantId(),
                            tenantA.professionalId()
                    ).publicVisible()
            );

            assertTrue(
                    professionals.get(
                            tenantB.tenantId(),
                            tenantB.professionalId()
                    ).publicVisible()
            );

            assertTrue(
                    catalog.getService(
                            tenantB.tenantId(),
                            tenantB.serviceId()
                    ).publicVisible()
            );

            assertEquals(
                    0,
                    countOccupyingBookings(tenantA)
            );

            assertEquals(
                    1,
                    countOccupyingBookings(tenantB)
            );

        } finally {

            releaseTenantA.countDown();

            executor.shutdownNow();

            if (!executor.awaitTermination(
                    30,
                    TimeUnit.SECONDS
            )) {

                throw new IllegalStateException(
                        "As tarefas concorrentes não terminaram."
                );
            }
        }
    }

    // =========================================================
    // CON-14
    // ROLLBACK DA DESPUBLICAÇÃO ANTES DO AGENDAMENTO
    // =========================================================

    @Test
    void rolledBackProfessionalUnpublicationMustAllowBooking()
            throws Exception {

        Fixture fixture = createFixture();

        VerifiedToken verification =
                createVerifiedToken(fixture);

        UUID idempotencyKey = UUID.randomUUID();

        assertTrue(
                professionals.get(
                        fixture.tenantId(),
                        fixture.professionalId()
                ).publicVisible()
        );

        CompletableFuture<Integer> blockerPid =
                new CompletableFuture<>();

        CountDownLatch releaseFirst =
                new CountDownLatch(1);

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

        try {

            Future<Boolean> first = executor.submit(() -> {

                try {

                    TransactionTemplate transaction =
                            new TransactionTemplate(
                                    transactionManager
                            );

                    transaction.setTimeout(60);

                    return transaction.execute(status -> {

                        jdbc.execute(
                                "SET LOCAL lock_timeout = '20s'"
                        );

                        jdbc.execute(
                                "SET LOCAL statement_timeout = '30s'"
                        );

                        scheduleLock.acquire(
                                fixture.tenantId()
                        );

                        var updated =
                                professionals.changeVisibility(
                                        fixture.tenantId(),
                                        fixture.professionalId(),
                                        false
                                );

                        assertFalse(
                                updated.publicVisible()
                        );

                        // Garantir que o UPDATE chegou ao PostgreSQL
                        // antes de provocar o rollback.

                        entityManager.flush();

                        Boolean visibleInsideTransaction =
                                jdbc.queryForObject(
                                        """
                                        SELECT public_visible
                                        FROM professionals
                                        WHERE tenant_id = ?
                                          AND id = ?
                                        """,
                                        Boolean.class,
                                        fixture.tenantId(),
                                        fixture.professionalId()
                                );

                        assertEquals(
                                Boolean.FALSE,
                                visibleInsideTransaction
                        );

                        blockerPid.complete(
                                PostgresConcurrencyTestSupport
                                        .currentBackendPid(jdbc)
                        );

                        PostgresConcurrencyTestSupport.awaitLatch(
                                releaseFirst,
                                Duration.ofSeconds(30)
                        );

                        // Reverter deliberadamente toda a alteração.

                        status.setRollbackOnly();

                        return true;
                    });

                } catch (RuntimeException | Error exception) {

                    blockerPid.completeExceptionally(
                            exception
                    );

                    throw exception;
                }
            });

            Future<MvcResult> second;

            try {

                int pid = blockerPid.get(
                        15,
                        TimeUnit.SECONDS
                );

                second = executor.submit(() ->
                        requestBooking(
                                fixture,
                                verification,
                                idempotencyKey
                        )
                );

                // Comprovar que o agendamento está realmente
                // aguardando a transação de despublicação.

                PostgresConcurrencyTestSupport.awaitBlockedSessions(
                        jdbc,
                        pid,
                        1,
                        Duration.ofSeconds(15)
                );

            } finally {

                // Permitir que a primeira transação
                // finalize com rollback.

                releaseFirst.countDown();
            }

            assertEquals(
                    Boolean.TRUE,
                    first.get(
                            20,
                            TimeUnit.SECONDS
                    )
            );

            MvcResult result = second.get(
                    30,
                    TimeUnit.SECONDS
            );

            assertEquals(
                    201,
                    result.getResponse().getStatus(),
                    "Uma despublicação revertida não deve impedir o agendamento."
            );

            UUID bookingId = UUID.fromString(
                    mapper.readTree(
                            result.getResponse()
                                    .getContentAsString()
                    ).get("bookingId").stringValue()
            );

            assertTrue(
                    professionals.get(
                            fixture.tenantId(),
                            fixture.professionalId()
                    ).publicVisible(),
                    "O rollback deve restaurar a visibilidade."
            );

            assertEquals(
                    1,
                    countAssociations(fixture)
            );

            assertEntitiesRemainPublished(fixture);

            assertBookingPreserved(
                    fixture,
                    verification,
                    bookingId
            );

        } finally {

            releaseFirst.countDown();

            executor.shutdownNow();

            if (!executor.awaitTermination(
                    30,
                    TimeUnit.SECONDS
            )) {

                throw new IllegalStateException(
                        "As tarefas concorrentes não terminaram."
                );
            }
        }
    }

    // =========================================================
    // EXECUÇÃO CONCORRENTE ORDENADA
    // =========================================================

    private <A, B>
    OrderedScheduleConcurrencyTestSupport.ConcurrentResult<A, B>
    executeOrdered(
            Fixture fixture,
            Supplier<A> firstOperation,
            Callable<B> secondOperation
    ) throws Exception {

        return OrderedScheduleConcurrencyTestSupport.execute(
                fixture.tenantId(),
                scheduleLock,
                transactionManager,
                jdbc,
                firstOperation,
                secondOperation
        );
    }

    // =========================================================
    // CRIAÇÃO DE AGENDAMENTO PELA API PÚBLICA
    // =========================================================

    private MvcResult requestBooking(
            Fixture fixture,
            VerifiedToken verification,
            UUID idempotencyKey
    ) throws Exception {

        return requestBooking(
                fixture,
                verification,
                idempotencyKey,
                fixture.start()
        );
    }

    private MvcResult requestBooking(
            Fixture fixture,
            VerifiedToken verification,
            UUID idempotencyKey,
            java.time.Instant requestedStart
    ) throws Exception {

        return mvc.perform(
                post(
                        "/api/v1/public/"
                                + fixture.slug()
                                + "/bookings"
                )
                        .header(
                                "Idempotency-Key",
                                idempotencyKey.toString()
                        )
                        .contentType(
                                MediaType.APPLICATION_JSON
                        )
                        .content("""
                                {
                                    "verificationToken": "%s",
                                    "serviceId": "%s",
                                    "professionalId": "%s",
                                    "start": "%s",
                                    "customerMessage": "Teste de concorrência"
                                }
                                """.formatted(
                                verification.token(),
                                fixture.serviceId(),
                                fixture.professionalId(),
                                requestedStart
                        ))
        ).andReturn();
    }

    private UUID createBookingInsideTransaction(
            Fixture fixture,
            VerifiedToken verification,
            UUID idempotencyKey
    ) {

        try {

            MvcResult result = requestBooking(
                    fixture,
                    verification,
                    idempotencyKey
            );

            assertEquals(
                    201,
                    result.getResponse().getStatus(),
                    "O agendamento deveria ser criado."
            );

            return UUID.fromString(
                    mapper.readTree(
                            result.getResponse()
                                    .getContentAsString()
                    ).get("bookingId").stringValue()
            );

        } catch (Exception exception) {

            throw new IllegalStateException(
                    "Falha ao criar agendamento no teste.",
                    exception
            );
        }
    }

    // =========================================================
    // REMOÇÃO DA ASSOCIAÇÃO
    // =========================================================

    private boolean removeAssociation(
            Fixture fixture
    ) {

        professionals.removeService(
                fixture.tenantId(),
                fixture.professionalId(),
                fixture.serviceId()
        );

        // Sincroniza as alterações pendentes do Hibernate
        // antes da consulta direta realizada pelo JdbcTemplate.
        //
        // Quando existe uma transação externa, o flush
        // não realiza commit nem libera o lock transacional.
        if (entityManager.isJoinedToTransaction()) {
            entityManager.flush();
        }

        return countAssociations(fixture) == 0;
    }

    // =========================================================
    // VALIDAÇÃO DE AGENDAMENTO REJEITADO
    // =========================================================

    private void assertBookingRejected(
            Fixture fixture,
            VerifiedToken verification,
            MvcResult result
    ) {

        assertEquals(
                400,
                result.getResponse().getStatus(),
                "O catálogo indisponível deve impedir o agendamento."
        );

        assertEquals(
                0,
                countBookings(fixture)
        );

        assertEquals(
                0,
                countOccupyingBookings(fixture)
        );

        assertFalse(
                isVerificationConsumed(
                        fixture,
                        verification
                )
        );
    }

    // =========================================================
    // VALIDAÇÃO DE AGENDAMENTO PRESERVADO
    // =========================================================

    private void assertBookingPreserved(
            Fixture fixture,
            VerifiedToken verification,
            UUID bookingId
    ) {

        assertNotNull(bookingId);

        assertEquals(
                1,
                countBookings(fixture)
        );

        assertEquals(
                1,
                countOccupyingBookings(fixture)
        );

        String status = jdbc.queryForObject(
                """
                        SELECT status
                        FROM appointments
                        WHERE tenant_id = ?
                          AND id = ?
                          AND professional_id = ?
                          AND service_id = ?
                        """,
                String.class,
                fixture.tenantId(),
                bookingId,
                fixture.professionalId(),
                fixture.serviceId()
        );

        assertEquals(
                "PENDING_CONFIRMATION",
                status
        );

        assertTrue(
                isVerificationConsumed(
                        fixture,
                        verification
                )
        );
    }

    // =========================================================
    // NOVO AGENDAMENTO APÓS ALTERAÇÃO DO CATÁLOGO
    // =========================================================

    private void assertNewBookingRejected(
            Fixture fixture
    ) throws Exception {

        VerifiedToken newVerification =
                createVerifiedToken(fixture);

        // Solicitar outro horário, sem sobreposição
        // com o agendamento anteriormente criado.
        var anotherStart = fixture.start()
                .plusSeconds(7200);

        MvcResult result = requestBooking(
                fixture,
                newVerification,
                UUID.randomUUID(),
                anotherStart
        );

        assertEquals(
                400,
                result.getResponse().getStatus()
        );

        assertEquals(
                1,
                countBookings(fixture)
        );

        assertEquals(
                1,
                countOccupyingBookings(fixture)
        );

        assertFalse(
                isVerificationConsumed(
                        fixture,
                        newVerification
                )
        );
    }

    // =========================================================
    // VALIDAÇÃO DAS ENTIDADES
    // =========================================================

    private void assertEntitiesRemainPublished(
            Fixture fixture
    ) {

        assertTrue(
                professionals.get(
                        fixture.tenantId(),
                        fixture.professionalId()
                ).publicVisible()
        );

        assertTrue(
                catalog.getService(
                        fixture.tenantId(),
                        fixture.serviceId()
                ).publicVisible()
        );
    }

    // =========================================================
    // CONSULTAS DIRETAS AO POSTGRESQL
    // =========================================================

    private int countBookings(
            Fixture fixture
    ) {

        Integer count = jdbc.queryForObject(
                """
                        SELECT COUNT(*)::integer
                        FROM appointments
                        WHERE tenant_id = ?
                        """,
                Integer.class,
                fixture.tenantId()
        );

        assertNotNull(count);

        return count;
    }

    private int countOccupyingBookings(
            Fixture fixture
    ) {

        Integer count = jdbc.queryForObject(
                """
                        SELECT COUNT(*)::integer
                        FROM appointments
                        WHERE tenant_id = ?
                          AND professional_id = ?
                          AND (
                              status IN (
                                  'CONFIRMED',
                                  'COMPLETED'
                              )
                              OR (
                                  status = 'PENDING_CONFIRMATION'
                                  AND expires_at > statement_timestamp()
                              )
                          )
                        """,
                Integer.class,
                fixture.tenantId(),
                fixture.professionalId()
        );

        assertNotNull(count);

        return count;
    }

    private int countAssociations(
            Fixture fixture
    ) {

        Integer count = jdbc.queryForObject(
                """
                        SELECT COUNT(*)::integer
                        FROM professional_services
                        WHERE tenant_id = ?
                          AND professional_id = ?
                          AND service_id = ?
                        """,
                Integer.class,
                fixture.tenantId(),
                fixture.professionalId(),
                fixture.serviceId()
        );

        assertNotNull(count);

        return count;
    }

    private boolean isVerificationConsumed(
            Fixture fixture,
            VerifiedToken verification
    ) {

        Boolean consumed = jdbc.queryForObject(
                """
                        SELECT consumed_at IS NOT NULL
                        FROM public_customer_verifications
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                Boolean.class,
                fixture.tenantId(),
                verification.verificationId()
        );

        assertNotNull(consumed);

        return consumed;
    }
}
