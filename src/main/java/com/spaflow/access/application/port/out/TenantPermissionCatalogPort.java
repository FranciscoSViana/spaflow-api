package com.spaflow.access.application.port.out;

import java.util.List;

public interface TenantPermissionCatalogPort {

    List<String> findTenantPermissionCodes();
}
