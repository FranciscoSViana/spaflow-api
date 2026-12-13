package com.spaflow.access.application.port.in;

import com.spaflow.access.domain.model.SupportGrant;
import com.spaflow.access.domain.model.SupportGrantStatus;
import org.springframework.security.core.Authentication;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface SupportGrantUseCase {

    record GrantCommand(
            UUID userId,
            UUID tenantId,
            String reason,
            Instant expiresAt
    ) {
    }

    record GrantPage(
            List<SupportGrant> content,
            int page,
            int size,
            long totalElements,
            long totalPages
    ) {

        public GrantPage {
            content = List.copyOf(content);
        }
    }

    SupportGrant create(
            Authentication authentication,
            GrantCommand command
    );

    SupportGrant findById(
            Authentication authentication,
            UUID grantId
    );

    GrantPage findAll(
            Authentication authentication,
            UUID userId,
            UUID tenantId,
            SupportGrantStatus status,
            int page,
            int size
    );

    void revoke(
            Authentication authentication,
            UUID grantId
    );
}
