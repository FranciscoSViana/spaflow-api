package com.spaflow.identity.application.usecase;

import com.spaflow.identity.application.exception.InvalidCredentialsException;
import com.spaflow.identity.application.port.in.*;
import com.spaflow.identity.application.port.out.RefreshSessionFamilyRepositoryPort;
import com.spaflow.identity.application.port.out.RefreshSessionRepositoryPort;
import com.spaflow.identity.application.port.out.RefreshTokenGeneratorPort;
import com.spaflow.identity.application.port.out.ScopedAccessTokenPort;
import com.spaflow.identity.domain.model.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Service
public class IssuePlatformLoginSessionApplicationService
        implements IssuePlatformLoginSessionUseCase {

    private final PlatformLoginUseCase loginUseCase;
    private final ScopedAccessTokenPort accessTokenPort;
    private final RefreshSessionFamilyRepositoryPort familyRepository;
    private final RefreshSessionRepositoryPort sessionRepository;
    private final RefreshTokenGeneratorPort tokenGenerator;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;
    private final RefreshSessionPolicy sessionPolicy;
    private final SecurityAuditApplicationService securityAudit;

    public IssuePlatformLoginSessionApplicationService(
            PlatformLoginUseCase loginUseCase,
            ScopedAccessTokenPort accessTokenPort,
            RefreshSessionFamilyRepositoryPort familyRepository,
            RefreshSessionRepositoryPort sessionRepository,
            RefreshTokenGeneratorPort tokenGenerator,
            TransactionTemplate transactionTemplate,
            Clock clock,
            RefreshSessionPolicy sessionPolicy,
            SecurityAuditApplicationService securityAudit
    ) {
        this.loginUseCase = loginUseCase;
        this.accessTokenPort = accessTokenPort;
        this.familyRepository = familyRepository;
        this.sessionRepository = sessionRepository;
        this.tokenGenerator = tokenGenerator;
        this.transactionTemplate = transactionTemplate;
        this.clock = clock;
        this.sessionPolicy = sessionPolicy;
        this.securityAudit = securityAudit;
    }

    @Override
    public IssuedScopedSession issue(
            String email,
            String password,
            SecurityRequestContext context
    ) {

        Objects.requireNonNull(context);

        try {

            return Objects.requireNonNull(
                    transactionTemplate.execute(
                            status -> issueInsideTransaction(
                                    email,
                                    password,
                                    context
                            )
                    ),
                    "Não foi possível emitir a sessão global."
            );

        } catch (InvalidCredentialsException exception) {

            securityAudit.recordIndependentFailure(
                    SecurityAuditEventType.LOGIN_FAILURE,
                    context
            );

            throw exception;
        }
    }

    private IssuedScopedSession issueInsideTransaction(
            String email,
            String password,
            SecurityRequestContext context
    ) {

        ScopedAuthenticatedIdentity identity =
                PlatformSessionIdentityPolicy.requirePlatform(
                        loginUseCase.login(email, password)
                );

        Instant now = clock.instant();

        RefreshSessionFamily family =
                RefreshSessionFamily.create(
                        identity.userId(),
                        null,
                        AuthenticationContext.PLATFORM,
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

        String tokenHash =
                tokenGenerator.hash(rawRefreshToken);

        RefreshSession session = new RefreshSession(
                UUID.randomUUID(),
                family.id(),
                identity.userId(),
                null,
                tokenHash,
                now,
                expiresAt,
                null,
                null
        );

        sessionRepository.save(session);

        String accessToken =
                accessTokenPort.issueScoped(identity);

        IssuedScopedSession result =
                new IssuedScopedSession(
                        accessToken,
                        rawRefreshToken,
                        identity,
                        expiresAt
                );

        securityAudit.recordInCurrentTransaction(
                identity.userId(),
                null,
                SecurityAuditEventType.LOGIN_SUCCESS,
                SecurityAuditOutcome.SUCCESS,
                context
        );

        return result;
    }
}
