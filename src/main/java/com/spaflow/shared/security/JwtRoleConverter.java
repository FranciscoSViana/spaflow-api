package com.spaflow.shared.security;

import com.spaflow.identity.domain.model.AuthenticationRole;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class JwtRoleConverter implements Converter<Jwt, AbstractAuthenticationToken> {

    private final AuthenticationContextJwtValidator validator =
            new AuthenticationContextJwtValidator();

    @Override
    public AbstractAuthenticationToken convert(Jwt jwt) {

        if (validator.validate(jwt).hasErrors()) {

            return new JwtAuthenticationToken(
                    jwt,
                    List.of(),
                    jwt.getSubject()
            );
        }

        AuthenticationRole role =
                AuthenticationRole.valueOf(
                        jwt.getClaimAsString("role")
                );

        return new JwtAuthenticationToken(
                jwt,
                List.of(
                        new SimpleGrantedAuthority(
                                "ROLE_" + role.name()
                        )
                ),
                jwt.getSubject()
        );
    }
}
