package com.spaflow.access.application;

import com.spaflow.access.domain.model.SupportGrant;
import com.spaflow.access.support.SupportGrantIntegrationTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(value = 60, unit = TimeUnit.SECONDS)
class SupportGrantConcurrencyIntegrationTest
        extends SupportGrantIntegrationTestSupport {

    @Test
    void shouldPreventConcurrentDuplicateGrants()
            throws Exception {

        var command = command(
                beneficiaryId,
                tenantA
        );

        List<Integer> results = concurrently(
                () -> createStatus(command),
                () -> createStatus(command)
        );

        assertEquals(
                1L,
                results.stream()
                        .filter(status -> status == 201)
                        .count()
        );

        assertEquals(
                1L,
                results.stream()
                        .filter(status -> status == 409)
                        .count()
        );

        assertEquals(
                1L,
                countGrants(beneficiaryId, tenantA)
        );

        assertEquals(
                1L,
                countActiveGrants(beneficiaryId, tenantA)
        );

        assertEquals(
                1L,
                countAudit(
                        beneficiaryId,
                        tenantA,
                        "SUPPORT_GRANT_CREATED"
                )
        );
    }

    @Test
    void shouldAllowConcurrentGrantsForDifferentTenants()
            throws Exception {

        List<Integer> results = concurrently(
                () -> createStatus(
                        command(beneficiaryId, tenantA)
                ),
                () -> createStatus(
                        command(beneficiaryId, tenantB)
                )
        );

        assertEquals(
                List.of(201, 201),
                results
        );

        assertEquals(
                1L,
                countActiveGrants(beneficiaryId, tenantA)
        );

        assertEquals(
                1L,
                countActiveGrants(beneficiaryId, tenantB)
        );
    }

    @Test
    void shouldAllowConcurrentGrantsForDifferentBeneficiaries()
            throws Exception {

        List<Integer> results = concurrently(
                () -> createStatus(
                        command(beneficiaryId, tenantA)
                ),
                () -> createStatus(
                        command(otherBeneficiaryId, tenantA)
                )
        );

        assertEquals(
                List.of(201, 201),
                results
        );

        assertEquals(
                1L,
                countActiveGrants(beneficiaryId, tenantA)
        );

        assertEquals(
                1L,
                countActiveGrants(
                        otherBeneficiaryId,
                        tenantA
                )
        );
    }

    @Test
    void shouldMakeConcurrentRevocationIdempotent()
            throws Exception {

        SupportGrant grant = createGrant(
                beneficiaryId,
                tenantA
        );

        List<Integer> results = concurrently(
                () -> revokeStatus(grant),
                () -> revokeStatus(grant)
        );

        assertEquals(
                List.of(204, 204),
                results
        );

        assertEquals(
                0L,
                countActiveGrants(beneficiaryId, tenantA)
        );

        assertEquals(
                1L,
                countAudit(
                        beneficiaryId,
                        tenantA,
                        "SUPPORT_GRANT_REVOKED"
                )
        );

        SupportGrant persisted = supportGrants.findById(
                ownerAuthentication(),
                grant.id()
        );

        assertNotNull(persisted.revokedAt());
    }

    @Test
    void shouldPreserveIntegrityDuringCreateAndRevoke()
            throws Exception {

        SupportGrant original = createGrant(
                beneficiaryId,
                tenantA
        );

        List<Integer> results = concurrently(
                () -> createStatus(
                        command(beneficiaryId, tenantA)
                ),
                () -> revokeStatus(original)
        );

        int creationStatus = results.get(0);

        assertTrue(
                creationStatus == 201
                        || creationStatus == 409
        );

        assertEquals(204, results.get(1));

        long expectedActive =
                creationStatus == 201 ? 1L : 0L;

        long expectedTotal =
                creationStatus == 201 ? 2L : 1L;

        assertEquals(
                expectedActive,
                countActiveGrants(beneficiaryId, tenantA)
        );

        assertEquals(
                expectedTotal,
                countGrants(beneficiaryId, tenantA)
        );

        assertEquals(
                expectedTotal,
                countAudit(
                        beneficiaryId,
                        tenantA,
                        "SUPPORT_GRANT_CREATED"
                )
        );

        assertEquals(
                1L,
                countAudit(
                        beneficiaryId,
                        tenantA,
                        "SUPPORT_GRANT_REVOKED"
                )
        );

        assertNotNull(
                supportGrants.findById(
                        ownerAuthentication(),
                        original.id()
                ).revokedAt()
        );
    }

    private int createStatus(
            com.spaflow.access.application.port.in
                    .SupportGrantUseCase.GrantCommand command
    ) {

        try {

            supportGrants.create(
                    ownerAuthentication(),
                    command
            );

            return 201;

        } catch (ResponseStatusException exception) {

            return exception.getStatusCode().value();
        }
    }

    private int revokeStatus(SupportGrant grant) {

        try {

            supportGrants.revoke(
                    ownerAuthentication(),
                    grant.id()
            );

            return 204;

        } catch (ResponseStatusException exception) {

            return exception.getStatusCode().value();
        }
    }

    private List<Integer> concurrently(
            Callable<Integer> first,
            Callable<Integer> second
    ) throws Exception {

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

        CountDownLatch ready = new CountDownLatch(2);

        CountDownLatch start = new CountDownLatch(1);

        try {

            Future<Integer> firstFuture = executor.submit(
                    synchronizedTask(first, ready, start)
            );

            Future<Integer> secondFuture = executor.submit(
                    synchronizedTask(second, ready, start)
            );

            assertTrue(
                    ready.await(10, TimeUnit.SECONDS),
                    "Threads nao ficaram prontas"
            );

            start.countDown();

            return List.of(
                    firstFuture.get(20, TimeUnit.SECONDS),
                    secondFuture.get(20, TimeUnit.SECONDS)
            );

        } finally {

            start.countDown();

            executor.shutdownNow();

            assertTrue(
                    executor.awaitTermination(
                            10,
                            TimeUnit.SECONDS
                    ),
                    "Executor nao foi encerrado"
            );
        }
    }

    private Callable<Integer> synchronizedTask(
            Callable<Integer> operation,
            CountDownLatch ready,
            CountDownLatch start
    ) {

        return () -> {

            ready.countDown();

            if (!start.await(10, TimeUnit.SECONDS)) {

                throw new IllegalStateException(
                        "Timeout aguardando inicio concorrente"
                );
            }

            return operation.call();
        };
    }
}
