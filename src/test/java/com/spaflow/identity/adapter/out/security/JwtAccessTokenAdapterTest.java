package com.spaflow.identity.adapter.out.security;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.spaflow.identity.application.port.in.AuthenticatedIdentity;
import com.spaflow.identity.domain.model.TenantRole;
import com.spaflow.shared.config.JwtProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.*;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Duration;
import java.util.Base64;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class JwtAccessTokenAdapterTest {

    private JwtAccessTokenAdapter adapter;
    private NimbusJwtDecoder decoder;
    private AuthenticatedIdentity identity;

    @BeforeEach
    void setUp() throws Exception {
        KeyPairGenerator generator =
                KeyPairGenerator.getInstance("RSA");

        generator.initialize(2048);

        KeyPair pair = generator.generateKeyPair();

        RSAPublicKey publicKey =
                (RSAPublicKey) pair.getPublic();

        RSAPrivateKey privateKey =
                (RSAPrivateKey) pair.getPrivate();

        JwtProperties properties = new JwtProperties(
                "https://auth.spaflow.test",
                "spaflow-api-test",
                Duration.ofMinutes(10),
                "test-key-1",
                Base64.getEncoder().encodeToString(
                        privateKey.getEncoded()
                ),
                Base64.getEncoder().encodeToString(
                        publicKey.getEncoded()
                )
        );

        RSAKey rsaKey = new RSAKey.Builder(publicKey)
                .privateKey(privateKey)
                .keyID(properties.keyId())
                .algorithm(JWSAlgorithm.RS256)
                .build();

        JwtEncoder encoder = new NimbusJwtEncoder(
                new ImmutableJWKSet<>(
                        new JWKSet(rsaKey)
                )
        );

        adapter = new JwtAccessTokenAdapter(
                encoder,
                properties
        );

        decoder = NimbusJwtDecoder
                .withPublicKey(publicKey)
                .signatureAlgorithm(SignatureAlgorithm.RS256)
                .build();

        OAuth2TokenValidator<Jwt> audienceValidator = jwt -> {
            if (jwt.getAudience().contains(properties.audience())) {
                return OAuth2TokenValidatorResult.success();
            }

            return OAuth2TokenValidatorResult.failure(
                    new OAuth2Error(
                            "invalid_token",
                            "Audience inválida.",
                            null
                    )
            );
        };

        decoder.setJwtValidator(
                new DelegatingOAuth2TokenValidator<>(
                        JwtValidators.createDefaultWithIssuer(
                                properties.issuer()
                        ),
                        audienceValidator
                )
        );

        identity = new AuthenticatedIdentity(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "ana@spaflow.com.br",
                "Ana Silva",
                TenantRole.TENANT_ADMIN
        );
    }

    @Test
    void shouldIssueAndValidateJwt() {
        String token = adapter.issue(identity);

        Jwt jwt = decoder.decode(token);

        assertEquals(
                identity.userId().toString(),
                jwt.getSubject()
        );

        assertEquals(
                identity.tenantId().toString(),
                jwt.getClaimAsString("tenant_id")
        );

        assertEquals(
                "TENANT_ADMIN",
                jwt.getClaimAsString("role")
        );

        assertEquals("https://auth.spaflow.test", jwt.getIssuer().toString());

        assertTrue(
                jwt.getAudience().contains("spaflow-api-test")
        );

        assertNotNull(jwt.getExpiresAt());
        assertNotNull(jwt.getId());
    }

    @Test
    void shouldRejectTamperedToken() {
        String token = adapter.issue(identity);

        String[] parts = token.split("\\.");

        char replacement = parts[1].charAt(0) == 'A'
                ? 'B'
                : 'A';

        parts[1] = replacement + parts[1].substring(1);

        String tampered = String.join(".", parts);

        assertThrows(
                JwtException.class,
                () -> decoder.decode(tampered)
        );
    }

    @Test
    void shouldRejectWrongAudience() {
        String token = adapter.issue(identity);

        decoder.setJwtValidator(
                new DelegatingOAuth2TokenValidator<>(
                        JwtValidators.createDefaultWithIssuer(
                                "https://auth.spaflow.test"
                        ),
                        jwt -> OAuth2TokenValidatorResult.failure(
                                new OAuth2Error(
                                        "invalid_token",
                                        "Audience inválida.",
                                        null
                                )
                        )
                )
        );

        assertThrows(
                JwtValidationException.class,
                () -> decoder.decode(token)
        );
    }

    @Test
    void shouldRejectWrongIssuer() {
        String token = adapter.issue(identity);

        decoder.setJwtValidator(
                JwtValidators.createDefaultWithIssuer(
                        "https://another-issuer.test"
                )
        );

        assertThrows(
                JwtValidationException.class,
                () -> decoder.decode(token)
        );
    }

    @Test
    void shouldRejectInvalidIdentity() {
        assertThrows(
                IllegalArgumentException.class,
                () -> adapter.issue(null)
        );
    }
}
