package com.spaflow.shared.config;

import com.spaflow.identity.application.port.out.UserAccessTokenRevocationPort;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.*;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class JwtAuthenticationContextIntegrationTest {

    private static final String ISSUER =
            "https://spaflow.test";

    private static final String AUDIENCE =
            "spaflow-api";

    private static final String KEY_ID =
            "spaflow-context-test";

    private static JwtEncoder encoder;

    private static JwtDecoder decoder;

    private static UserAccessTokenRevocationPort revocations;

    @BeforeAll
    static void setUp() throws Exception {

        KeyPairGenerator generator =
                KeyPairGenerator.getInstance("RSA");

        generator.initialize(2048);

        KeyPair keyPair =
                generator.generateKeyPair();

        String privateKey = Base64.getEncoder()
                .encodeToString(
                        keyPair.getPrivate().getEncoded()
                );

        String publicKey = Base64.getEncoder()
                .encodeToString(
                        keyPair.getPublic().getEncoded()
                );

        JwtProperties properties =
                new JwtProperties(
                        ISSUER,
                        AUDIENCE,
                        Duration.ofMinutes(10),
                        KEY_ID,
                        privateKey,
                        publicKey
                );

        JwtKeyConfiguration configuration =
                new JwtKeyConfiguration();

        var keys =
                configuration.jwtValidatedKeys(
                        properties
                );

        revocations = mock(
                UserAccessTokenRevocationPort.class
        );

        encoder = configuration.jwtEncoder(
                properties,
                keys
        );

        decoder = configuration.jwtDecoder(
                properties,
                keys,
                revocations
        );
    }

    @BeforeEach
    void resetRevocations() {

        reset(revocations);

        when(revocations.findRevokedBefore(any(UUID.class)))
                .thenReturn(Optional.empty());
    }

    @ParameterizedTest
    @CsvSource({
            "PLATFORM, PLATFORM_OWNER",
            "PLATFORM, PLATFORM_ADMIN",
            "PLATFORM, PLATFORM_SUPPORT",
            "PLATFORM, PLATFORM_AUDITOR",
            "TENANT, TENANT_OWNER",
            "TENANT, TENANT_ADMIN",
            "TENANT, TENANT_MANAGER",
            "TENANT, TENANT_STAFF",
            "CUSTOMER, CUSTOMER"
    })
    void shouldAcceptValidAuthenticationContext(
            String context,
            String role
    ) {

        UUID tenantId = "TENANT".equals(context)
                ? UUID.randomUUID()
                : null;

        String token = issue(
                context,
                role,
                tenantId
        );

        Jwt decoded = decoder.decode(token);

        assertEquals(
                context,
                decoded.getClaimAsString("context")
        );

        assertEquals(
                role,
                decoded.getClaimAsString("role")
        );

        if (tenantId == null) {

            assertFalse(
                    decoded.hasClaim("tenant_id")
            );

        } else {

            assertEquals(
                    tenantId.toString(),
                    decoded.getClaimAsString("tenant_id")
            );
        }
    }

    @ParameterizedTest
    @CsvSource({
            "CUSTOMER, PLATFORM_OWNER",
            "TENANT, PLATFORM_OWNER",
            "PLATFORM, TENANT_OWNER",
            "PLATFORM, CUSTOMER",
            "UNKNOWN, PLATFORM_OWNER",
            "CUSTOMER, TENANT_OWNER",
            "TENANT, CUSTOMER",
            "CUSTOMER, UNKNOWN"
    })
    void shouldRejectIncompatibleContextAndRole(
            String context,
            String role
    ) {

        UUID tenantId = "TENANT".equals(context)
                || role.startsWith("TENANT_")
                ? UUID.randomUUID()
                : null;

        String token = issue(
                context,
                role,
                tenantId
        );

        assertThrows(
                JwtException.class,
                () -> decoder.decode(token)
        );

        verifyNoInteractions(revocations);
    }

    @Test
    void shouldRejectPlatformTokenWithTenantId() {

        String token = issue(
                "PLATFORM",
                "PLATFORM_OWNER",
                UUID.randomUUID()
        );

        assertThrows(
                JwtException.class,
                () -> decoder.decode(token)
        );

        verifyNoInteractions(revocations);
    }

    @Test
    void shouldRejectTenantTokenWithoutTenantId() {

        String token = issue(
                "TENANT",
                "TENANT_OWNER",
                null
        );

        assertThrows(
                JwtException.class,
                () -> decoder.decode(token)
        );

        verifyNoInteractions(revocations);
    }

    @Test
    void shouldPreserveLegacyTenantToken() {

        UUID tenantId = UUID.randomUUID();

        String token = issue(
                null,
                "TENANT_OWNER",
                tenantId
        );

        Jwt decoded = decoder.decode(token);

        assertEquals(
                tenantId.toString(),
                decoded.getClaimAsString("tenant_id")
        );
    }

    @Test
    void shouldPreserveLegacyPlatformToken() {

        String token = issue(
                null,
                "PLATFORM_OWNER",
                null
        );

        Jwt decoded = decoder.decode(token);

        assertEquals(
                "PLATFORM_OWNER",
                decoded.getClaimAsString("role")
        );
    }

    @Test
    void shouldRejectCustomerTokenWithoutContext() {

        String token = issue(
                null,
                "CUSTOMER",
                null
        );

        assertThrows(
                JwtException.class,
                () -> decoder.decode(token)
        );

        verifyNoInteractions(revocations);
    }

    @Test
    void shouldRejectCustomerTokenWithTenantId() {

        String token = issue(
                "CUSTOMER",
                "CUSTOMER",
                UUID.randomUUID()
        );

        assertThrows(
                JwtException.class,
                () -> decoder.decode(token)
        );

        verifyNoInteractions(revocations);
    }

    @ParameterizedTest
    @CsvSource({
            "PLATFORM, PLATFORM_OWNER",
            "TENANT, TENANT_OWNER",
            "CUSTOMER, CUSTOMER"
    })
    void shouldRejectAccessTokenIssuedBeforeRevocation(
            String context,
            String role
    ) {

        UUID userId = UUID.randomUUID();

        UUID tenantId = "TENANT".equals(context)
                ? UUID.randomUUID()
                : null;

        Instant now = Instant.now();

        Instant issuedAt = now.minusSeconds(120);

        Instant revokedBefore = now.minusSeconds(60);

        when(revocations.findRevokedBefore(userId))
                .thenReturn(
                        Optional.of(revokedBefore)
                );

        String token = issue(
                context,
                role,
                tenantId,
                userId,
                issuedAt
        );

        assertThrows(
                JwtException.class,
                () -> decoder.decode(token)
        );

        verify(revocations)
                .findRevokedBefore(userId);
    }

    @ParameterizedTest
    @CsvSource({
            "PLATFORM, PLATFORM_OWNER",
            "TENANT, TENANT_OWNER",
            "CUSTOMER, CUSTOMER"
    })
    void shouldRejectAccessTokenIssuedAtRevocationTime(
            String context,
            String role
    ) {

        UUID userId = UUID.randomUUID();

        UUID tenantId = "TENANT".equals(context)
                ? UUID.randomUUID()
                : null;

        Instant issuedAt =
                Instant.ofEpochSecond(
                        Instant.now().getEpochSecond()
                ).minusSeconds(30);

        when(revocations.findRevokedBefore(userId))
                .thenReturn(
                        Optional.of(issuedAt)
                );

        String token = issue(
                context,
                role,
                tenantId,
                userId,
                issuedAt
        );

        assertThrows(
                JwtException.class,
                () -> decoder.decode(token)
        );

        verify(revocations)
                .findRevokedBefore(userId);
    }

    @ParameterizedTest
    @CsvSource({
            "PLATFORM, PLATFORM_OWNER",
            "TENANT, TENANT_OWNER",
            "CUSTOMER, CUSTOMER"
    })
    void shouldAcceptAccessTokenIssuedAfterRevocation(
            String context,
            String role
    ) {

        UUID userId = UUID.randomUUID();

        UUID tenantId = "TENANT".equals(context)
                ? UUID.randomUUID()
                : null;

        Instant now = Instant.now();

        Instant revokedBefore = now.minusSeconds(120);

        Instant issuedAt = now.minusSeconds(30);

        when(revocations.findRevokedBefore(userId))
                .thenReturn(
                        Optional.of(revokedBefore)
                );

        String token = issue(
                context,
                role,
                tenantId,
                userId,
                issuedAt
        );

        Jwt decoded = decoder.decode(token);

        assertEquals(
                userId.toString(),
                decoded.getSubject()
        );

        assertEquals(
                context,
                decoded.getClaimAsString("context")
        );

        assertEquals(
                role,
                decoded.getClaimAsString("role")
        );

        verify(revocations)
                .findRevokedBefore(userId);
    }

    @Test
    void shouldRejectTokenWhenRevocationStorageIsUnavailable() {

        UUID userId = UUID.randomUUID();

        when(revocations.findRevokedBefore(userId))
                .thenThrow(
                        new org.springframework.dao
                                .DataAccessResourceFailureException(
                                "Database unavailable"
                        )
                );

        String token = issue(
                "CUSTOMER",
                "CUSTOMER",
                null,
                userId,
                Instant.now()
        );

        assertThrows(
                JwtException.class,
                () -> decoder.decode(token)
        );

        verify(revocations)
                .findRevokedBefore(userId);
    }

    @Test
    void shouldNotApplyRevocationToAnotherUser() {

        UUID revokedUserId = UUID.randomUUID();

        UUID anotherUserId = UUID.randomUUID();

        Instant now = Instant.now();

        when(revocations.findRevokedBefore(revokedUserId))
                .thenReturn(
                        Optional.of(now.minusSeconds(30))
                );

        String revokedToken = issue(
                "CUSTOMER",
                "CUSTOMER",
                null,
                revokedUserId,
                now.minusSeconds(60)
        );

        String anotherToken = issue(
                "CUSTOMER",
                "CUSTOMER",
                null,
                anotherUserId,
                now.minusSeconds(60)
        );

        assertThrows(
                JwtException.class,
                () -> decoder.decode(revokedToken)
        );

        Jwt decoded = decoder.decode(anotherToken);

        assertEquals(
                anotherUserId.toString(),
                decoded.getSubject()
        );

        verify(revocations)
                .findRevokedBefore(revokedUserId);

        verify(revocations)
                .findRevokedBefore(anotherUserId);
    }

    private String issue(
            String context,
            String role,
            UUID tenantId
    ) {

        return issue(
                context,
                role,
                tenantId,
                UUID.randomUUID(),
                Instant.now()
        );
    }

    private String issue(
            String context,
            String role,
            UUID tenantId,
            UUID userId,
            Instant issuedAt
    ) {

        JwtClaimsSet.Builder claims =
                JwtClaimsSet.builder()
                        .issuer(ISSUER)
                        .audience(List.of(AUDIENCE))
                        .subject(userId.toString())
                        .issuedAt(issuedAt)
                        .notBefore(issuedAt)
                        .expiresAt(
                                issuedAt.plusSeconds(600)
                        )
                        .id(UUID.randomUUID().toString())
                        .claim("role", role);

        if (context != null) {

            claims.claim(
                    "context",
                    context
            );
        }

        if (tenantId != null) {

            claims.claim(
                    "tenant_id",
                    tenantId.toString()
            );
        }

        JwsHeader header =
                JwsHeader.with(SignatureAlgorithm.RS256)
                        .keyId(KEY_ID)
                        .type("JWT")
                        .build();

        return encoder.encode(
                JwtEncoderParameters.from(
                        header,
                        claims.build()
                )
        ).getTokenValue();
    }
}
