package com.spaflow.access.domain.model;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class TenantEffectivePermissionsTest {

    private static final UUID USER_ID = UUID.randomUUID();

    private static final UUID TENANT_ID = UUID.randomUUID();

    private static final String READ =
            "tenant.services.read";

    private static final String MANAGE =
            "tenant.services.manage";

    @Test
    void shouldPreserveIdentifiers() {

        var result = new TenantEffectivePermissions(
                USER_ID,
                TENANT_ID,
                List.of(READ)
        );

        assertEquals(USER_ID, result.userId());

        assertEquals(TENANT_ID, result.tenantId());
    }

    @Test
    void shouldRejectNullUserId() {

        assertThrows(
                NullPointerException.class,
                () -> new TenantEffectivePermissions(
                        null,
                        TENANT_ID,
                        List.of()
                )
        );
    }

    @Test
    void shouldRejectNullTenantId() {

        assertThrows(
                NullPointerException.class,
                () -> new TenantEffectivePermissions(
                        USER_ID,
                        null,
                        List.of()
                )
        );
    }

    @Test
    void shouldRejectNullPermissions() {

        assertThrows(
                NullPointerException.class,
                () -> new TenantEffectivePermissions(
                        USER_ID,
                        TENANT_ID,
                        null
                )
        );
    }

    @Test
    void shouldAcceptEmptyPermissions() {

        var result = new TenantEffectivePermissions(
                USER_ID,
                TENANT_ID,
                List.of()
        );

        assertTrue(result.permissions().isEmpty());
    }

    @Test
    void shouldSortPermissions() {

        var result = new TenantEffectivePermissions(
                USER_ID,
                TENANT_ID,
                List.of(READ, MANAGE)
        );

        assertEquals(
                List.of(MANAGE, READ),
                result.permissions()
        );
    }

    @Test
    void shouldRemoveDuplicatePermissions() {

        var result = new TenantEffectivePermissions(
                USER_ID,
                TENANT_ID,
                List.of(READ, MANAGE, READ, MANAGE)
        );

        assertEquals(
                List.of(MANAGE, READ),
                result.permissions()
        );
    }

    @Test
    void shouldReturnImmutablePermissions() {

        var result = new TenantEffectivePermissions(
                USER_ID,
                TENANT_ID,
                List.of(READ)
        );

        assertThrows(
                UnsupportedOperationException.class,
                () -> result.permissions().add(MANAGE)
        );

        assertThrows(
                UnsupportedOperationException.class,
                () -> result.permissions().clear()
        );
    }

    @Test
    void shouldDefensivelyCopySourcePermissions() {

        List<String> source = new ArrayList<>(
                List.of(READ)
        );

        var result = new TenantEffectivePermissions(
                USER_ID,
                TENANT_ID,
                source
        );

        source.add(MANAGE);

        assertEquals(
                List.of(READ),
                result.permissions()
        );
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            " ",
            "tenant.",
            "platform.tenants.read",
            "customer.bookings.read",
            "TENANT.services.read",
            " tenant.services.read",
            "tenant.services.read ",
            "services.read"
    })
    void shouldRejectInvalidPermissionCode(
            String permission
    ) {

        assertThrows(
                IllegalArgumentException.class,
                () -> new TenantEffectivePermissions(
                        USER_ID,
                        TENANT_ID,
                        Collections.singletonList(permission)
                )
        );
    }

    @Test
    void shouldAcceptMaximumPermissionCodeLength() {

        String permission = "tenant." + "a".repeat(143);

        assertEquals(150, permission.length());

        var result = new TenantEffectivePermissions(
                USER_ID,
                TENANT_ID,
                List.of(permission)
        );

        assertEquals(
                List.of(permission),
                result.permissions()
        );
    }

    @Test
    void shouldRejectExcessivePermissionCodeLength() {

        String permission = "tenant." + "a".repeat(144);

        assertEquals(151, permission.length());

        assertThrows(
                IllegalArgumentException.class,
                () -> new TenantEffectivePermissions(
                        USER_ID,
                        TENANT_ID,
                        List.of(permission)
                )
        );
    }
}
