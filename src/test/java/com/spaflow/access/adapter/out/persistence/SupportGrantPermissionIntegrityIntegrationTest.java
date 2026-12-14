package com.spaflow.access.adapter.out.persistence;

import com.spaflow.access.domain.model.SupportGrant;
import com.spaflow.access.support.SupportGrantIntegrationTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class SupportGrantPermissionIntegrityIntegrationTest
        extends SupportGrantIntegrationTestSupport {

    @Test
    void shouldHaveAppliedBothSupportPermissionMigrations() {

        Long count = jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                        FROM flyway_schema_history
                        WHERE version IN ('071', '072', '71', '72')
                          AND success = true
                        """,
                Long.class
        );

        assertEquals(2L, count);
    }

    @Test
    void shouldPersistAllExplicitPermissions() {

        SupportGrant grant = createGrant(
                beneficiaryId,
                tenantA,
                List.of(
                        SERVICE_READ,
                        BOOKING_READ,
                        AVAILABILITY_READ
                )
        );

        assertAll(
                () -> assertEquals(
                        3L,
                        countGrantPermissions(grant.id())
                ),
                () -> assertEquals(
                        List.of(
                                AVAILABILITY_READ,
                                BOOKING_READ,
                                SERVICE_READ
                        ),
                        findGrantPermissions(grant.id())
                )
        );
    }

    @Test
    void shouldRejectGrantWithoutPermissionsAtCommit() {

        UUID grantId = UUID.randomUUID();

        assertThrows(
                RuntimeException.class,
                () -> newTransactionTemplate()
                        .executeWithoutResult(status ->
                                insertRawGrant(grantId)
                        )
        );

        assertEquals(
                0L,
                countGrants(beneficiaryId, tenantA)
        );
    }

    @Test
    void shouldAcceptGrantAndPermissionsInSameTransaction() {

        UUID grantId = UUID.randomUUID();

        newTransactionTemplate()
                .executeWithoutResult(status -> {

                    insertRawGrant(grantId);

                    insertRawPermission(
                            grantId,
                            BOOKING_READ
                    );

                    insertRawPermission(
                            grantId,
                            SERVICE_READ
                    );
                });

        assertAll(
                () -> assertEquals(
                        1L,
                        countGrants(beneficiaryId, tenantA)
                ),
                () -> assertEquals(
                        2L,
                        countGrantPermissions(grantId)
                )
        );
    }

    @Test
    void shouldRejectAppendingPermissionAfterCreation() {

        SupportGrant grant =
                createGrant(beneficiaryId, tenantA);

        assertThrows(
                DataAccessException.class,
                () -> insertRawPermission(
                        grant.id(),
                        SERVICE_READ
                )
        );

        assertEquals(
                List.of(BOOKING_READ),
                findGrantPermissions(grant.id())
        );
    }

    @Test
    void shouldRejectChangingExistingPermission() {

        SupportGrant grant =
                createGrant(beneficiaryId, tenantA);

        assertThrows(
                DataAccessException.class,
                () -> jdbc.update(
                        """
                                UPDATE access_support_grant_permissions
                                SET permission_code = ?
                                WHERE grant_id = ?
                                  AND permission_code = ?
                                """,
                        SERVICE_READ,
                        grant.id(),
                        BOOKING_READ
                )
        );

        assertEquals(
                List.of(BOOKING_READ),
                findGrantPermissions(grant.id())
        );
    }

    @Test
    void shouldRejectDeletingExistingPermission() {

        SupportGrant grant =
                createGrant(beneficiaryId, tenantA);

        assertThrows(
                DataAccessException.class,
                () -> jdbc.update(
                        """
                                DELETE FROM access_support_grant_permissions
                                WHERE grant_id = ?
                                  AND permission_code = ?
                                """,
                        grant.id(),
                        BOOKING_READ
                )
        );

        assertEquals(
                1L,
                countGrantPermissions(grant.id())
        );
    }

    @Test
    void shouldRejectDeletingGrantWithPermissionHistory() {

        SupportGrant grant =
                createGrant(beneficiaryId, tenantA);

        supportGrants.revoke(
                ownerAuthentication(),
                grant.id()
        );

        assertThrows(
                DataAccessException.class,
                () -> jdbc.update(
                        """
                                DELETE FROM access_support_grants
                                WHERE id = ?
                                """,
                        grant.id()
                )
        );

        assertEquals(
                1L,
                countGrantPermissions(grant.id())
        );
    }

    @Test
    void shouldRejectDuplicatePermissionInCreationTransaction() {

        UUID grantId = UUID.randomUUID();

        assertThrows(
                DataAccessException.class,
                () -> newTransactionTemplate()
                        .executeWithoutResult(status -> {

                            insertRawGrant(grantId);

                            insertRawPermission(
                                    grantId,
                                    BOOKING_READ
                            );

                            insertRawPermission(
                                    grantId,
                                    BOOKING_READ
                            );
                        })
        );

        assertAll(
                () -> assertEquals(
                        0L,
                        countGrants(beneficiaryId, tenantA)
                ),
                () -> assertEquals(
                        0L,
                        countGrantPermissions(grantId)
                )
        );
    }

    @Test
    void shouldRejectPermissionOutsideAllowedCatalog() {

        UUID grantId = UUID.randomUUID();

        assertThrows(
                DataAccessException.class,
                () -> newTransactionTemplate()
                        .executeWithoutResult(status -> {

                            insertRawGrant(grantId);

                            insertRawPermission(
                                    grantId,
                                    "tenant.finance.read"
                            );
                        })
        );

        assertEquals(
                0L,
                countGrants(beneficiaryId, tenantA)
        );
    }

    @Test
    void shouldRejectPlatformPermissionInAllowedCatalog() {

        assertThrows(
                DataAccessException.class,
                () -> jdbc.update(
                        """
                                INSERT INTO access_support_allowed_permissions (
                                    permission_code,
                                    enabled
                                )
                                VALUES (?, true)
                                """,
                        "platform.support.grant"
                )
        );
    }

    @Test
    void shouldRejectUnknownPermissionInAllowedCatalog() {

        assertThrows(
                DataAccessException.class,
                () -> jdbc.update(
                        """
                                INSERT INTO access_support_allowed_permissions (
                                    permission_code,
                                    enabled
                                )
                                VALUES (?, true)
                                """,
                        "tenant.unknown.permission"
                )
        );
    }

    @Test
    void shouldRejectDisabledPermissionDuringCreation() {

        UUID grantId = UUID.randomUUID();

        try {

            setCatalogEnabled(
                    BOOKING_READ,
                    false
            );

            assertThrows(
                    DataAccessException.class,
                    () -> newTransactionTemplate()
                            .executeWithoutResult(status -> {

                                insertRawGrant(grantId);

                                insertRawPermission(
                                        grantId,
                                        BOOKING_READ
                                );
                            })
            );

            assertEquals(
                    0L,
                    countGrants(beneficiaryId, tenantA)
            );

        } finally {

            setCatalogEnabled(
                    BOOKING_READ,
                    true
            );
        }
    }

    @Test
    void shouldRejectDisabledPermissionThroughApplication() {

        try {

            setCatalogEnabled(
                    BOOKING_READ,
                    false
            );

            assertThrows(
                    ResponseStatusException.class,
                    () -> createGrant(
                            beneficiaryId,
                            tenantA
                    )
            );

            assertEquals(
                    0L,
                    countGrants(beneficiaryId, tenantA)
            );

        } finally {

            setCatalogEnabled(
                    BOOKING_READ,
                    true
            );
        }
    }

    @Test
    void shouldRollbackValidPermissionWhenAnotherPermissionFails() {

        UUID grantId = UUID.randomUUID();

        assertThrows(
                DataAccessException.class,
                () -> newTransactionTemplate()
                        .executeWithoutResult(status -> {

                            insertRawGrant(grantId);

                            insertRawPermission(
                                    grantId,
                                    BOOKING_READ
                            );

                            insertRawPermission(
                                    grantId,
                                    "tenant.finance.read"
                            );
                        })
        );

        assertAll(
                () -> assertEquals(
                        0L,
                        countGrants(beneficiaryId, tenantA)
                ),
                () -> assertEquals(
                        0L,
                        countGrantPermissions(grantId)
                )
        );
    }

    @Test
    void shouldPreservePermissionsAfterRevocation() {

        SupportGrant grant = createGrant(
                beneficiaryId,
                tenantA,
                List.of(
                        BOOKING_READ,
                        SERVICE_READ
                )
        );

        supportGrants.revoke(
                ownerAuthentication(),
                grant.id()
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
                        List.of(
                                BOOKING_READ,
                                SERVICE_READ
                        ),
                        findGrantPermissions(grant.id())
                )
        );
    }

    @Test
    void shouldPreservePermissionsAfterExpiration() {

        SupportGrant grant =
                createGrant(beneficiaryId, tenantA);

        expireGrant(grant.id());

        assertAll(
                () -> assertEquals(
                        0L,
                        countActiveGrants(
                                beneficiaryId,
                                tenantA
                        )
                ),
                () -> assertEquals(
                        List.of(BOOKING_READ),
                        findGrantPermissions(grant.id())
                )
        );
    }

    @Test
    void shouldPersistPermissionCodesInCreationAudit() {

        SupportGrant grant = createGrant(
                beneficiaryId,
                tenantA,
                List.of(
                        BOOKING_READ,
                        SERVICE_READ
                )
        );

        List<String> auditPermissions = jdbc.queryForList(
                """
                        SELECT permission_code
                        FROM access_audit_events a
                        CROSS JOIN LATERAL
                            jsonb_array_elements_text(
                                a.details -> 'permissionCodes'
                            ) AS p(permission_code)
                        WHERE a.action = 'SUPPORT_GRANT_CREATED'
                          AND a.details ->> 'grantId' = ?
                        ORDER BY permission_code
                        """,
                String.class,
                grant.id().toString()
        );

        assertEquals(
                List.of(
                        BOOKING_READ,
                        SERVICE_READ
                ),
                auditPermissions
        );
    }

    private void insertRawGrant(UUID grantId) {

        assertEquals(
                1,
                jdbc.update(
                        """
                                INSERT INTO access_support_grants (
                                    id,
                                    user_id,
                                    tenant_id,
                                    granted_by,
                                    reason,
                                    expires_at,
                                    created_at
                                )
                                VALUES (
                                    ?, ?, ?, ?, ?,
                                    clock_timestamp() + interval '1 hour',
                                    clock_timestamp()
                                )
                                """,
                        grantId,
                        beneficiaryId,
                        tenantA,
                        ownerId,
                        "Teste de integridade transacional"
                )
        );
    }

    private void insertRawPermission(
            UUID grantId,
            String permissionCode
    ) {

        jdbc.update(
                """
                        INSERT INTO access_support_grant_permissions (
                            grant_id,
                            permission_code
                        )
                        VALUES (?, ?)
                        """,
                grantId,
                permissionCode
        );
    }

    private void setCatalogEnabled(
            String permissionCode,
            boolean enabled
    ) {

        assertEquals(
                1,
                jdbc.update(
                        """
                                UPDATE access_support_allowed_permissions
                                SET enabled = ?
                                WHERE permission_code = ?
                                """,
                        enabled,
                        permissionCode
                )
        );
    }
}
