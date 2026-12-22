package com.spaflow.tenant.application.usecase;

import com.spaflow.tenant.domain.model.TenantRegistrationStatus;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class TenantRegistrationTokenServiceTest {

    private static final Instant NOW =
            Instant.parse(
                    "2026-12-22T12:00:00Z"
            );

    private final TenantRegistrationTokenService service =
            new TenantRegistrationTokenService();


    @Test
    void shouldGenerateUrlSafeToken() {

        var token = service.issue(NOW);

        assertNotNull(token.rawToken());

        assertEquals(
                43,
                token.rawToken().length()
        );

        assertTrue(
                token.rawToken()
                        .matches(
                                "^[A-Za-z0-9_-]{43}$"
                        )
        );
    }


    @Test
    void shouldGenerateDeterministicSha256Hash() {

        var token = service.issue(NOW);

        assertEquals(
                64,
                token.tokenHash().length()
        );

        assertTrue(
                token.tokenHash()
                        .matches(
                                "^[a-f0-9]{64}$"
                        )
        );

        assertEquals(
                token.tokenHash(),
                service.hash(token.rawToken())
        );

        assertNotEquals(
                token.rawToken(),
                token.tokenHash()
        );
    }


    @Test
    void shouldExpireAfterOneHour() {

        var token = service.issue(NOW);

        assertEquals(
                NOW,
                token.createdAt()
        );

        assertEquals(
                NOW.plus(
                        Duration.ofHours(1)
                ),
                token.expiresAt()
        );
    }


    @Test
    void shouldGenerateDistinctTokens() {

        Set<String> tokens = new HashSet<>();

        Set<String> hashes = new HashSet<>();

        for (int index = 0; index < 100; index++) {

            var token = service.issue(NOW);

            assertTrue(
                    tokens.add(token.rawToken())
            );

            assertTrue(
                    hashes.add(token.tokenHash())
            );
        }

        assertEquals(100, tokens.size());

        assertEquals(100, hashes.size());
    }


    @Test
    void shouldRejectInvalidTokens() {

        assertAll(

                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> service.hash(null)
                ),

                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> service.hash(" ")
                ),

                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> service.hash(
                                "!".repeat(43)
                        )
                ),

                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> service.hash(
                                "a".repeat(42)
                        )
                ),

                () -> assertThrows(
                        IllegalArgumentException.class,
                        () -> service.hash(
                                "a".repeat(44)
                        )
                )
        );
    }


    @Test
    void shouldRedactSensitiveValues() {

        var token = service.issue(NOW);

        String representation =
                token.toString();

        assertFalse(
                representation.contains(
                        token.rawToken()
                )
        );

        assertFalse(
                representation.contains(
                        token.tokenHash()
                )
        );

        assertTrue(
                representation.contains(
                        "REDACTED"
                )
        );
    }


    @Test
    void shouldEnforceAllRegistrationStatusTransitions() {

        Map<
                TenantRegistrationStatus,
                Set<TenantRegistrationStatus>
                > allowedTransitions = Map.of(

                TenantRegistrationStatus
                        .PENDING_EMAIL_VERIFICATION,

                Set.of(
                        TenantRegistrationStatus
                                .PENDING_REVIEW,

                        TenantRegistrationStatus
                                .CANCELLED
                ),

                TenantRegistrationStatus.PENDING_REVIEW,

                Set.of(
                        TenantRegistrationStatus.APPROVED,

                        TenantRegistrationStatus.REJECTED,

                        TenantRegistrationStatus.CANCELLED
                ),

                TenantRegistrationStatus.APPROVED,
                Set.of(),

                TenantRegistrationStatus.REJECTED,
                Set.of(),

                TenantRegistrationStatus.CANCELLED,
                Set.of()
        );

        for (var source :
                TenantRegistrationStatus.values()) {

            for (var target :
                    TenantRegistrationStatus.values()) {

                assertEquals(

                        allowedTransitions
                                .get(source)
                                .contains(target),

                        source.canTransitionTo(target),

                        source + " -> " + target
                );
            }

            assertFalse(
                    source.canTransitionTo(null)
            );
        }
    }


    @Test
    void shouldExposeCorrectStatusCapabilities() {

        assertTrue(
                TenantRegistrationStatus
                        .PENDING_EMAIL_VERIFICATION
                        .canVerifyEmail()
        );

        assertTrue(
                TenantRegistrationStatus
                        .PENDING_REVIEW
                        .canReview()
        );

        assertTrue(
                TenantRegistrationStatus
                        .PENDING_EMAIL_VERIFICATION
                        .canCancel()
        );

        assertTrue(
                TenantRegistrationStatus
                        .PENDING_REVIEW
                        .canCancel()
        );

        for (var status : Set.of(

                TenantRegistrationStatus.APPROVED,

                TenantRegistrationStatus.REJECTED,

                TenantRegistrationStatus.CANCELLED

        )) {

            assertTrue(status.isFinalized());

            assertFalse(status.canVerifyEmail());

            assertFalse(status.canReview());

            assertFalse(status.canCancel());
        }
    }
}
