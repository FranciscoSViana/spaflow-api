package com.spaflow.access.domain.model;

import org.junit.jupiter.api.Test;

import java.time.Instant;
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

    @Test
    void shouldCreateValidGrant() {

        SupportGrant grant = createGrant(null);

        assertAll(
                () -> assertEquals(
                        GRANT_ID,
                        grant.id()
                ),
                () -> assertEquals(
                        USER_ID,
                        grant.userId()
                ),
                () -> assertEquals(
                        TENANT_ID,
                        grant.tenantId()
                ),
                () -> assertEquals(
                        ACTOR_ID,
                        grant.grantedBy()
                ),
                () -> assertEquals(
                        EXPIRES_AT,
                        grant.expiresAt()
                ),
                () -> assertNull(
                        grant.revokedAt()
                )
        );
    }

    @Test
    void shouldBeActiveAtCreation() {

        SupportGrant grant = createGrant(null);

        assertEquals(
                SupportGrantStatus.ACTIVE,
                grant.statusAt(CREATED_AT)
        );
    }

    @Test
    void shouldBeActiveImmediatelyBeforeExpiration() {

        SupportGrant grant = createGrant(null);

        assertEquals(
                SupportGrantStatus.ACTIVE,
                grant.statusAt(
                        EXPIRES_AT.minusNanos(1)
                )
        );
    }

    @Test
    void shouldExpireExactlyAtExpirationTime() {

        SupportGrant grant = createGrant(null);

        assertEquals(
                SupportGrantStatus.EXPIRED,
                grant.statusAt(EXPIRES_AT)
        );
    }

    @Test
    void shouldRemainExpiredAfterExpiration() {

        SupportGrant grant = createGrant(null);

        assertEquals(
                SupportGrantStatus.EXPIRED,
                grant.statusAt(
                        EXPIRES_AT.plusSeconds(1)
                )
        );
    }

    @Test
    void shouldBeRevokedBeforeExpiration() {

        Instant revokedAt =
                CREATED_AT.plusSeconds(600);

        SupportGrant grant =
                createGrant(revokedAt);

        assertEquals(
                SupportGrantStatus.REVOKED,
                grant.statusAt(revokedAt)
        );
    }

    @Test
    void revokedStatusShouldTakePrecedenceOverExpiration() {

        SupportGrant grant = createGrant(
                CREATED_AT.plusSeconds(600)
        );

        assertEquals(
                SupportGrantStatus.REVOKED,
                grant.statusAt(
                        EXPIRES_AT.plusSeconds(1)
                )
        );
    }

    @Test
    void shouldIdentifyActiveGrant() {

        assertTrue(
                createGrant(null)
                        .isActiveAt(CREATED_AT)
        );
    }

    @Test
    void shouldNotIdentifyExpiredGrantAsActive() {

        assertFalse(
                createGrant(null)
                        .isActiveAt(EXPIRES_AT)
        );
    }

    @Test
    void shouldNotIdentifyRevokedGrantAsActive() {

        Instant revokedAt =
                CREATED_AT.plusSeconds(600);

        assertFalse(
                createGrant(revokedAt)
                        .isActiveAt(revokedAt)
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
                        CREATED_AT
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
                        CREATED_AT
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
                        CREATED_AT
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
                        CREATED_AT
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
                () -> createGrantWithExpiration(
                        CREATED_AT
                )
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
                        null
                )
        );
    }

    @Test
    void shouldRejectNullReferenceTime() {

        assertThrows(
                NullPointerException.class,
                () -> createGrant(null)
                        .statusAt(null)
        );
    }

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
                CREATED_AT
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
                CREATED_AT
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
                CREATED_AT
        );
    }
}
