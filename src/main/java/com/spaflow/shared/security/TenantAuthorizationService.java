package com.spaflow.shared.security;

import com.spaflow.identity.application.port.out.TenantMembershipRepositoryPort;
import com.spaflow.identity.application.port.out.UserRepositoryPort;
import com.spaflow.identity.domain.model.TenantMembership;
import com.spaflow.tenant.application.port.out.TenantRepositoryPort;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

@Service("tenantAuthorization")
public class TenantAuthorizationService {

    private final TenantMembershipRepositoryPort memberships;
    private final UserRepositoryPort users;
    private final TenantRepositoryPort tenants;

    public TenantAuthorizationService(
            TenantMembershipRepositoryPort memberships,
            UserRepositoryPort users,
            TenantRepositoryPort tenants
    ) {
        this.memberships = memberships;
        this.users = users;
        this.tenants = tenants;
    }

    @Transactional(readOnly = true)
    public boolean canAccess(Authentication authentication) {

        return currentMembership(authentication)
                .isPresent();
    }

    @Transactional(readOnly = true)
    public boolean canRead(
            Authentication authentication,
            UUID requestedTenantId
    ) {

        return currentMembership(authentication)
                .filter(m ->
                        m.tenantId().equals(requestedTenantId)
                )
                .isPresent();
    }

    @Transactional(readOnly = true)
    public boolean canManage(
            Authentication authentication,
            UUID requestedTenantId
    ) {

        return currentMembership(authentication)
                .filter(m ->
                        m.tenantId().equals(requestedTenantId)
                )
                .filter(m ->
                        m.role().canManageSettings()
                )
                .isPresent();
    }

    private Optional<TenantMembership> currentMembership(
            Authentication authentication
    ) {

        if (!AuthenticationContextResolver
                .isTenant(authentication)) {

            return Optional.empty();
        }

        if (!(authentication instanceof JwtAuthenticationToken token)) {
            return Optional.empty();
        }

        try {

            UUID userId = UUID.fromString(
                    token.getToken().getSubject()
            );

            String tenantClaim = token.getToken()
                    .getClaimAsString("tenant_id");

            if (tenantClaim == null || tenantClaim.isBlank()) {
                return Optional.empty();
            }

            UUID tenantId = UUID.fromString(tenantClaim);

            boolean userActive = users.findById(userId)
                    .map(user -> user.canAuthenticate())
                    .orElse(false);

            if (!userActive) {
                return Optional.empty();
            }

            boolean tenantActive = tenants.findById(tenantId)
                    .map(tenant -> tenant.canOperate())
                    .orElse(false);

            if (!tenantActive) {
                return Optional.empty();
            }

            return memberships
                    .findByTenantIdAndUserId(
                            tenantId,
                            userId
                    )
                    .filter(m -> m.canAccess(tenantId));

        } catch (IllegalArgumentException
                 | NullPointerException exception) {

            return Optional.empty();
        }
    }
}
