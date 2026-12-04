package com.spaflow.identity.application.usecase;

import com.spaflow.identity.application.exception.InvalidCredentialsException;
import com.spaflow.identity.application.port.in.*;
import com.spaflow.identity.application.port.out.AccessTokenPort;
import com.spaflow.identity.application.port.out.RefreshSessionFamilyRepositoryPort;
import com.spaflow.identity.application.port.out.RefreshSessionRepositoryPort;
import com.spaflow.identity.application.port.out.RefreshTokenGeneratorPort;
import com.spaflow.identity.domain.model.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Service
public class IssueLoginSessionApplicationService implements IssueLoginSessionUseCase {

    private final LoginUseCase loginUseCase;

    private final AccessTokenPort accessTokenPort;

    private final RefreshSessionFamilyRepositoryPort familyRepository;

    private final RefreshSessionRepositoryPort sessionRepository;

    private final RefreshTokenGeneratorPort tokenGenerator;

    private final TransactionTemplate transactionTemplate;

    private final Clock clock;

    private final RefreshSessionPolicy sessionPolicy;

    private final SecurityAuditApplicationService securityAudit;

    public IssueLoginSessionApplicationService(
            LoginUseCase loginUseCase,
            AccessTokenPort accessTokenPort,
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
    public IssuedLoginSession issue(
            LoginCommand command,
            SecurityRequestContext context
    ) {

        Objects.requireNonNull(context);

        try {

            IssuedLoginSession result =
                    transactionTemplate.execute(
                            status -> issueInsideTransaction(
                                    command,
                                    context
                            )
                    );

            if (result == null) {

                throw new IllegalStateException(
                        "Não foi possível emitir a sessão de login."
                );
            }

            return result;

        } catch (InvalidCredentialsException exception) {

            securityAudit.recordIndependentFailure(
                    SecurityAuditEventType.LOGIN_FAILURE,
                    context
            );

            throw exception;
        }
    }

    private IssuedLoginSession issueInsideTransaction(
            LoginCommand command,
            SecurityRequestContext context
    ) {

        AuthenticatedIdentity identity =
                loginUseCase.login(command);

        Instant now = clock.instant();

        RefreshSessionFamily family =
                RefreshSessionFamily.create(
                        identity.userId(),
                        identity.tenantId(),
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
                identity.tenantId(),
                tokenHash,
                now,
                expiresAt,
                null,
                null
        );

        sessionRepository.save(session);

        String accessToken =
                accessTokenPort.issue(identity);

        IssuedLoginSession issuedSession =
                new IssuedLoginSession(
                        accessToken,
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

        return issuedSession;
    }
}
