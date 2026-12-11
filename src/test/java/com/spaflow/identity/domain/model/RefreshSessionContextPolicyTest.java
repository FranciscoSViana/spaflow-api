package com.spaflow.identity.domain.model;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RefreshSessionContextPolicyTest {

    private static final Instant NOW =
            Instant.parse("2026-12-09T12:00:00Z");

    private final UUID userId = UUID.randomUUID();
    private final UUID tenantId = UUID.randomUUID();

    @ParameterizedTest
    @EnumSource(AuthenticationContext.class)
    void shouldPermitMatchingContext(
            AuthenticationContext context
    ) {

        var family = createFamily(context);

        var session = createSession(family);

        assertTrue(
                RefreshSessionContextPolicy.permits(
                        family,
                        session,
                        context
                )
        );
    }

    @ParameterizedTest
    @EnumSource(AuthenticationContext.class)
    void shouldRejectOtherAuthenticationContexts(
            AuthenticationContext context
    ) {

        var family = createFamily(context);

        var session = createSession(family);

        for (AuthenticationContext requested :
                AuthenticationContext.values()) {

            if (requested != context) {

                assertFalse(
                        RefreshSessionContextPolicy.permits(
                                family,
                                session,
                                requested
                        )
                );
            }
        }
    }

    @ParameterizedTest
    @EnumSource(AuthenticationContext.class)
    void shouldRejectRevokedFamily(
            AuthenticationContext context
    ) {

        var family = createFamily(context)
                .revoke(
                        NOW.plusSeconds(60),
                        "LOGOUT"
                );

        var session = createSession(family);

        assertFalse(
                RefreshSessionContextPolicy.permits(
                        family,
                        session,
                        context
                )
        );
    }

    @Test
    void shouldRejectSessionFromDifferentFamily() {

        var family = createFamily(
                AuthenticationContext.CUSTOMER
        );

        var otherFamily = createFamily(
                AuthenticationContext.CUSTOMER
        );

        assertFalse(
                RefreshSessionContextPolicy.permits(
                        family,
                        createSession(otherFamily),
                        AuthenticationContext.CUSTOMER
                )
        );
    }

    @Test
    void shouldRejectSessionFromDifferentUser() {

        var family = createFamily(
                AuthenticationContext.PLATFORM
        );

        var session = new RefreshSession(
                UUID.randomUUID(),
                family.id(),
                UUID.randomUUID(),
                null,
                "a".repeat(64),
                NOW,
                NOW.plusSeconds(3600),
                null,
                null
        );

        assertFalse(
                RefreshSessionContextPolicy.permits(
                        family,
                        session,
                        AuthenticationContext.PLATFORM
                )
        );
    }

    @Test
    void shouldRejectSessionFromDifferentTenant() {

        var family = createFamily(
                AuthenticationContext.TENANT
        );

        var session = new RefreshSession(
                UUID.randomUUID(),
                family.id(),
                userId,
                UUID.randomUUID(),
                "a".repeat(64),
                NOW,
                NOW.plusSeconds(3600),
                null,
                null
        );

        assertFalse(
                RefreshSessionContextPolicy.permits(
                        family,
                        session,
                        AuthenticationContext.TENANT
                )
        );
    }

    @Test
    void shouldRejectNullFamily() {

        var family = createFamily(
                AuthenticationContext.TENANT
        );

        assertFalse(
                RefreshSessionContextPolicy.permits(
                        null,
                        createSession(family),
                        AuthenticationContext.TENANT
                )
        );
    }

    @Test
    void shouldRejectNullSession() {

        var family = createFamily(
                AuthenticationContext.TENANT
        );

        assertFalse(
                RefreshSessionContextPolicy.permits(
                        family,
                        null,
                        AuthenticationContext.TENANT
                )
        );
    }

    @Test
    void shouldRejectNullContext() {

        var family = createFamily(
                AuthenticationContext.TENANT
        );

        assertFalse(
                RefreshSessionContextPolicy.permits(
                        family,
                        createSession(family),
                        null
                )
        );
    }

    private RefreshSessionFamily createFamily(
            AuthenticationContext context
    ) {

        return RefreshSessionFamily.create(
                userId,
                context == AuthenticationContext.TENANT
                        ? tenantId
                        : null,
                context,
                NOW
        );
    }

    private RefreshSession createSession(
            RefreshSessionFamily family
    ) {

        return new RefreshSession(
                UUID.randomUUID(),
                family.id(),
                family.userId(),
                family.tenantId(),
                "a".repeat(64),
                NOW,
                NOW.plusSeconds(3600),
                null,
                null
        );
    }
}
