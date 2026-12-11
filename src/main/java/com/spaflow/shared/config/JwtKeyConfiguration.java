package com.spaflow.shared.config;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.proc.SecurityContext;
import com.spaflow.identity.application.port.out.UserAccessTokenRevocationPort;
import com.spaflow.shared.security.AuthenticationContextJwtValidator;
import com.spaflow.shared.security.SpaFlowJwtClaimsValidator;
import com.spaflow.shared.security.UserAccessTokenRevocationValidator;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.*;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(JwtProperties.class)
public class JwtKeyConfiguration {

    @Bean
    JwtRsaKeyValidator.ValidatedKeys jwtValidatedKeys(
            JwtProperties properties
    ) {

        return JwtRsaKeyValidator.validate(
                properties.privateKeyBase64(),
                properties.publicKeyBase64()
        );
    }

    @Bean
    JwtEncoder jwtEncoder(
            JwtProperties properties,
            JwtRsaKeyValidator.ValidatedKeys keys
    ) {

        RSAKey rsaKey = new RSAKey.Builder(
                keys.publicKey()
        )
                .privateKey(keys.privateKey())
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
    JwtDecoder jwtDecoder(
            JwtProperties properties,
            JwtRsaKeyValidator.ValidatedKeys keys,
            UserAccessTokenRevocationPort revocations
    ) {

        NimbusJwtDecoder decoder =
                NimbusJwtDecoder
                        .withPublicKey(keys.publicKey())
                        .signatureAlgorithm(
                                SignatureAlgorithm.RS256
                        )
                        .build();

        OAuth2TokenValidator<Jwt> issuerValidator =
                JwtValidators.createDefaultWithIssuer(
                        properties.issuer()
                );

        OAuth2TokenValidator<Jwt> audienceValidator =
                jwt -> {

                    var audience = jwt.getAudience();

                    if (audience != null
                            && audience.contains(
                            properties.audience()
                    )) {

                        return OAuth2TokenValidatorResult
                                .success();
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

        OAuth2TokenValidator<Jwt> contextValidator =
                new AuthenticationContextJwtValidator();

        OAuth2TokenValidator<Jwt> revocationValidator =
                new UserAccessTokenRevocationValidator(
                        revocations
                );

        OAuth2TokenValidator<Jwt> structuralValidator =
                new DelegatingOAuth2TokenValidator<>(
                        issuerValidator,
                        audienceValidator,
                        claimsValidator,
                        contextValidator
                );

        decoder.setJwtValidator(jwt -> {

            OAuth2TokenValidatorResult result =
                    structuralValidator.validate(jwt);

            if (result.hasErrors()) {

                return result;
            }

            return revocationValidator.validate(jwt);
        });

        return decoder;
    }
}
