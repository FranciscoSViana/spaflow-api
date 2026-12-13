package com.spaflow.access.application.port.out;

import org.springframework.security.core.Authentication;

import java.util.UUID;

public interface AccessQueryAuthorizationPort {

    void requirePlatformOwner(
            Authentication authentication,
            String permission
    );

    void requireTenantOwner(
            Authentication authentication,
            UUID tenantId
    );
}
