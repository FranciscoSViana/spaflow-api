package com.spaflow.website.adapter.in.web;

import com.spaflow.shared.security.PermissionAuthorizationService;
import com.spaflow.shared.security.PlatformAuthorizationService;
import com.spaflow.website.domain.model.WebsiteKey;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

@Component("websiteAuthorization")
public class WebsiteAuthorization {

    private final PlatformAuthorizationService platform;
    private final PermissionAuthorizationService permissions;

    public WebsiteAuthorization(
            PlatformAuthorizationService platform,
            PermissionAuthorizationService permissions
    ) {

        this.platform = platform;
        this.permissions = permissions;
    }

    public boolean canRead(
            Authentication authentication,
            String siteKey
    ) {

        return authorize(
                authentication,
                siteKey,
                "tenant.settings.read"
        );
    }

    public boolean canManage(
            Authentication authentication,
            String siteKey
    ) {

        return authorize(
                authentication,
                siteKey,
                "tenant.settings.manage"
        );
    }

    private boolean authorize(
            Authentication authentication,
            String siteKey,
            String permission
    ) {

        try {

            WebsiteKey key = WebsiteKey.parse(siteKey);

            if (key.isPlatform()) {

                return platform.isAdministrator(
                        authentication
                );
            }

            return permissions.can(
                    authentication,
                    permission,
                    key.tenantId()
            );

        } catch (IllegalArgumentException exception) {

            return false;
        }
    }
}
