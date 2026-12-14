package com.spaflow.access.application.port.out;

import com.spaflow.access.domain.model.SupportGrant;
import com.spaflow.access.domain.model.SupportGrantPermission;
import com.spaflow.access.domain.model.SupportGrantStatus;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SupportGrantRepositoryPort {

    void lockBeneficiary(UUID userId);

    boolean isEligibleBeneficiary(UUID userId);

    boolean isOperationalTenant(UUID tenantId);

    List<SupportGrantPermission> findAllowedPermissions();

    boolean lockAndValidateAllowedPermissions(
            List<String> permissionCodes
    );

    boolean hasActiveGrant(
            UUID userId,
            UUID tenantId,
            Instant now
    );

    void insert(SupportGrant grant);

    Optional<SupportGrant> findById(UUID grantId);

    List<SupportGrant> findAll(
            UUID userId,
            UUID tenantId,
            SupportGrantStatus status,
            Instant now,
            int page,
            int size
    );

    long count(
            UUID userId,
            UUID tenantId,
            SupportGrantStatus status,
            Instant now
    );

    boolean revoke(
            UUID grantId,
            Instant revokedAt
    );

    void audit(
            UUID actorId,
            SupportGrant grant,
            String action
    );
}
