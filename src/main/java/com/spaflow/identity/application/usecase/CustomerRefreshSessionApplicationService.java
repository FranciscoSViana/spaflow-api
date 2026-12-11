package com.spaflow.identity.application.usecase;

import com.spaflow.identity.application.exception.InvalidRefreshSessionException;
import com.spaflow.identity.application.port.in.CustomerRefreshSessionUseCase;
import com.spaflow.identity.application.port.in.IssuedScopedSession;
import com.spaflow.identity.application.port.in.ScopedAuthenticatedIdentity;
import com.spaflow.identity.application.port.in.SecurityRequestContext;
import com.spaflow.identity.application.port.out.RefreshSessionFamilyRepositoryPort;
import com.spaflow.identity.application.port.out.RefreshSessionRepositoryPort;
import com.spaflow.identity.application.port.out.RefreshTokenGeneratorPort;
import com.spaflow.identity.application.port.out.ScopedAccessTokenPort;
import com.spaflow.identity.domain.model.AuthenticationContext;
import com.spaflow.identity.domain.model.RefreshSession;
import com.spaflow.identity.domain.model.RefreshSessionFamily;
import com.spaflow.identity.domain.model.RefreshSessionPolicy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
public class CustomerRefreshSessionApplicationService
        implements CustomerRefreshSessionUseCase {

    private static final Pattern TOKEN_PATTERN =
            Pattern.compile("[A-Za-z0-9_-]{43}");

    private final RefreshSessionRepositoryPort sessionRepository;

    private final RefreshSessionFamilyRepositoryPort familyRepository;

    private final RefreshTokenGeneratorPort tokenGenerator;

    private final CustomerSessionIdentityResolver identityResolver;

    private final TransactionTemplate transactionTemplate;

    private final Clock clock;

    private final RefreshSessionPolicy sessionPolicy;

    private final ScopedAccessTokenPort accessTokenPort;

    public CustomerRefreshSessionApplicationService(
            RefreshSessionRepositoryPort sessionRepository,
            RefreshSessionFamilyRepositoryPort familyRepository,
            RefreshTokenGeneratorPort tokenGenerator,
            CustomerSessionIdentityResolver identityResolver,
            TransactionTemplate transactionTemplate,
            Clock clock,
            RefreshSessionPolicy sessionPolicy,
            ScopedAccessTokenPort accessTokenPort
    ) {

        this.sessionRepository = sessionRepository;
        this.familyRepository = familyRepository;
        this.tokenGenerator = tokenGenerator;
        this.identityResolver = identityResolver;
        this.transactionTemplate = transactionTemplate;
        this.clock = clock;
        this.sessionPolicy = sessionPolicy;
        this.accessTokenPort = accessTokenPort;
    }

    @Override
    public IssuedScopedSession rotate(
            String rawRefreshToken,
            SecurityRequestContext context
    ) {

        Objects.requireNonNull(context);

        if (!isValidToken(rawRefreshToken)) {

            throw new InvalidRefreshSessionException();
        }

        String hash =
                tokenGenerator.hash(rawRefreshToken);

        RotationOutcome outcome =
                transactionTemplate.execute(
                        status -> rotateInsideTransaction(hash)
                );

        if (outcome == null || outcome.session() == null) {

            throw new InvalidRefreshSessionException();
        }

        return outcome.session();
    }

    private RotationOutcome rotateInsideTransaction(
            String hash
    ) {

        Optional<LockedSession> candidate =
                lockSession(hash);

        if (candidate.isEmpty()) {

            return RotationOutcome.rejected();
        }

        LockedSession locked = candidate.orElseThrow();

        RefreshSessionFamily family = locked.family();

        RefreshSession current = locked.session();

        Instant now = clock.instant();

        // Detectar reutilização de refresh token.

        if (current.revokedAt() != null) {

            if (current.replacedBySessionId() != null) {

                revokeFamily(
                        family,
                        now,
                        "TOKEN_REUSE"
                );
            }

            return RotationOutcome.rejected();
        }

        if (!current.isActive(now)
                || now.isBefore(current.createdAt())
                || now.isBefore(family.createdAt())) {

            return RotationOutcome.rejected();
        }

        // Revalidar a identidade com a conta bloqueada.

        Optional<ScopedAuthenticatedIdentity> resolved =
                identityResolver.resolve(family);

        if (resolved.isEmpty()) {

            revokeFamily(
                    family,
                    now,
                    "LOGOUT"
            );

            return RotationOutcome.rejected();
        }

        ScopedAuthenticatedIdentity identity =
                CustomerSessionIdentityPolicy.requireCustomer(
                        resolved.orElseThrow()
                );

        if (!identity.userId().equals(family.userId())) {

            revokeFamily(
                    family,
                    now,
                    "LOGOUT"
            );

            return RotationOutcome.rejected();
        }

        Instant expiresAt =
                sessionPolicy.calculateExpiration(
                        family.createdAt(),
                        now
                );

        if (!expiresAt.isAfter(now)) {

            revokeFamily(
                    family,
                    now,
                    "LOGOUT"
            );

            return RotationOutcome.rejected();
        }

        String rawReplacement =
                tokenGenerator.generate();

        RefreshSession replacement = new RefreshSession(
                UUID.randomUUID(),
                family.id(),
                family.userId(),
                null,
                tokenGenerator.hash(rawReplacement),
                now,
                expiresAt,
                null,
                null
        );

        sessionRepository.save(replacement);

        sessionRepository.save(
                current.revoke(
                        now,
                        replacement.id()
                )
        );

        String accessToken =
                accessTokenPort.issueScoped(identity);

        return new RotationOutcome(
                new IssuedScopedSession(
                        accessToken,
                        rawReplacement,
                        identity,
                        expiresAt
                )
        );
    }

    @Override
    public void revoke(
            String rawRefreshToken,
            SecurityRequestContext context
    ) {

        Objects.requireNonNull(context);

        if (!isValidToken(rawRefreshToken)) {

            return;
        }

        String hash =
                tokenGenerator.hash(rawRefreshToken);

        transactionTemplate.executeWithoutResult(
                status -> lockSession(hash)
                        .ifPresent(locked ->
                                revokeFamily(
                                        locked.family(),
                                        clock.instant(),
                                        "LOGOUT"
                                )
                        )
        );
    }

    private Optional<LockedSession> lockSession(
            String hash
    ) {

        // 1. Identificar preliminarmente a sessão.
        // Nenhum bloqueio de família é adquirido nesta etapa.

        Optional<RefreshSession> preliminary =
                sessionRepository.findByTokenHash(hash);

        if (preliminary.isEmpty()) {

            return Optional.empty();
        }

        RefreshSession preliminarySession =
                preliminary.orElseThrow();

        if (preliminarySession.tenantId() != null) {

            return Optional.empty();
        }

        // 2. Bloquear primeiro a conta CUSTOMER.
        // Mesma ordem utilizada pela recuperação de senha.

        if (!identityResolver.lockAccount(
                preliminarySession.userId()
        )) {

            return Optional.empty();
        }

        // 3. Bloquear a família somente após bloquear a conta.

        Optional<RefreshSessionFamily> candidate =
                familyRepository.findByIdForUpdate(
                        preliminarySession.familyId()
                );

        if (candidate.isEmpty()) {

            return Optional.empty();
        }

        RefreshSessionFamily family =
                candidate.orElseThrow();

        if (!family.isActive()
                || !family.belongsToContext(
                AuthenticationContext.CUSTOMER
        )
                || family.tenantId() != null
                || !family.userId().equals(
                preliminarySession.userId()
        )) {

            return Optional.empty();
        }

        // 4. Consultar novamente e bloquear a sessão.
        // Não confiar no estado da consulta preliminar.

        return sessionRepository
                .findByTokenHashForUpdate(hash)
                .filter(session ->
                        preliminarySession.id().equals(
                                session.id()
                        )
                                && family.id().equals(
                                session.familyId()
                        )
                                && family.userId().equals(
                                session.userId()
                        )
                                && session.tenantId() == null
                )
                .map(session ->
                        new LockedSession(
                                family,
                                session
                        )
                );
    }

    private void revokeFamily(
            RefreshSessionFamily family,
            Instant now,
            String reason
    ) {

        familyRepository.save(
                family.revoke(now, reason)
        );

        sessionRepository.revokeActiveSessionsByFamilyId(
                family.id(),
                now
        );
    }

    private boolean isValidToken(String token) {

        return token != null
                && TOKEN_PATTERN.matcher(token).matches();
    }

    private record LockedSession(
            RefreshSessionFamily family,
            RefreshSession session
    ) {
    }

    private record RotationOutcome(
            IssuedScopedSession session
    ) {

        static RotationOutcome rejected() {

            return new RotationOutcome(null);
        }
    }
}
