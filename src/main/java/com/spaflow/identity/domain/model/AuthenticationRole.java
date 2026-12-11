package com.spaflow.identity.domain.model;

import java.util.Objects;

public enum AuthenticationRole {

    PLATFORM_OWNER(AuthenticationContext.PLATFORM),
    PLATFORM_ADMIN(AuthenticationContext.PLATFORM),
    PLATFORM_SUPPORT(AuthenticationContext.PLATFORM),
    PLATFORM_AUDITOR(AuthenticationContext.PLATFORM),

    TENANT_OWNER(AuthenticationContext.TENANT),
    TENANT_ADMIN(AuthenticationContext.TENANT),
    TENANT_MANAGER(AuthenticationContext.TENANT),
    TENANT_STAFF(AuthenticationContext.TENANT),

    CUSTOMER(AuthenticationContext.CUSTOMER);

    private final AuthenticationContext context;

    AuthenticationRole(AuthenticationContext context) {
        this.context = context;
    }

    public AuthenticationContext context() {
        return context;
    }

    public boolean isPlatform() {
        return context == AuthenticationContext.PLATFORM;
    }

    public boolean isTenant() {
        return context == AuthenticationContext.TENANT;
    }

    public boolean isCustomer() {
        return context == AuthenticationContext.CUSTOMER;
    }

    public static AuthenticationRole fromTenantRole(
            TenantRole role
    ) {
        Objects.requireNonNull(
                role,
                "Papel administrativo obrigatório."
        );

        AuthenticationRole authenticationRole =
                valueOf(role.name());

        if (!authenticationRole.isTenant()) {
            throw new IllegalArgumentException(
                    "Papel administrativo inválido."
            );
        }

        return authenticationRole;
    }
}
