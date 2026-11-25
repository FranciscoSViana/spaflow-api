package com.spaflow.identity.domain.model;

import com.spaflow.identity.domain.exception.IdentityDomainException;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class IdentityDomainTest {

    @Test
    void shouldNormalizeUserEmail() {
        User user = User.create(
                "  CONTATO@SPADALU.COM.BR  ",
                "$argon2id$example-hash",
                "Maria Silva"
        );

        assertEquals(
                "contato@spadalu.com.br",
                user.email()
        );

        assertTrue(user.canAuthenticate());
    }

    @Test
    void shouldRejectBlankPasswordHash() {
        assertThrows(
                IdentityDomainException.class,
                () -> User.create(
                        "contato@spadalu.com.br",
                        "",
                        "Maria Silva"
                )
        );
    }

    @Test
    void shouldAllowAccessOnlyToOwnTenant() {
        UUID tenantA = UUID.randomUUID();
        UUID tenantB = UUID.randomUUID();

        TenantMembership membership =
                TenantMembership.create(
                        tenantA,
                        UUID.randomUUID(),
                        TenantRole.TENANT_ADMIN
                );

        assertTrue(membership.canAccess(tenantA));
        assertFalse(membership.canAccess(tenantB));

        assertTrue(membership.canManageSettings(tenantA));
        assertFalse(membership.canManageSettings(tenantB));
    }

    @Test
    void shouldNotAllowStaffToManageSettings() {
        UUID tenantId = UUID.randomUUID();

        TenantMembership membership =
                TenantMembership.create(
                        tenantId,
                        UUID.randomUUID(),
                        TenantRole.TENANT_STAFF
                );

        assertTrue(membership.canAccess(tenantId));
        assertFalse(membership.canManageSettings(tenantId));
    }

    @Test
    void shouldDetectExpiredRefreshSession() {
        Instant now = Instant.now();

        UUID familyId = UUID.randomUUID();

        RefreshSession session = new RefreshSession(
                UUID.randomUUID(),
                familyId,
                UUID.randomUUID(),
                null,
                "a".repeat(64),
                now.minusSeconds(7200),
                now.minusSeconds(3600),
                null,
                null
        );

        assertFalse(session.isActive(now));
    }

    @Test
    void shouldRevokeRefreshSession() {
        Instant now = Instant.now();

        UUID familyId = UUID.randomUUID();

        RefreshSession session = new RefreshSession(
                UUID.randomUUID(),
                familyId,
                UUID.randomUUID(),
                null,
                "b".repeat(64),
                now.minusSeconds(60),
                now.plusSeconds(3600),
                null,
                null
        );

        RefreshSession revoked = session.revoke(now, null);

        assertFalse(revoked.isActive(now));
        assertNotNull(revoked.revokedAt());
    }
}
