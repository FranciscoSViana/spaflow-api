package com.spaflow.access.application;

import com.spaflow.access.domain.model.SupportGrant;
import com.spaflow.access.support.SupportGrantIntegrationTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SupportGrantTransactionIntegrationTest
        extends SupportGrantIntegrationTestSupport {

    private static final String TEST_CONSTRAINT =
            "ck_support_test_reject_audit";

    private static final List<String> MULTIPLE_PERMISSIONS =
            List.of(
                    BOOKING_READ,
                    SERVICE_READ
            );

    @Test
    void shouldCommitGrantAndAuditTogether() {

        SupportGrant grant = createGrant(
                beneficiaryId,
                tenantA
        );

        assertNotNull(grant.id());

        assertEquals(
                1L,
                countGrants(beneficiaryId, tenantA)
        );

        assertEquals(
                1L,
                countGrantPermissions(grant.id())
        );

        assertEquals(
                DEFAULT_PERMISSIONS,
                findGrantPermissions(grant.id())
        );

        assertEquals(
                1L,
                countAudit(
                        beneficiaryId,
                        tenantA,
                        SUPPORT_GRANT_CREATED
                )
        );
    }

    @Test
    void shouldRollbackGrantWhenAuditFails() {

        long permissionsBefore =
                countAllPersistedPermissions();

        rejectAuditAction(SUPPORT_GRANT_CREATED);

        try {

            assertThrows(
                    DataIntegrityViolationException.class,
                    () -> createGrant(
                            beneficiaryId,
                            tenantA
                    )
            );

            assertEquals(
                    0L,
                    countGrants(beneficiaryId, tenantA)
            );

            assertEquals(
                    permissionsBefore,
                    countAllPersistedPermissions()
            );

            assertEquals(
                    0L,
                    countAudit(
                            beneficiaryId,
                            tenantA,
                            SUPPORT_GRANT_CREATED
                    )
            );

        } finally {

            removeAuditConstraint();
        }
    }

    @Test
    void shouldCommitRevocationAndAuditTogether() {

        SupportGrant grant = createGrant(
                beneficiaryId,
                tenantA
        );

        supportGrants.revoke(
                ownerAuthentication(),
                grant.id()
        );

        SupportGrant persisted =
                supportGrants.findById(
                        ownerAuthentication(),
                        grant.id()
                );

        assertNotNull(persisted.revokedAt());

        assertEquals(
                DEFAULT_PERMISSIONS,
                persisted.permissionCodes()
        );

        assertEquals(
                DEFAULT_PERMISSIONS,
                findGrantPermissions(grant.id())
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
                        SUPPORT_GRANT_REVOKED
                )
        );

        assertFalse(
                authorization.can(
                        beneficiaryAuthentication(),
                        BOOKING_READ,
                        tenantA
                )
        );
    }

    @Test
    void shouldRollbackRevocationWhenAuditFails() {

        SupportGrant grant = createGrant(
                beneficiaryId,
                tenantA
        );

        rejectAuditAction(SUPPORT_GRANT_REVOKED);

        try {

            assertThrows(
                    DataIntegrityViolationException.class,
                    () -> supportGrants.revoke(
                            ownerAuthentication(),
                            grant.id()
                    )
            );

            SupportGrant persisted =
                    supportGrants.findById(
                            ownerAuthentication(),
                            grant.id()
                    );

            assertNull(persisted.revokedAt());

            assertEquals(
                    DEFAULT_PERMISSIONS,
                    persisted.permissionCodes()
            );

            assertEquals(
                    DEFAULT_PERMISSIONS,
                    findGrantPermissions(grant.id())
            );

            assertEquals(
                    1L,
                    countActiveGrants(
                            beneficiaryId,
                            tenantA
                    )
            );

            assertEquals(
                    0L,
                    countAudit(
                            beneficiaryId,
                            tenantA,
                            SUPPORT_GRANT_REVOKED
                    )
            );

            assertEquals(
                    1L,
                    countAudit(
                            beneficiaryId,
                            tenantA,
                            SUPPORT_GRANT_CREATED
                    )
            );

            assertTrue(
                    authorization.can(
                            beneficiaryAuthentication(),
                            BOOKING_READ,
                            tenantA
                    )
            );

        } finally {

            removeAuditConstraint();
        }
    }

    @Test
    void shouldAllowRetryAfterCreationRollback() {

        long permissionsBefore =
                countAllPersistedPermissions();

        rejectAuditAction(SUPPORT_GRANT_CREATED);

        try {

            assertThrows(
                    DataIntegrityViolationException.class,
                    () -> createGrant(
                            beneficiaryId,
                            tenantA
                    )
            );

            assertEquals(
                    permissionsBefore,
                    countAllPersistedPermissions()
            );

        } finally {

            removeAuditConstraint();
        }

        SupportGrant grant = createGrant(
                beneficiaryId,
                tenantA
        );

        assertNotNull(grant.id());

        assertEquals(
                1L,
                countGrants(beneficiaryId, tenantA)
        );

        assertEquals(
                DEFAULT_PERMISSIONS,
                findGrantPermissions(grant.id())
        );

        assertEquals(
                permissionsBefore + 1L,
                countAllPersistedPermissions()
        );

        assertEquals(
                1L,
                countAudit(
                        beneficiaryId,
                        tenantA,
                        SUPPORT_GRANT_CREATED
                )
        );
    }

    @Test
    void shouldAllowRetryAfterRevocationRollback() {

        SupportGrant grant = createGrant(
                beneficiaryId,
                tenantA
        );

        rejectAuditAction(SUPPORT_GRANT_REVOKED);

        try {

            assertThrows(
                    DataIntegrityViolationException.class,
                    () -> supportGrants.revoke(
                            ownerAuthentication(),
                            grant.id()
                    )
            );

            assertTrue(
                    authorization.can(
                            beneficiaryAuthentication(),
                            BOOKING_READ,
                            tenantA
                    )
            );

        } finally {

            removeAuditConstraint();
        }

        supportGrants.revoke(
                ownerAuthentication(),
                grant.id()
        );

        SupportGrant persisted =
                supportGrants.findById(
                        ownerAuthentication(),
                        grant.id()
                );

        assertNotNull(persisted.revokedAt());

        assertEquals(
                DEFAULT_PERMISSIONS,
                persisted.permissionCodes()
        );

        assertEquals(
                DEFAULT_PERMISSIONS,
                findGrantPermissions(grant.id())
        );

        assertEquals(
                1L,
                countAudit(
                        beneficiaryId,
                        tenantA,
                        SUPPORT_GRANT_REVOKED
                )
        );

        assertFalse(
                authorization.can(
                        beneficiaryAuthentication(),
                        BOOKING_READ,
                        tenantA
                )
        );
    }

    // ========================================================
    // NOVOS CENARIOS DE INTEGRIDADE DAS PERMISSOES
    // ========================================================

    @Test
    void shouldCommitMultiplePermissionsAndAuditAtomically() {

        long permissionsBefore =
                countAllPersistedPermissions();

        SupportGrant grant = createGrant(
                beneficiaryId,
                tenantA,
                MULTIPLE_PERMISSIONS
        );

        SupportGrant persisted =
                supportGrants.findById(
                        ownerAuthentication(),
                        grant.id()
                );

        assertAll(
                () -> assertEquals(
                        1L,
                        countGrants(
                                beneficiaryId,
                                tenantA
                        )
                ),
                () -> assertEquals(
                        MULTIPLE_PERMISSIONS,
                        persisted.permissionCodes()
                ),
                () -> assertEquals(
                        MULTIPLE_PERMISSIONS,
                        findGrantPermissions(grant.id())
                ),
                () -> assertEquals(
                        permissionsBefore + 2L,
                        countAllPersistedPermissions()
                ),
                () -> assertEquals(
                        1L,
                        countAudit(
                                beneficiaryId,
                                tenantA,
                                SUPPORT_GRANT_CREATED
                        )
                ),
                () -> assertTrue(
                        authorization.can(
                                beneficiaryAuthentication(),
                                BOOKING_READ,
                                tenantA
                        )
                ),
                () -> assertTrue(
                        authorization.can(
                                beneficiaryAuthentication(),
                                SERVICE_READ,
                                tenantA
                        )
                )
        );
    }

    @Test
    void shouldRollbackAllPermissionsWhenCreationAuditFails() {

        long permissionsBefore =
                countAllPersistedPermissions();

        rejectAuditAction(SUPPORT_GRANT_CREATED);

        try {

            assertThrows(
                    DataIntegrityViolationException.class,
                    () -> createGrant(
                            beneficiaryId,
                            tenantA,
                            MULTIPLE_PERMISSIONS
                    )
            );

            assertAll(
                    () -> assertEquals(
                            0L,
                            countGrants(
                                    beneficiaryId,
                                    tenantA
                            )
                    ),
                    () -> assertEquals(
                            permissionsBefore,
                            countAllPersistedPermissions()
                    ),
                    () -> assertEquals(
                            0L,
                            countAudit(
                                    beneficiaryId,
                                    tenantA,
                                    SUPPORT_GRANT_CREATED
                            )
                    ),
                    () -> assertFalse(
                            authorization.can(
                                    beneficiaryAuthentication(),
                                    BOOKING_READ,
                                    tenantA
                            )
                    ),
                    () -> assertFalse(
                            authorization.can(
                                    beneficiaryAuthentication(),
                                    SERVICE_READ,
                                    tenantA
                            )
                    )
            );

        } finally {

            removeAuditConstraint();
        }
    }

    @Test
    void shouldPreserveAllPermissionsWhenRevocationAuditFails() {

        SupportGrant grant = createGrant(
                beneficiaryId,
                tenantA,
                MULTIPLE_PERMISSIONS
        );

        long permissionsBefore =
                countAllPersistedPermissions();

        rejectAuditAction(SUPPORT_GRANT_REVOKED);

        try {

            assertThrows(
                    DataIntegrityViolationException.class,
                    () -> supportGrants.revoke(
                            ownerAuthentication(),
                            grant.id()
                    )
            );

            SupportGrant persisted =
                    supportGrants.findById(
                            ownerAuthentication(),
                            grant.id()
                    );

            assertAll(
                    () -> assertNull(
                            persisted.revokedAt()
                    ),
                    () -> assertEquals(
                            MULTIPLE_PERMISSIONS,
                            persisted.permissionCodes()
                    ),
                    () -> assertEquals(
                            MULTIPLE_PERMISSIONS,
                            findGrantPermissions(grant.id())
                    ),
                    () -> assertEquals(
                            permissionsBefore,
                            countAllPersistedPermissions()
                    ),
                    () -> assertEquals(
                            1L,
                            countActiveGrants(
                                    beneficiaryId,
                                    tenantA
                            )
                    ),
                    () -> assertEquals(
                            0L,
                            countAudit(
                                    beneficiaryId,
                                    tenantA,
                                    SUPPORT_GRANT_REVOKED
                            )
                    ),
                    () -> assertTrue(
                            authorization.can(
                                    beneficiaryAuthentication(),
                                    BOOKING_READ,
                                    tenantA
                            )
                    ),
                    () -> assertTrue(
                            authorization.can(
                                    beneficiaryAuthentication(),
                                    SERVICE_READ,
                                    tenantA
                            )
                    )
            );

        } finally {

            removeAuditConstraint();
        }
    }

    // ========================================================
    // HELPERS
    // ========================================================

    private long countAllPersistedPermissions() {

        Long result = jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                        FROM access_support_grant_permissions
                        """,
                Long.class
        );

        assertNotNull(result);

        return result;
    }

    private void rejectAuditAction(String action) {

        if (!SUPPORT_GRANT_CREATED.equals(action)
                && !SUPPORT_GRANT_REVOKED.equals(action)) {

            throw new IllegalArgumentException(
                    "Acao de auditoria invalida"
            );
        }

        jdbc.execute(
                """
                        ALTER TABLE access_audit_events
                        ADD CONSTRAINT %s
                        CHECK (
                            action <> '%s'
                            OR target_user_id IS DISTINCT FROM '%s'::uuid
                        )
                        NOT VALID
                        """.formatted(
                        TEST_CONSTRAINT,
                        action,
                        beneficiaryId
                )
        );
    }

    private void removeAuditConstraint() {

        jdbc.execute(
                """
                        ALTER TABLE access_audit_events
                        DROP CONSTRAINT IF EXISTS %s
                        """.formatted(TEST_CONSTRAINT)
        );
    }
}
