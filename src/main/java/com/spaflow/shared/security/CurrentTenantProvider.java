package com.spaflow.shared.security;

import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component("currentTenantProvider")
public class CurrentTenantProvider {

    public UUID requireTenantId() {

        Authentication authentication =
                SecurityContextHolder.getContext()
                        .getAuthentication();

        if (!(authentication instanceof JwtAuthenticationToken token)
                || !authentication.isAuthenticated()) {

            throw new AuthenticationCredentialsNotFoundException(
                    "Autenticação obrigatória."
            );
        }

        String tenantClaim = token.getToken()
                .getClaimAsString("tenant_id");

        if (tenantClaim == null || tenantClaim.isBlank()) {
            throw new AuthenticationCredentialsNotFoundException(
                    "Token sem identificação do estabelecimento."
            );
        }

        try {
            return UUID.fromString(tenantClaim);
        } catch (IllegalArgumentException exception) {
            throw new AuthenticationCredentialsNotFoundException(
                    "Identificação do estabelecimento inválida.",
                    exception
            );
        }
    }
}