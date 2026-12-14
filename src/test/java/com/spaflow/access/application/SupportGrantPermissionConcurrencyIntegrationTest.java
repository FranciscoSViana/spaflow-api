package com.spaflow.access.application;

import com.spaflow.access.domain.model.SupportGrant;
import com.spaflow.access.support.SupportGrantIntegrationTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(60)
class SupportGrantPermissionConcurrencyIntegrationTest
        extends SupportGrantIntegrationTestSupport {

    @Test
    void shouldNotMergePermissionsFromConcurrentGrants()
            throws Exception {

        List<Integer> results = concurrently(

                () -> createWithPermissions(
                        List.of(BOOKING_READ)
                ),

                () -> createWithPermissions(
                        List.of(SERVICE_READ)
                )
        );

        assertEquals(
                List.of(201, 409),
                results.stream().sorted().toList()
        );

        assertEquals(
                1L,
                countActiveGrants(
                        beneficiaryId,
                        tenantA
                )
        );

        boolean bookingAuthorized = authorization.can(
                beneficiaryAuthentication(),
                BOOKING_READ,
                tenantA
        );

        boolean serviceAuthorized = authorization.can(
                beneficiaryAuthentication(),
                SERVICE_READ,
                tenantA
        );

        assertTrue(
                bookingAuthorized ^ serviceAuthorized,
                "Somente as permissoes da concessao vencedora devem valer"
        );
    }

    @Test
    void shouldPreserveTenantIsolationDuringConcurrentCreation()
            throws Exception {

        List<Integer> results = concurrently(

                () -> {

                    createGrant(
                            beneficiaryId,
                            tenantA,
                            List.of(BOOKING_READ)
                    );

                    return 201;
                },

                () -> {

                    createGrant(
                            beneficiaryId,
                            tenantB,
                            List.of(SERVICE_READ)
                    );

                    return 201;
                }
        );

        assertEquals(
                List.of(201, 201),
                results
        );

        var authentication = beneficiaryAuthentication();

        assertAll(
                () -> assertTrue(
                        authorization.can(
                                authentication,
                                BOOKING_READ,
                                tenantA
                        )
                ),
                () -> assertFalse(
                        authorization.can(
                                authentication,
                                SERVICE_READ,
                                tenantA
                        )
                ),
                () -> assertTrue(
                        authorization.can(
                                authentication,
                                SERVICE_READ,
                                tenantB
                        )
                ),
                () -> assertFalse(
                        authorization.can(
                                authentication,
                                BOOKING_READ,
                                tenantB
                        )
                )
        );
    }

    @Test
    void shouldPreservePermissionHistoryDuringConcurrentRevocation()
            throws Exception {

        SupportGrant grant = createGrant(
                beneficiaryId,
                tenantA,
                List.of(
                        BOOKING_READ,
                        SERVICE_READ
                )
        );

        List<Integer> results = concurrently(

                () -> {

                    supportGrants.revoke(
                            ownerAuthentication(),
                            grant.id()
                    );

                    return 204;
                },

                () -> {

                    supportGrants.revoke(
                            ownerAuthentication(),
                            grant.id()
                    );

                    return 204;
                }
        );

        assertEquals(
                List.of(204, 204),
                results
        );

        assertAll(
                () -> assertEquals(
                        0L,
                        countActiveGrants(
                                beneficiaryId,
                                tenantA
                        )
                ),
                () -> assertEquals(
                        2L,
                        countGrantPermissions(grant.id())
                ),
                () -> assertEquals(
                        1L,
                        countAudit(
                                beneficiaryId,
                                tenantA,
                                SUPPORT_GRANT_REVOKED
                        )
                )
        );
    }

    @Test
    void shouldNotLeavePartialGrantWhenCatalogIsDisabledConcurrently()
            throws Exception {

        try {

            List<Integer> results = concurrently(

                    () -> createWithPermissions(
                            List.of(
                                    BOOKING_READ,
                                    SERVICE_READ
                            )
                    ),

                    () -> {

                        assertEquals(
                                1,
                                jdbc.update(
                                        """
                                                UPDATE access_support_allowed_permissions
                                                SET enabled = false
                                                WHERE permission_code = ?
                                                """,
                                        SERVICE_READ
                                )
                        );

                        return 204;
                    }
            );

            int creationStatus = results.getFirst();

            assertEquals(
                    204,
                    results.getLast()
            );

            long grantCount = countGrants(
                    beneficiaryId,
                    tenantA
            );

            Long permissionCount = jdbc.queryForObject(
                    """
                            SELECT COUNT(*)
                            FROM access_support_grant_permissions gp
                            JOIN access_support_grants g
                              ON g.id = gp.grant_id
                            WHERE g.user_id = ?
                              AND g.tenant_id = ?
                            """,
                    Long.class,
                    beneficiaryId,
                    tenantA
            );

            if (creationStatus == 201) {

                assertEquals(1L, grantCount);

                assertEquals(2L, permissionCount);

                assertEquals(
                        1L,
                        countAudit(
                                beneficiaryId,
                                tenantA,
                                SUPPORT_GRANT_CREATED
                        )
                );

            } else {

                assertTrue(
                        creationStatus >= 400
                                && creationStatus < 500,
                        "Esperada rejeicao de negocio"
                );

                assertEquals(0L, grantCount);

                assertEquals(0L, permissionCount);

                assertEquals(
                        0L,
                        countAudit(
                                beneficiaryId,
                                tenantA,
                                SUPPORT_GRANT_CREATED
                        )
                );
            }

            assertFalse(
                    authorization.can(
                            beneficiaryAuthentication(),
                            SERVICE_READ,
                            tenantA
                    )
            );

        } finally {

            jdbc.update(
                    """
                            UPDATE access_support_allowed_permissions
                            SET enabled = true
                            WHERE permission_code = ?
                            """,
                    SERVICE_READ
            );
        }
    }

    private int createWithPermissions(
            List<String> permissionCodes
    ) {

        try {

            createGrant(
                    beneficiaryId,
                    tenantA,
                    permissionCodes
            );

            return 201;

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

        CountDownLatch ready =
                new CountDownLatch(2);

        CountDownLatch start =
                new CountDownLatch(1);

        try {

            Future<Integer> firstFuture = executor.submit(
                    () -> executeAfterSignal(
                            first,
                            ready,
                            start
                    )
            );

            Future<Integer> secondFuture = executor.submit(
                    () -> executeAfterSignal(
                            second,
                            ready,
                            start
                    )
            );

            assertTrue(
                    ready.await(10, TimeUnit.SECONDS),
                    "Workers nao ficaram prontos"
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
                    "Executor nao finalizado"
            );
        }
    }

    private Integer executeAfterSignal(
            Callable<Integer> operation,
            CountDownLatch ready,
            CountDownLatch start
    ) throws Exception {

        ready.countDown();

        if (!start.await(10, TimeUnit.SECONDS)) {

            throw new IllegalStateException(
                    "Timeout aguardando inicio concorrente"
            );
        }

        return operation.call();
    }
}
