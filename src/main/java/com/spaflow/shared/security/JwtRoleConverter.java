package com.spaflow.shared.security;

import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;

@Component
public class JwtRoleConverter
        implements Converter<Jwt, AbstractAuthenticationToken> {

    private static final Set<String> ALLOWED_ROLES = Set.of(
            "PLATFORM_OWNER",
            "PLATFORM_ADMIN",
            "PLATFORM_SUPPORT",
            "PLATFORM_AUDITOR",
            "TENANT_OWNER",
            "TENANT_ADMIN",
            "TENANT_MANAGER",
            "TENANT_STAFF"
    );

    @Override
    public AbstractAuthenticationToken convert(Jwt jwt) {

        String role = jwt.getClaimAsString("role");

        return new JwtAuthenticationToken(
                jwt,
                role != null && ALLOWED_ROLES.contains(role)
                        ? List.of(
                        new SimpleGrantedAuthority(
                                "ROLE_" + role
                        )
                )
                        : List.of(),
                jwt.getSubject()
        );
    }
}
