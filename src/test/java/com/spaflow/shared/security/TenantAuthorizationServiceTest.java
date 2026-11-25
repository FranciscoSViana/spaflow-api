package com.spaflow.shared.security;

import com.spaflow.identity.application.port.out.TenantMembershipRepositoryPort;
import com.spaflow.identity.application.port.out.UserRepositoryPort;
import com.spaflow.identity.domain.model.*;
import com.spaflow.tenant.application.port.out.TenantRepositoryPort;
import com.spaflow.tenant.domain.model.Tenant;
import com.spaflow.tenant.domain.model.TenantStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class TenantAuthorizationServiceTest {

    private TenantMembershipRepositoryPort memberships;
    private UserRepositoryPort users;
    private TenantRepositoryPort tenants;

    private TenantAuthorizationService service;

    private UUID userId;
    private UUID tenantId;

    @BeforeEach
    void setUp() {
        memberships = mock(TenantMembershipRepositoryPort.class);
        users = mock(UserRepositoryPort.class);
        tenants = mock(TenantRepositoryPort.class);

        service = new TenantAuthorizationService(
                memberships,
                users,
                tenants
        );

        userId = UUID.randomUUID();
        tenantId = UUID.randomUUID();
    }

    @Test
    void ownerCanManageOwnTenant() {
        givenActiveContext(TenantRole.TENANT_OWNER);

        assertTrue(
                service.canManage(authentication(), tenantId)
        );
    }

    @Test
    void administratorCanManageOwnTenant() {
        givenActiveContext(TenantRole.TENANT_ADMIN);

        assertTrue(
                service.canManage(authentication(), tenantId)
        );
    }

    @Test
    void staffCannotManageSettings() {
        givenActiveContext(TenantRole.TENANT_STAFF);

        assertFalse(
                service.canManage(authentication(), tenantId)
        );

        assertTrue(
                service.canRead(authentication(), tenantId)
        );
    }

    @Test
    void cannotAccessAnotherTenant() {
        givenActiveContext(TenantRole.TENANT_OWNER);

        UUID anotherTenant = UUID.randomUUID();

        assertFalse(
                service.canRead(authentication(), anotherTenant)
        );

        assertFalse(
                service.canManage(authentication(), anotherTenant)
        );
    }

    @Test
    void revokedMembershipCannotAccessTenant() {
        givenActiveContext(
                TenantRole.TENANT_ADMIN,
                MembershipStatus.REVOKED
        );

        assertFalse(
                service.canAccess(authentication())
        );
    }

    @Test
    void missingMembershipCannotAccessTenant() {
        givenActiveContext(TenantRole.TENANT_OWNER);

        when(memberships.findByTenantIdAndUserId(
                tenantId, userId
        )).thenReturn(Optional.empty());

        assertFalse(
                service.canAccess(authentication())
        );
    }

    @Test
    void shouldDiagnoseAuthorizationFlow() {

        givenActiveContext(TenantRole.TENANT_OWNER);

        JwtAuthenticationToken authentication = authentication();

        assertTrue(
                authentication.isAuthenticated(),
                "O JwtAuthenticationToken não está autenticado."
        );

        assertEquals(
                userId.toString(),
                authentication.getToken().getSubject(),
                "O subject do JWT está incorreto."
        );

        assertEquals(
                tenantId.toString(),
                authentication.getToken()
                        .getClaimAsString("tenant_id"),
                "A claim tenant_id está incorreta."
        );

        var user = users.findById(userId);

        assertTrue(
                user.isPresent(),
                "O mock não retornou o usuário."
        );

        assertTrue(
                user.orElseThrow().canAuthenticate(),
                "O usuário não pode autenticar."
        );

        var tenant = tenants.findById(tenantId);

        assertTrue(
                tenant.isPresent(),
                "O mock não retornou o tenant."
        );

        assertTrue(
                tenant.orElseThrow().canOperate(),
                "O tenant não pode operar."
        );

        var membership = memberships.findByTenantIdAndUserId(
                tenantId,
                userId
        );

        assertTrue(
                membership.isPresent(),
                "O mock não retornou o membership."
        );

        assertTrue(
                membership.orElseThrow().canAccess(tenantId),
                "O membership não permite acesso."
        );

        assertTrue(
                service.canAccess(authentication),
                "O serviço de autorização rejeitou um contexto válido."
        );
    }

    private void givenActiveContext(TenantRole role) {
        givenActiveContext(role, MembershipStatus.ACTIVE);
    }

    private void givenActiveContext(
            TenantRole role,
            MembershipStatus status
    ) {
        Instant now = Instant.now();

        User user = new User(
                userId,
                "usuario@spaflow.test",
                "hash-de-teste",
                "Usuário de Teste",
                UserStatus.ACTIVE,
                now,
                now,
                now
        );

        Tenant tenant = Tenant.restore(
                tenantId,
                "Spa de Teste",
                "spa-de-teste",
                TenantStatus.ACTIVE,
                "America/Sao_Paulo",
                now,
                now
        );

        TenantMembership membership = new TenantMembership(
                UUID.randomUUID(),
                tenantId,
                userId,
                role,
                status,
                now,
                now
        );

        assertEquals(tenantId, tenant.getId());
        assertEquals(tenantId, membership.tenantId());
        assertEquals(userId, membership.userId());

        assertTrue(user.canAuthenticate());
        assertTrue(tenant.canOperate());

        if (status == MembershipStatus.ACTIVE) {
            assertTrue(
                    membership.canAccess(tenantId),
                    "O membership ativo deveria permitir acesso ao tenant."
            );
        }

        when(users.findById(userId))
                .thenReturn(Optional.of(user));

        when(tenants.findById(tenantId))
                .thenReturn(Optional.of(tenant));

        when(memberships.findByTenantIdAndUserId(
                tenantId, userId
        )).thenReturn(Optional.of(membership));
    }

    private JwtAuthenticationToken authentication() {
        Instant now = Instant.now();

        Jwt jwt = Jwt.withTokenValue("token-de-teste")
                .header("alg", "RS256")
                .subject(userId.toString())
                .issuedAt(now)
                .expiresAt(now.plusSeconds(600))
                .claim("tenant_id", tenantId.toString())
                .claim("role", "TENANT_OWNER")
                .build();

        return new JwtAuthenticationToken(
                jwt,
                List.of(
                        new SimpleGrantedAuthority("ROLE_TENANT_OWNER")
                ),
                userId.toString()
        );
    }
}