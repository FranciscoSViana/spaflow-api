package com.spaflow.identity.adapter.out.security;

import com.spaflow.identity.application.port.in.AuthenticatedIdentity;
import com.spaflow.identity.application.port.in.ScopedAuthenticatedIdentity;
import com.spaflow.identity.application.port.out.AccessTokenPort;
import com.spaflow.identity.application.port.out.ScopedAccessTokenPort;
import com.spaflow.identity.domain.model.AuthenticationContext;
import com.spaflow.shared.config.JwtProperties;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Component
public class JwtAccessTokenAdapter
        implements AccessTokenPort, ScopedAccessTokenPort {

    private final JwtEncoder encoder;
    private final JwtProperties properties;

    public JwtAccessTokenAdapter(
            JwtEncoder encoder,
            JwtProperties properties
    ) {
        this.encoder = encoder;
        this.properties = properties;
    }

    @Override
    public String issue(AuthenticatedIdentity identity) {

        if (identity == null
                || identity.userId() == null
                || identity.tenantId() == null
                || identity.role() == null) {

            throw new IllegalArgumentException(
                    "Identidade autenticada inválida."
            );
        }

        return encode(
                identity.userId(),
                identity.tenantId(),
                AuthenticationContext.TENANT,
                identity.role().name()
        );
    }

    @Override
    public String issueScoped(
            ScopedAuthenticatedIdentity identity
    ) {

        if (identity == null) {
            throw new IllegalArgumentException(
                    "Identidade autenticada inválida."
            );
        }

        return encode(
                identity.userId(),
                identity.tenantId(),
                identity.context(),
                identity.role().name()
        );
    }

    private String encode(
            UUID userId,
            UUID tenantId,
            AuthenticationContext context,
            String role
    ) {

        Instant issuedAt = Instant.now();

        JwtClaimsSet.Builder claimsBuilder =
                JwtClaimsSet.builder()
                        .issuer(properties.issuer())
                        .audience(
                                List.of(properties.audience())
                        )
                        .subject(userId.toString())
                        .issuedAt(issuedAt)
                        .notBefore(issuedAt)
                        .expiresAt(
                                issuedAt.plus(
                                        properties.accessTokenTtl()
                                )
                        )
                        .id(UUID.randomUUID().toString())
                        .claim("context", context.name())
                        .claim("role", role);

        if (tenantId != null) {

            claimsBuilder.claim(
                    "tenant_id",
                    tenantId.toString()
            );
        }

        JwtClaimsSet claims = claimsBuilder.build();

        JwsHeader header = JwsHeader
                .with(SignatureAlgorithm.RS256)
                .keyId(properties.keyId())
                .type("JWT")
                .build();

        return encoder.encode(
                JwtEncoderParameters.from(
                        header,
                        claims
                )
        ).getTokenValue();
    }
}
