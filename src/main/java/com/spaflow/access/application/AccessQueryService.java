package com.spaflow.access.application;

import com.spaflow.access.application.port.in.AccessQueryUseCase;
import com.spaflow.access.application.port.out.AccessQueryAuthorizationPort;
import com.spaflow.access.application.port.out.AccessQueryPort;
import com.spaflow.access.domain.model.AccessQueryModels.PermissionScope;
import com.spaflow.access.domain.model.AccessQueryModels.PermissionSummary;
import com.spaflow.access.domain.model.AccessQueryModels.RoleSummary;
import com.spaflow.access.domain.model.AccessQueryModels.UserPage;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
@Transactional(
        readOnly = true,
        isolation = Isolation.REPEATABLE_READ
)
public class AccessQueryService implements AccessQueryUseCase {

    private static final int MAX_PAGE_SIZE = 100;

    private final AccessQueryPort queryPort;

    private final AccessQueryAuthorizationPort authorization;

    public AccessQueryService(
            AccessQueryPort queryPort,
            AccessQueryAuthorizationPort authorization
    ) {

        this.queryPort = queryPort;
        this.authorization = authorization;
    }

    @Override
    public UserPage findPlatformUsers(
            Authentication authentication,
            int page,
            int size
    ) {

        authorization.requirePlatformOwner(
                authentication,
                "platform.users.manage"
        );

        validatePagination(page, size);

        return queryPort.findPlatformUsers(
                page,
                size
        );
    }

    @Override
    public UserPage findTenantUsers(
            Authentication authentication,
            UUID tenantId,
            int page,
            int size
    ) {

        authorization.requireTenantOwner(
                authentication,
                tenantId
        );

        validatePagination(page, size);

        return queryPort.findTenantUsers(
                tenantId,
                page,
                size
        );
    }

    @Override
    public List<RoleSummary> findPlatformRoles(
            Authentication authentication
    ) {

        authorization.requirePlatformOwner(
                authentication,
                "platform.roles.manage"
        );

        return queryPort.findPlatformRoles();
    }

    @Override
    public List<RoleSummary> findTenantRoles(
            Authentication authentication,
            UUID tenantId
    ) {

        authorization.requireTenantOwner(
                authentication,
                tenantId
        );

        return queryPort.findTenantRoles(tenantId);
    }

    @Override
    public List<PermissionSummary> findPlatformPermissions(
            Authentication authentication
    ) {

        authorization.requirePlatformOwner(
                authentication,
                "platform.roles.manage"
        );

        return queryPort.findPermissions(
                PermissionScope.PLATFORM
        );
    }

    @Override
    public List<PermissionSummary> findTenantPermissions(
            Authentication authentication,
            UUID tenantId
    ) {

        authorization.requireTenantOwner(
                authentication,
                tenantId
        );

        return queryPort.findPermissions(
                PermissionScope.TENANT
        );
    }

    private void validatePagination(
            int page,
            int size
    ) {

        if (page < 0) {

            throw new IllegalArgumentException(
                    "A página deve ser maior ou igual a zero."
            );
        }

        if (size < 1 || size > MAX_PAGE_SIZE) {

            throw new IllegalArgumentException(
                    "O tamanho da página deve estar entre 1 e 100."
            );
        }
    }
}
