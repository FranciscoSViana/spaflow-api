package com.spaflow.identity.application.usecase;

import com.spaflow.identity.application.port.in.*;
import com.spaflow.identity.application.port.out.AccessTokenPort;
import com.spaflow.identity.application.port.out.RefreshSessionFamilyRepositoryPort;
import com.spaflow.identity.application.port.out.RefreshSessionRepositoryPort;
import com.spaflow.identity.application.port.out.RefreshTokenGeneratorPort;
import com.spaflow.identity.domain.model.RefreshSession;
import com.spaflow.identity.domain.model.RefreshSessionFamily;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

@Service
public class IssueLoginSessionApplicationService implements IssueLoginSessionUseCase {

    private static final Duration REFRESH_TTL =
            Duration.ofDays(7);

    private final LoginUseCase loginUseCase;
    private final AccessTokenPort accessTokenPort;
    private final RefreshSessionFamilyRepositoryPort familyRepository;
    private final RefreshSessionRepositoryPort sessionRepository;
    private final RefreshTokenGeneratorPort tokenGenerator;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    public IssueLoginSessionApplicationService(
            LoginUseCase loginUseCase,
            AccessTokenPort accessTokenPort,
            RefreshSessionFamilyRepositoryPort familyRepository,
            RefreshSessionRepositoryPort sessionRepository,
            RefreshTokenGeneratorPort tokenGenerator,
            TransactionTemplate transactionTemplate,
            Clock clock
    ) {
        this.loginUseCase = loginUseCase;
        this.accessTokenPort = accessTokenPort;
        this.familyRepository = familyRepository;
        this.sessionRepository = sessionRepository;
        this.tokenGenerator = tokenGenerator;
        this.transactionTemplate = transactionTemplate;
        this.clock = clock;
    }

    @Override
    public IssuedLoginSession issue(LoginCommand command) {

        IssuedLoginSession result = transactionTemplate.execute(
                status -> issueInsideTransaction(command)
        );

        if (result == null) {
            throw new IllegalStateException(
                    "Não foi possível emitir a sessão de login"
            );
        }

        return result;
    }

    private IssuedLoginSession issueInsideTransaction(
            LoginCommand command
    ) {

        // 1. Validar as credenciais e o acesso ao tenant.
        AuthenticatedIdentity identity =
                loginUseCase.login(command);

        Instant now = clock.instant();

        // 2. Criar uma família exclusiva para este login.
        RefreshSessionFamily family =
                RefreshSessionFamily.create(
                        identity.userId(),
                        identity.tenantId(),
                        now
                );

        // 3. Persistir a família primeiro.
        familyRepository.save(family);

        // 4. Gerar o refresh token.
        String rawRefreshToken = tokenGenerator.generate();

        // 5. Persistir apenas o hash.
        String tokenHash = tokenGenerator.hash(
                rawRefreshToken
        );

        // 6. Criar a primeira sessão.
        RefreshSession session = new RefreshSession(
                UUID.randomUUID(),
                family.id(),
                identity.userId(),
                identity.tenantId(),
                tokenHash,
                now,
                now.plus(REFRESH_TTL),
                null,
                null
        );

        sessionRepository.save(session);

        // 7. Emitir o access token usando o adapter RS256.
        String accessToken = accessTokenPort.issue(identity);

        // 8. Retornar as credenciais somente após
        // a conclusão bem-sucedida da transação.
        return new IssuedLoginSession(
                accessToken,
                rawRefreshToken,
                identity
        );
    }
}
