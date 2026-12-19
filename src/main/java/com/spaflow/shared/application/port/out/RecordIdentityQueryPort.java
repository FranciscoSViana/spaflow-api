package com.spaflow.shared.application.port.out;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;

/** Read-only identities for records already authorized by the calling use case.
 * Global queries must only be used by authorized platform endpoints.
 */
public interface RecordIdentityQueryPort {
    record Identity(String recordNumber, String name) {}

    Map<UUID, Identity> platformUsers(Collection<UUID> authorizedUserIds);

    Map<UUID, Identity> platformTenants(Collection<UUID> authorizedTenantIds);

    Map<UUID, Identity> tenantCustomers(UUID tenantId, Collection<UUID> authorizedCustomerIds);
}
