package com.spaflow.shared.application.port.out;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;

/** Read-only identity projection for already authorized tenant records. */
public interface TenantMemberIdentityQueryPort {

    record MemberIdentity(String recordNumber, String fullName) {}

    Map<UUID, MemberIdentity> findByUserIds(UUID tenantId, Collection<UUID> userIds);
}
