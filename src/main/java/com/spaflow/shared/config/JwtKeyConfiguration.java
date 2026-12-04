package com.spaflow.shared.config;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.proc.SecurityContext;
import com.spaflow.shared.security.SpaFlowJwtClaimsValidator;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.*;

import java.security.KeyFactory;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;

@Configuration
@EnableConfigurationProperties(JwtProperties.class)
public class JwtKeyConfiguration {

    @Bean
    JwtEncoder jwtEncoder(JwtProperties properties) {
        RSAKey rsaKey = new RSAKey.Builder(
                parsePublicKey(properties.publicKeyBase64())
        )
                .privateKey(
                        parsePrivateKey(properties.privateKeyBase64())
                )
                .keyID(properties.keyId())
                .algorithm(JWSAlgorithm.RS256)
                .build();

        return new NimbusJwtEncoder(
                new ImmutableJWKSet<SecurityContext>(
                        new JWKSet(rsaKey)
                )
        );
    }


    @Bean
    JwtDecoder jwtDecoder(JwtProperties properties) {

        NimbusJwtDecoder decoder = NimbusJwtDecoder
                .withPublicKey(
                        parsePublicKey(properties.publicKeyBase64())
                )
                .signatureAlgorithm(SignatureAlgorithm.RS256)
                .build();

        OAuth2TokenValidator<Jwt> issuerValidator =
                JwtValidators.createDefaultWithIssuer(
                        properties.issuer()
                );

        OAuth2TokenValidator<Jwt> audienceValidator = jwt -> {

            var audience = jwt.getAudience();

            if (audience != null
                    && audience.contains(properties.audience())) {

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

        OAuth2TokenValidator<Jwt> claimsValidator =
                new SpaFlowJwtClaimsValidator();

        decoder.setJwtValidator(
                new DelegatingOAuth2TokenValidator<>(
                        issuerValidator,
                        audienceValidator,
                        claimsValidator
                )
        );

        return decoder;
    }


    private RSAPublicKey parsePublicKey(String encoded) {
        try {
            byte[] bytes = Base64.getDecoder().decode(encoded);

            return (RSAPublicKey) KeyFactory.getInstance("RSA")
                    .generatePublic(
                            new X509EncodedKeySpec(bytes)
                    );
        } catch (Exception exception) {
            throw new IllegalStateException(
                    "Chave pública JWT inválida.",
                    exception
            );
        }
    }

    private RSAPrivateKey parsePrivateKey(String encoded) {
        try {
            byte[] bytes = Base64.getDecoder().decode(encoded);

            return (RSAPrivateKey) KeyFactory.getInstance("RSA")
                    .generatePrivate(
                            new PKCS8EncodedKeySpec(bytes)
                    );
        } catch (Exception exception) {
            throw new IllegalStateException(
                    "Chave privada JWT inválida.",
                    exception
            );
        }
    }
}
