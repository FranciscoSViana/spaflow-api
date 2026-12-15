
package com.spaflow.access.domain.model;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

public record TenantEffectivePermissions(

        UUID userId,

        UUID tenantId,

        List<String> permissions

) {

    public TenantEffectivePermissions {

        Objects.requireNonNull(userId, "userId");

        Objects.requireNonNull(tenantId, "tenantId");

        Objects.requireNonNull(permissions, "permissions");

        for (String permission : permissions) {

            if (permission == null
                    || permission.isBlank()
                    || !permission.equals(permission.strip())
                    || !permission.startsWith("tenant.")
                    || permission.length() <= "tenant.".length()
                    || permission.length() > 150) {

                throw new IllegalArgumentException(
                        "Invalid tenant permission"
                );
            }
        }

        permissions = permissions.stream()
                .distinct()
                .sorted()
                .toList();
    }
}
