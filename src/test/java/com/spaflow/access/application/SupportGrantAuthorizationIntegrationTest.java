package com.spaflow.access.application;

import com.spaflow.access.domain.model.SupportGrant;
import com.spaflow.access.support.SupportGrantIntegrationTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SupportGrantAuthorizationIntegrationTest
        extends SupportGrantIntegrationTestSupport {

    @Test
    void shouldAuthorizeExplicitPermissionWithoutOverride() {

        createGrant(beneficiaryId, tenantA);

        assertTrue(
                authorization.can(
                        beneficiaryAuthentication(),
                        BOOKING_READ,
                        tenantA
                )
        );
    }

    @Test
    void shouldAuthorizeExplicitPermissionWithAllowOverride() {

        createGrant(beneficiaryId, tenantA);

        setOverride(
                beneficiaryId,
                tenantA,
                BOOKING_READ,
                "ALLOW"
        );

        assertTrue(
                authorization.can(
                        beneficiaryAuthentication(),
                        BOOKING_READ,
                        tenantA
                )
        );
    }

    @Test
    void shouldRejectAllowOverrideWithoutGrant() {

        setOverride(
                beneficiaryId,
                tenantA,
                BOOKING_READ,
                "ALLOW"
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
    void shouldRejectAllowOverrideForPermissionOutsideGrant() {

        createGrant(beneficiaryId, tenantA);

        setOverride(
                beneficiaryId,
                tenantA,
                SERVICE_READ,
                "ALLOW"
        );

        assertFalse(
                authorization.can(
                        beneficiaryAuthentication(),
                        SERVICE_READ,
                        tenantA
                )
        );
    }

    @Test
    void shouldGivePrecedenceToDenyOverride() {

        createGrant(beneficiaryId, tenantA);

        setOverride(
                beneficiaryId,
                tenantA,
                BOOKING_READ,
                "DENY"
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
    void shouldRejectPermissionAfterChangingAllowToDeny() {

        createGrant(beneficiaryId, tenantA);

        var authentication = beneficiaryAuthentication();

        setOverride(
                beneficiaryId,
                tenantA,
                BOOKING_READ,
                "ALLOW"
        );

        assertTrue(
                authorization.can(
                        authentication,
                        BOOKING_READ,
                        tenantA
                )
        );

        setOverride(
                beneficiaryId,
                tenantA,
                BOOKING_READ,
                "DENY"
        );

        assertFalse(
                authorization.can(
                        authentication,
                        BOOKING_READ,
                        tenantA
                )
        );
    }

    @Test
    void shouldPreserveExplicitPermissionAfterRemovingAllow() {

        createGrant(beneficiaryId, tenantA);

        setOverride(
                beneficiaryId,
                tenantA,
                BOOKING_READ,
                "ALLOW"
        );

        removeOverride(
                beneficiaryId,
                tenantA,
                BOOKING_READ
        );

        assertTrue(
                authorization.can(
                        beneficiaryAuthentication(),
                        BOOKING_READ,
                        tenantA
                )
        );
    }

    @Test
    void shouldRestoreExplicitPermissionAfterRemovingDeny() {

        createGrant(beneficiaryId, tenantA);

        setOverride(
                beneficiaryId,
                tenantA,
                BOOKING_READ,
                "DENY"
        );

        assertFalse(
                authorization.can(
                        beneficiaryAuthentication(),
                        BOOKING_READ,
                        tenantA
                )
        );

        removeOverride(
                beneficiaryId,
                tenantA,
                BOOKING_READ
        );

        assertTrue(
                authorization.can(
                        beneficiaryAuthentication(),
                        BOOKING_READ,
                        tenantA
                )
        );
    }

    @Test
    void shouldRejectExpiredGrant() {

        SupportGrant grant =
                createGrant(beneficiaryId, tenantA);

        var authentication = beneficiaryAuthentication();

        assertTrue(
                authorization.can(
                        authentication,
                        BOOKING_READ,
                        tenantA
                )
        );

        expireGrant(grant.id());

        assertFalse(
                authorization.can(
                        authentication,
                        BOOKING_READ,
                        tenantA
                )
        );
    }

    @Test
    void shouldRejectRevokedGrantUsingSameAuthentication() {

        SupportGrant grant =
                createGrant(beneficiaryId, tenantA);

        var authentication = beneficiaryAuthentication();

        assertTrue(
                authorization.can(
                        authentication,
                        BOOKING_READ,
                        tenantA
                )
        );

        supportGrants.revoke(
                ownerAuthentication(),
                grant.id()
        );

        assertFalse(
                authorization.can(
                        authentication,
                        BOOKING_READ,
                        tenantA
                )
        );
    }

    @Test
    void shouldRejectPermissionForAnotherTenant() {

        createGrant(beneficiaryId, tenantA);

        assertFalse(
                authorization.can(
                        beneficiaryAuthentication(),
                        BOOKING_READ,
                        tenantB
                )
        );
    }

    @Test
    void shouldRejectAllowOverrideForAnotherTenant() {

        createGrant(beneficiaryId, tenantA);

        setOverride(
                beneficiaryId,
                tenantB,
                BOOKING_READ,
                "ALLOW"
        );

        assertAll(
                () -> assertTrue(
                        authorization.can(
                                beneficiaryAuthentication(),
                                BOOKING_READ,
                                tenantA
                        )
                ),
                () -> assertFalse(
                        authorization.can(
                                beneficiaryAuthentication(),
                                BOOKING_READ,
                                tenantB
                        )
                )
        );
    }

    @Test
    void shouldIgnoreDenyOverrideFromAnotherTenant() {

        createGrant(beneficiaryId, tenantA);

        setOverride(
                beneficiaryId,
                tenantB,
                BOOKING_READ,
                "DENY"
        );

        assertTrue(
                authorization.can(
                        beneficiaryAuthentication(),
                        BOOKING_READ,
                        tenantA
                )
        );
    }

    @Test
    void shouldRejectGrantBelongingToAnotherBeneficiary() {

        createGrant(otherBeneficiaryId, tenantA);

        assertFalse(
                authorization.can(
                        beneficiaryAuthentication(),
                        BOOKING_READ,
                        tenantA
                )
        );
    }

    @Test
    void shouldRejectSuspendedPlatformMembership() {

        createGrant(beneficiaryId, tenantA);

        jdbc.update(
                """
                        UPDATE platform_access_memberships
                        SET status = 'SUSPENDED'
                        WHERE user_id = ?
                        """,
                beneficiaryId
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
    void shouldRejectRemovedPlatformMembership() {

        createGrant(beneficiaryId, tenantA);

        jdbc.update(
                """
                        DELETE FROM platform_access_memberships
                        WHERE user_id = ?
                        """,
                beneficiaryId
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
    void shouldRejectBlockedBeneficiary() {

        createGrant(beneficiaryId, tenantA);

        jdbc.update(
                """
                        UPDATE users
                        SET status = 'BLOCKED'
                        WHERE id = ?
                        """,
                beneficiaryId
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
    void shouldRejectUnverifiedBeneficiary() {

        createGrant(beneficiaryId, tenantA);

        jdbc.update(
                """
                        UPDATE users
                        SET email_verified_at = NULL
                        WHERE id = ?
                        """,
                beneficiaryId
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
    void shouldRejectSuspendedTenant() {

        createGrant(beneficiaryId, tenantA);

        jdbc.update(
                """
                        UPDATE tenants
                        SET status = 'SUSPENDED'
                        WHERE id = ?
                        """,
                tenantA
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
    void shouldRejectUnrelatedPermission() {

        createGrant(beneficiaryId, tenantA);

        assertFalse(
                authorization.can(
                        beneficiaryAuthentication(),
                        SERVICE_READ,
                        tenantA
                )
        );
    }

    @Test
    void shouldAuthorizeMultipleExplicitPermissions() {

        createGrant(
                beneficiaryId,
                tenantA,
                List.of(
                        BOOKING_READ,
                        SERVICE_READ,
                        AVAILABILITY_READ
                )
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
                () -> assertTrue(
                        authorization.can(
                                authentication,
                                SERVICE_READ,
                                tenantA
                        )
                ),
                () -> assertTrue(
                        authorization.can(
                                authentication,
                                AVAILABILITY_READ,
                                tenantA
                        )
                ),
                () -> assertFalse(
                        authorization.can(
                                authentication,
                                SETTINGS_READ,
                                tenantA
                        )
                )
        );
    }

    @Test
    void shouldApplyDenyOnlyToMatchingPermission() {

        createGrant(
                beneficiaryId,
                tenantA,
                List.of(
                        BOOKING_READ,
                        SERVICE_READ
                )
        );

        setOverride(
                beneficiaryId,
                tenantA,
                BOOKING_READ,
                "DENY"
        );

        assertAll(
                () -> assertFalse(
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
    void shouldAuthorizeWithoutPermanentTenantMembership() {

        createGrant(beneficiaryId, tenantA);

        assertEquals(
                0L,
                jdbc.queryForObject(
                        """
                                SELECT COUNT(*)
                                FROM tenant_memberships
                                WHERE user_id = ?
                                  AND tenant_id = ?
                                """,
                        Long.class,
                        beneficiaryId,
                        tenantA
                )
        );

        assertTrue(
                authorization.can(
                        beneficiaryAuthentication(),
                        BOOKING_READ,
                        tenantA
                )
        );
    }

    @Test
    void shouldNotInheritPermissionsFromRevokedGrant() {

        SupportGrant first = createGrant(
                beneficiaryId,
                tenantA,
                List.of(
                        BOOKING_READ,
                        SERVICE_READ
                )
        );

        supportGrants.revoke(
                ownerAuthentication(),
                first.id()
        );

        SupportGrant second = createGrant(
                beneficiaryId,
                tenantA,
                List.of(AVAILABILITY_READ)
        );

        assertNotEquals(first.id(), second.id());

        var authentication = beneficiaryAuthentication();

        assertAll(
                () -> assertFalse(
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
                                AVAILABILITY_READ,
                                tenantA
                        )
                )
        );
    }

    @Test
    void shouldRejectDisabledCatalogPermission() {

        createGrant(beneficiaryId, tenantA);

        var authentication = beneficiaryAuthentication();

        assertTrue(
                authorization.can(
                        authentication,
                        BOOKING_READ,
                        tenantA
                )
        );

        try {

            assertEquals(
                    1,
                    jdbc.update(
                            """
                                    UPDATE access_support_allowed_permissions
                                    SET enabled = false
                                    WHERE permission_code = ?
                                    """,
                            BOOKING_READ
                    )
            );

            assertFalse(
                    authorization.can(
                            authentication,
                            BOOKING_READ,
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
                    BOOKING_READ
            );
        }
    }

    @Test
    void shouldNotAuthorizeFinancialPermissionThroughAllow() {

        createGrant(beneficiaryId, tenantA);

        String financialPermission =
                "tenant.finance.read";

        setOverride(
                beneficiaryId,
                tenantA,
                financialPermission,
                "ALLOW"
        );

        assertFalse(
                authorization.can(
                        beneficiaryAuthentication(),
                        financialPermission,
                        tenantA
                )
        );
    }

    @Test
    void shouldPreservePlatformOwnerAuthorization() {

        assertTrue(
                authorization.can(
                        ownerAuthentication(),
                        BOOKING_READ,
                        tenantA
                )
        );
    }

    @Test
    void shouldNotEscalateSupportToPlatformOwner() {

        createGrant(beneficiaryId, tenantA);

        assertThrows(
                AccessDeniedException.class,
                () -> supportGrants.findAllowedPermissions(
                        beneficiaryAuthentication()
                )
        );
    }
}
