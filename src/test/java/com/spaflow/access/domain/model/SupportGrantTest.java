package com.spaflow.access.domain.model;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class SupportGrantTest {

    private static final UUID GRANT_ID =
            UUID.randomUUID();

    private static final UUID USER_ID =
            UUID.randomUUID();

    private static final UUID TENANT_ID =
            UUID.randomUUID();

    private static final UUID ACTOR_ID =
            UUID.randomUUID();

    private static final Instant CREATED_AT =
            Instant.parse("2026-12-13T10:00:00Z");

    private static final Instant EXPIRES_AT =
            CREATED_AT.plusSeconds(3600);

    private static final String BOOKING_READ =
            "tenant.bookings.read";

    private static final String SERVICE_READ =
            "tenant.services.read";

    private static final String AVAILABILITY_READ =
            "tenant.availability.read";

    private static final List<String> DEFAULT_PERMISSIONS =
            List.of(BOOKING_READ);

    @Test
    void shouldCreateValidGrant() {

        SupportGrant grant = createGrant(null);

        assertAll(
                () -> assertEquals(GRANT_ID, grant.id()),
                () -> assertEquals(USER_ID, grant.userId()),
                () -> assertEquals(TENANT_ID, grant.tenantId()),
                () -> assertEquals(ACTOR_ID, grant.grantedBy()),
                () -> assertEquals(EXPIRES_AT, grant.expiresAt()),
                () -> assertEquals(CREATED_AT, grant.createdAt()),
                () -> assertNull(grant.revokedAt()),
                () -> assertEquals(
                        DEFAULT_PERMISSIONS,
                        grant.permissionCodes()
                )
        );
    }

    @Test
    void shouldBeActiveAtCreation() {

        assertEquals(
                SupportGrantStatus.ACTIVE,
                createGrant(null).statusAt(CREATED_AT)
        );
    }

    @Test
    void shouldBeActiveImmediatelyBeforeExpiration() {

        assertEquals(
                SupportGrantStatus.ACTIVE,
                createGrant(null).statusAt(
                        EXPIRES_AT.minusNanos(1)
                )
        );
    }

    @Test
    void shouldExpireExactlyAtExpirationTime() {

        assertEquals(
                SupportGrantStatus.EXPIRED,
                createGrant(null).statusAt(EXPIRES_AT)
        );
    }

    @Test
    void shouldRemainExpiredAfterExpiration() {

        assertEquals(
                SupportGrantStatus.EXPIRED,
                createGrant(null).statusAt(
                        EXPIRES_AT.plusSeconds(1)
                )
        );
    }

    @Test
    void shouldBeRevokedBeforeExpiration() {

        Instant revokedAt =
                CREATED_AT.plusSeconds(600);

        assertEquals(
                SupportGrantStatus.REVOKED,
                createGrant(revokedAt).statusAt(revokedAt)
        );
    }

    @Test
    void revokedStatusShouldTakePrecedenceOverExpiration() {

        SupportGrant grant = createGrant(
                CREATED_AT.plusSeconds(600)
        );

        assertEquals(
                SupportGrantStatus.REVOKED,
                grant.statusAt(EXPIRES_AT.plusSeconds(1))
        );
    }

    @Test
    void shouldIdentifyActiveGrant() {

        assertTrue(
                createGrant(null).isActiveAt(CREATED_AT)
        );
    }

    @Test
    void shouldNotIdentifyExpiredGrantAsActive() {

        assertFalse(
                createGrant(null).isActiveAt(EXPIRES_AT)
        );
    }

    @Test
    void shouldNotIdentifyRevokedGrantAsActive() {

        Instant revokedAt =
                CREATED_AT.plusSeconds(600);

        assertFalse(
                createGrant(revokedAt).isActiveAt(revokedAt)
        );
    }

    @Test
    void shouldRejectNullId() {

        assertThrows(
                NullPointerException.class,
                () -> new SupportGrant(
                        null,
                        USER_ID,
                        TENANT_ID,
                        ACTOR_ID,
                        "Suporte técnico",
                        EXPIRES_AT,
                        null,
                        CREATED_AT,
                        DEFAULT_PERMISSIONS
                )
        );
    }

    @Test
    void shouldRejectNullUserId() {

        assertThrows(
                NullPointerException.class,
                () -> new SupportGrant(
                        GRANT_ID,
                        null,
                        TENANT_ID,
                        ACTOR_ID,
                        "Suporte técnico",
                        EXPIRES_AT,
                        null,
                        CREATED_AT,
                        DEFAULT_PERMISSIONS
                )
        );
    }

    @Test
    void shouldRejectNullTenantId() {

        assertThrows(
                NullPointerException.class,
                () -> new SupportGrant(
                        GRANT_ID,
                        USER_ID,
                        null,
                        ACTOR_ID,
                        "Suporte técnico",
                        EXPIRES_AT,
                        null,
                        CREATED_AT,
                        DEFAULT_PERMISSIONS
                )
        );
    }

    @Test
    void shouldRejectNullGrantedBy() {

        assertThrows(
                NullPointerException.class,
                () -> new SupportGrant(
                        GRANT_ID,
                        USER_ID,
                        TENANT_ID,
                        null,
                        "Suporte técnico",
                        EXPIRES_AT,
                        null,
                        CREATED_AT,
                        DEFAULT_PERMISSIONS
                )
        );
    }

    @Test
    void shouldRejectNullReason() {

        assertThrows(
                NullPointerException.class,
                () -> createGrantWithReason(null)
        );
    }

    @Test
    void shouldRejectEmptyReason() {

        assertThrows(
                IllegalArgumentException.class,
                () -> createGrantWithReason("")
        );
    }

    @Test
    void shouldRejectBlankReason() {

        assertThrows(
                IllegalArgumentException.class,
                () -> createGrantWithReason("   ")
        );
    }

    @Test
    void shouldAcceptReasonWithFiveHundredCharacters() {

        assertDoesNotThrow(
                () -> createGrantWithReason(
                        "A".repeat(500)
                )
        );
    }

    @Test
    void shouldRejectReasonLongerThanFiveHundredCharacters() {

        assertThrows(
                IllegalArgumentException.class,
                () -> createGrantWithReason(
                        "A".repeat(501)
                )
        );
    }

    @Test
    void shouldRejectExpirationEqualToCreation() {

        assertThrows(
                IllegalArgumentException.class,
                () -> createGrantWithExpiration(CREATED_AT)
        );
    }

    @Test
    void shouldRejectExpirationBeforeCreation() {

        assertThrows(
                IllegalArgumentException.class,
                () -> createGrantWithExpiration(
                        CREATED_AT.minusSeconds(1)
                )
        );
    }

    @Test
    void shouldRejectNullExpiration() {

        assertThrows(
                NullPointerException.class,
                () -> createGrantWithExpiration(null)
        );
    }

    @Test
    void shouldRejectNullCreationTime() {

        assertThrows(
                NullPointerException.class,
                () -> new SupportGrant(
                        GRANT_ID,
                        USER_ID,
                        TENANT_ID,
                        ACTOR_ID,
                        "Suporte técnico",
                        EXPIRES_AT,
                        null,
                        null,
                        DEFAULT_PERMISSIONS
                )
        );
    }

    @Test
    void shouldRejectNullReferenceTime() {

        assertThrows(
                NullPointerException.class,
                () -> createGrant(null).statusAt(null)
        );
    }

    // ========================================================
    // PERMISSOES TEMPORARIAS
    // ========================================================

    @Test
    void shouldAcceptMultiplePermissions() {

        SupportGrant grant = createGrantWithPermissions(
                List.of(
                        BOOKING_READ,
                        SERVICE_READ,
                        AVAILABILITY_READ
                )
        );

        assertEquals(
                3,
                grant.permissionCodes().size()
        );

        assertTrue(
                grant.containsPermission(BOOKING_READ)
        );

        assertTrue(
                grant.containsPermission(SERVICE_READ)
        );

        assertTrue(
                grant.containsPermission(AVAILABILITY_READ)
        );
    }

    @Test
    void shouldSortPermissionCodes() {

        SupportGrant grant = createGrantWithPermissions(
                List.of(
                        SERVICE_READ,
                        BOOKING_READ,
                        AVAILABILITY_READ
                )
        );

        assertEquals(
                List.of(
                        AVAILABILITY_READ,
                        BOOKING_READ,
                        SERVICE_READ
                ),
                grant.permissionCodes()
        );
    }

    @Test
    void shouldProtectPermissionsFromSourceListMutation() {

        List<String> permissions =
                new ArrayList<>();

        permissions.add(BOOKING_READ);

        SupportGrant grant =
                createGrantWithPermissions(permissions);

        permissions.add(SERVICE_READ);
        permissions.clear();

        assertEquals(
                List.of(BOOKING_READ),
                grant.permissionCodes()
        );
    }

    @Test
    void shouldExposeImmutablePermissionList() {

        SupportGrant grant = createGrant(null);

        assertThrows(
                UnsupportedOperationException.class,
                () -> grant.permissionCodes().add(SERVICE_READ)
        );
    }

    @Test
    void shouldRejectNullPermissionList() {

        assertThrows(
                NullPointerException.class,
                () -> createGrantWithPermissions(null)
        );
    }

    @Test
    void shouldRejectNullPermissionElement() {

        assertThrows(
                IllegalArgumentException.class,
                () -> createGrantWithPermissions(
                        Arrays.asList(BOOKING_READ, null)
                )
        );
    }

    @Test
    void shouldRejectBlankPermission() {

        assertThrows(
                IllegalArgumentException.class,
                () -> createGrantWithPermissions(
                        List.of("   ")
                )
        );
    }

    @Test
    void shouldRejectPermissionWithSurroundingWhitespace() {

        assertThrows(
                IllegalArgumentException.class,
                () -> createGrantWithPermissions(
                        List.of(BOOKING_READ + " ")
                )
        );
    }

    @Test
    void shouldRejectPlatformPermission() {

        assertThrows(
                IllegalArgumentException.class,
                () -> createGrantWithPermissions(
                        List.of("platform.support.grant")
                )
        );
    }

    @Test
    void shouldRejectPermissionLongerThanOneHundredFiftyCharacters() {

        String permission =
                "tenant." + "a".repeat(144);

        assertEquals(151, permission.length());

        assertThrows(
                IllegalArgumentException.class,
                () -> createGrantWithPermissions(
                        List.of(permission)
                )
        );
    }

    @Test
    void shouldRejectDuplicatePermissions() {

        assertThrows(
                IllegalArgumentException.class,
                () -> createGrantWithPermissions(
                        List.of(BOOKING_READ, BOOKING_READ)
                )
        );
    }

    @Test
    void shouldNotContainPermissionOutsideGrant() {

        SupportGrant grant = createGrant(null);

        assertAll(
                () -> assertFalse(
                        grant.containsPermission(SERVICE_READ)
                ),
                () -> assertFalse(
                        grant.containsPermission(null)
                ),
                () -> assertFalse(
                        grant.containsPermission(
                                "platform.support.grant"
                        )
                )
        );
    }

    @Test
    void shouldRepresentLegacyGrantWithoutPermissions() {

        SupportGrant grant = new SupportGrant(
                GRANT_ID,
                USER_ID,
                TENANT_ID,
                ACTOR_ID,
                "Concessão histórica",
                EXPIRES_AT,
                CREATED_AT.plusSeconds(600),
                CREATED_AT,
                List.of()
        );

        assertAll(
                () -> assertTrue(
                        grant.permissionCodes().isEmpty()
                ),
                () -> assertFalse(
                        grant.containsPermission(BOOKING_READ)
                ),
                () -> assertEquals(
                        SupportGrantStatus.REVOKED,
                        grant.statusAt(
                                CREATED_AT.plusSeconds(700)
                        )
                )
        );
    }

    @Test
    void shouldRejectRevocationBeforeCreation() {

        assertThrows(
                IllegalArgumentException.class,
                () -> createGrant(
                        CREATED_AT.minusNanos(1)
                )
        );
    }

    // ========================================================
    // HELPERS
    // ========================================================

    private SupportGrant createGrant(
            Instant revokedAt
    ) {

        return new SupportGrant(
                GRANT_ID,
                USER_ID,
                TENANT_ID,
                ACTOR_ID,
                "Investigação de incidente",
                EXPIRES_AT,
                revokedAt,
                CREATED_AT,
                DEFAULT_PERMISSIONS
        );
    }

    private SupportGrant createGrantWithReason(
            String reason
    ) {

        return new SupportGrant(
                GRANT_ID,
                USER_ID,
                TENANT_ID,
                ACTOR_ID,
                reason,
                EXPIRES_AT,
                null,
                CREATED_AT,
                DEFAULT_PERMISSIONS
        );
    }

    private SupportGrant createGrantWithExpiration(
            Instant expiresAt
    ) {

        return new SupportGrant(
                GRANT_ID,
                USER_ID,
                TENANT_ID,
                ACTOR_ID,
                "Suporte técnico",
                expiresAt,
                null,
                CREATED_AT,
                DEFAULT_PERMISSIONS
        );
    }

    private SupportGrant createGrantWithPermissions(
            List<String> permissions
    ) {

        return new SupportGrant(
                GRANT_ID,
                USER_ID,
                TENANT_ID,
                ACTOR_ID,
                "Suporte técnico",
                EXPIRES_AT,
                null,
                CREATED_AT,
                permissions
        );
    }
}
