package com.spaflow.identity.domain.model;

import com.spaflow.identity.domain.exception.IdentityDomainException;

import java.time.Instant;
import java.util.UUID;

public record TenantMembership(
        UUID id,
        UUID tenantId,
        UUID userId,
        TenantRole role,
        MembershipStatus status,
        Instant createdAt,
        Instant updatedAt
) {

    public TenantMembership {
        if (id == null || tenantId == null || userId == null) {
            throw new IdentityDomainException(
                    "Identificação do vínculo inválida."
            );
        }

        if (role == null || status == null) {
            throw new IdentityDomainException(
                    "Papel e status do vínculo são obrigatórios."
            );
        }

        if (createdAt == null || updatedAt == null) {
            throw new IdentityDomainException(
                    "Datas do vínculo obrigatórias."
            );
        }
    }

    public static TenantMembership create(
            UUID tenantId,
            UUID userId,
            TenantRole role
    ) {
        Instant now = Instant.now();

        return new TenantMembership(
                UUID.randomUUID(),
                tenantId,
                userId,
                role,
                MembershipStatus.ACTIVE,
                now,
                now
        );
    }

    public boolean canAccess(UUID requestedTenantId) {
        return status.grantsAccess()
                && tenantId.equals(requestedTenantId);
    }

    public boolean canManageSettings(UUID requestedTenantId) {
        return canAccess(requestedTenantId)
                && role.canManageSettings();
    }
}
