package com.spaflow.identity.application.usecase;

import com.spaflow.identity.application.port.in.AuthenticatedIdentity;
import com.spaflow.identity.application.port.in.IssuedLoginSession;
import com.spaflow.identity.application.port.in.SecurityRequestContext;
import com.spaflow.identity.application.port.out.AccessTokenPort;
import com.spaflow.identity.application.port.out.RefreshSessionFamilyRepositoryPort;
import com.spaflow.identity.application.port.out.RefreshSessionRepositoryPort;
import com.spaflow.identity.application.port.out.RefreshTokenGeneratorPort;
import com.spaflow.identity.domain.model.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Service
public class TenantSessionIssuer {

    private final AccessTokenPort accessTokenPort;

    private final RefreshSessionFamilyRepositoryPort familyRepository;

    private final RefreshSessionRepositoryPort sessionRepository;

    private final RefreshTokenGeneratorPort tokenGenerator;

    private final Clock clock;

    private final RefreshSessionPolicy sessionPolicy;

    private final SecurityAuditApplicationService securityAudit;

    public TenantSessionIssuer(
            AccessTokenPort accessTokenPort,
            RefreshSessionFamilyRepositoryPort familyRepository,
            RefreshSessionRepositoryPort sessionRepository,
            RefreshTokenGeneratorPort tokenGenerator,
            Clock clock,
            RefreshSessionPolicy sessionPolicy,
            SecurityAuditApplicationService securityAudit
    ) {

        this.accessTokenPort = accessTokenPort;
        this.familyRepository = familyRepository;
        this.sessionRepository = sessionRepository;
        this.tokenGenerator = tokenGenerator;
        this.clock = clock;
        this.sessionPolicy = sessionPolicy;
        this.securityAudit = securityAudit;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public IssuedLoginSession issue(
            AuthenticatedIdentity identity,
            SecurityRequestContext context
    ) {

        Objects.requireNonNull(identity);
        Objects.requireNonNull(identity.userId());
        Objects.requireNonNull(identity.tenantId());
        Objects.requireNonNull(identity.role());
        Objects.requireNonNull(context);

        Instant now = clock.instant();

        RefreshSessionFamily family =
                RefreshSessionFamily.create(
                        identity.userId(),
                        identity.tenantId(),
                        AuthenticationContext.TENANT,
                        now
                );

        Instant expiresAt =
                sessionPolicy.calculateExpiration(
                        family.createdAt(),
                        now
                );

        familyRepository.save(family);

        String rawRefreshToken =
                tokenGenerator.generate();

        RefreshSession session = new RefreshSession(
                UUID.randomUUID(),
                family.id(),
                identity.userId(),
                identity.tenantId(),
                tokenGenerator.hash(rawRefreshToken),
                now,
                expiresAt,
                null,
                null
        );

        sessionRepository.save(session);

        IssuedLoginSession result =
                new IssuedLoginSession(
                        accessTokenPort.issue(identity),
                        rawRefreshToken,
                        identity,
                        expiresAt
                );

        securityAudit.recordInCurrentTransaction(
                identity.userId(),
                identity.tenantId(),
                SecurityAuditEventType.LOGIN_SUCCESS,
                SecurityAuditOutcome.SUCCESS,
                context
        );

        return result;
    }
}
