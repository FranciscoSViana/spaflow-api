package com.spaflow.identity.adapter.out.persistence;

import com.spaflow.identity.domain.model.AuthenticationContext;
import com.spaflow.identity.domain.model.RefreshSessionFamily;
import jakarta.persistence.Column;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class RefreshSessionFamilyJpaEntityContextTest {

    private static final Instant NOW =
            Instant.parse("2026-12-09T12:00:00Z");

    private final UUID userId = UUID.randomUUID();
    private final UUID tenantId = UUID.randomUUID();

    @ParameterizedTest
    @EnumSource(AuthenticationContext.class)
    void shouldPreserveAuthenticationContext(
            AuthenticationContext context
    ) {

        RefreshSessionFamily original =
                createFamily(context);

        RefreshSessionFamilyJpaEntity entity =
                RefreshSessionFamilyJpaEntity.fromDomain(
                        original
                );

        RefreshSessionFamily restored =
                entity.toDomain();

        assertEquals(original, restored);

        assertEquals(
                context,
                restored.authenticationContext()
        );
    }

    @ParameterizedTest
    @EnumSource(AuthenticationContext.class)
    void shouldPreserveRevokedFamily(
            AuthenticationContext context
    ) {

        RefreshSessionFamily original =
                createFamily(context)
                        .revoke(
                                NOW.plusSeconds(60),
                                "LOGOUT"
                        );

        RefreshSessionFamily restored =
                RefreshSessionFamilyJpaEntity
                        .fromDomain(original)
                        .toDomain();

        assertEquals(original, restored);

        assertFalse(restored.isActive());

        assertEquals(
                context,
                restored.authenticationContext()
        );

        assertEquals(
                "LOGOUT",
                restored.revocationReason()
        );
    }

    @Test
    void shouldPreserveTenantIdForTenantContext() {

        RefreshSessionFamily restored =
                RefreshSessionFamilyJpaEntity
                        .fromDomain(
                                createFamily(
                                        AuthenticationContext.TENANT
                                )
                        )
                        .toDomain();

        assertEquals(
                tenantId,
                restored.tenantId()
        );
    }

    @Test
    void shouldNotIntroduceTenantForPlatformContext() {

        RefreshSessionFamily restored =
                RefreshSessionFamilyJpaEntity
                        .fromDomain(
                                createFamily(
                                        AuthenticationContext.PLATFORM
                                )
                        )
                        .toDomain();

        assertNull(restored.tenantId());
    }

    @Test
    void shouldNotIntroduceTenantForCustomerContext() {

        RefreshSessionFamily restored =
                RefreshSessionFamilyJpaEntity
                        .fromDomain(
                                createFamily(
                                        AuthenticationContext.CUSTOMER
                                )
                        )
                        .toDomain();

        assertNull(restored.tenantId());
    }

    @Test
    void shouldRejectNullDomainFamily() {

        assertThrows(
                NullPointerException.class,
                () -> RefreshSessionFamilyJpaEntity
                        .fromDomain(null)
        );
    }

    @Test
    void shouldMapContextAsImmutableString()
            throws NoSuchFieldException {

        var field =
                RefreshSessionFamilyJpaEntity.class
                        .getDeclaredField(
                                "authenticationContext"
                        );

        Column column =
                field.getAnnotation(Column.class);

        Enumerated enumerated =
                field.getAnnotation(Enumerated.class);

        assertNotNull(column);
        assertNotNull(enumerated);

        assertEquals(
                "authentication_context",
                column.name()
        );

        assertFalse(column.nullable());
        assertFalse(column.updatable());

        assertEquals(16, column.length());

        assertEquals(
                EnumType.STRING,
                enumerated.value()
        );
    }

    private RefreshSessionFamily createFamily(
            AuthenticationContext context
    ) {

        UUID requestedTenant =
                context == AuthenticationContext.TENANT
                        ? tenantId
                        : null;

        return RefreshSessionFamily.create(
                userId,
                requestedTenant,
                context,
                NOW
        );
    }
}
