package com.spaflow.identity.application.usecase;

import com.spaflow.identity.application.exception.InvalidRefreshSessionException;
import com.spaflow.identity.application.port.in.IssuedScopedSession;
import com.spaflow.identity.application.port.in.PlatformRefreshSessionUseCase;
import com.spaflow.identity.application.port.in.ScopedAuthenticatedIdentity;
import com.spaflow.identity.application.port.in.SecurityRequestContext;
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
import java.util.regex.Pattern;

@Service
public class PlatformRefreshSessionApplicationService
        implements PlatformRefreshSessionUseCase {

    private static final Pattern TOKEN_PATTERN =
            Pattern.compile("[A-Za-z0-9_-]{43}");

    private static final String LOGOUT = "LOGOUT";

    private static final String REUSE_DETECTED =
            "REUSE_DETECTED";

    private final RefreshSessionRepositoryPort sessionRepository;
    private final RefreshSessionFamilyRepositoryPort familyRepository;
    private final RefreshTokenGeneratorPort tokenGenerator;
    private final PlatformSessionIdentityResolver identityResolver;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;
    private final RefreshSessionPolicy sessionPolicy;
    private final ScopedAccessTokenPort accessTokenPort;
    private final SecurityAuditApplicationService securityAudit;

    public PlatformRefreshSessionApplicationService(
            RefreshSessionRepositoryPort sessionRepository,
            RefreshSessionFamilyRepositoryPort familyRepository,
            RefreshTokenGeneratorPort tokenGenerator,
            PlatformSessionIdentityResolver identityResolver,
            TransactionTemplate transactionTemplate,
            Clock clock,
            RefreshSessionPolicy sessionPolicy,
            ScopedAccessTokenPort accessTokenPort,
            SecurityAuditApplicationService securityAudit
    ) {
        this.sessionRepository = sessionRepository;
        this.familyRepository = familyRepository;
        this.tokenGenerator = tokenGenerator;
        this.identityResolver = identityResolver;
        this.transactionTemplate = transactionTemplate;
        this.clock = clock;
        this.sessionPolicy = sessionPolicy;
        this.accessTokenPort = accessTokenPort;
        this.securityAudit = securityAudit;
    }

    // =====================================================
    // RENOVAÇÃO
    // =====================================================

    @Override
    public IssuedScopedSession rotate(
            String rawRefreshToken,
            SecurityRequestContext context
    ) {

        Objects.requireNonNull(context);

        if (!isValidToken(rawRefreshToken)) {

            securityAudit.recordIndependentFailure(
                    SecurityAuditEventType.REFRESH_FAILURE,
                    context
            );

            throw new InvalidRefreshSessionException();
        }

        String tokenHash =
                tokenGenerator.hash(rawRefreshToken);

        RotationOutcome outcome =
                transactionTemplate.execute(
                        status -> rotateInsideTransaction(
                                tokenHash,
                                context
                        )
                );

        if (outcome == null) {
            throw new IllegalStateException(
                    "Não foi possível renovar a sessão global."
            );
        }

        // Lançar a exceção somente após a transação,
        // preservando revogações e auditorias.
        if (outcome.session() == null) {
            throw new InvalidRefreshSessionException();
        }

        return outcome.session();
    }

    private RotationOutcome rotateInsideTransaction(
            String tokenHash,
            SecurityRequestContext context
    ) {

        LockedSession locked = lockSession(tokenHash);

        if (locked == null) {

            return reject(
                    null,
                    SecurityAuditEventType.REFRESH_FAILURE,
                    context
            );
        }

        RefreshSessionFamily family = locked.family();

        RefreshSession current = locked.session();

        Instant now = clock.instant();

        // =================================================
        // 1. DETECÇÃO DE REUTILIZAÇÃO
        // =================================================

        if (current.revokedAt() != null) {

            if (current.replacedBySessionId() != null) {

                revokeFamily(
                        family,
                        now,
                        REUSE_DETECTED,
                        context
                );

                return reject(
                        family,
                        SecurityAuditEventType.REFRESH_REUSE_DETECTED,
                        context
                );
            }

            return reject(
                    family,
                    SecurityAuditEventType.REFRESH_FAILURE,
                    context
            );
        }

        // =================================================
        // 2. INTEGRIDADE TEMPORAL
        // =================================================

        if (now.isBefore(family.createdAt())
                || now.isBefore(current.createdAt())) {

            return reject(
                    family,
                    SecurityAuditEventType.REFRESH_FAILURE,
                    context
            );
        }

        // =================================================
        // 3. EXPIRAÇÃO ABSOLUTA DA FAMÍLIA
        // =================================================

        if (sessionPolicy.isFamilyExpired(
                family.createdAt(),
                now
        )) {

            return reject(
                    family,
                    SecurityAuditEventType.REFRESH_FAMILY_EXPIRED,
                    context
            );
        }

        // =================================================
        // 4. EXPIRAÇÃO DA SESSÃO
        // =================================================

        if (!current.isActive(now)) {

            return reject(
                    family,
                    SecurityAuditEventType.REFRESH_SESSION_EXPIRED,
                    context
            );
        }

        // =================================================
        // 5. REVALIDAÇÃO DA IDENTIDADE GLOBAL
        // =================================================

        ScopedAuthenticatedIdentity identity =
                identityResolver.resolve(family)
                        .orElse(null);

        if (identity == null
                || !family.userId().equals(identity.userId())
                || identity.context()
                != AuthenticationContext.PLATFORM
                || identity.tenantId() != null
                || !identity.role().isPlatform()) {

            return reject(
                    family,
                    SecurityAuditEventType.REFRESH_FAILURE,
                    context
            );
        }

        // =================================================
        // 6. GERAÇÃO DA NOVA SESSÃO
        // =================================================

        String newRawToken =
                tokenGenerator.generate();

        String newTokenHash =
                tokenGenerator.hash(newRawToken);

        UUID newSessionId = UUID.randomUUID();

        Instant expiresAt =
                sessionPolicy.calculateExpiration(
                        family.createdAt(),
                        now
                );

        RefreshSession replacement =
                new RefreshSession(
                        newSessionId,
                        family.id(),
                        family.userId(),
                        null,
                        newTokenHash,
                        now,
                        expiresAt,
                        null,
                        null
                );

        sessionRepository.save(replacement);

        // =================================================
        // 7. REVOGAÇÃO DA SESSÃO ANTERIOR
        // =================================================

        sessionRepository.save(
                current.revoke(
                        now,
                        newSessionId
                )
        );

        // =================================================
        // 8. EMISSÃO DO ACCESS TOKEN
        // =================================================

        String accessToken =
                accessTokenPort.issueScoped(identity);

        IssuedScopedSession result =
                new IssuedScopedSession(
                        accessToken,
                        newRawToken,
                        identity,
                        expiresAt
                );

        recordSuccess(
                family,
                SecurityAuditEventType.REFRESH_SUCCESS,
                context
        );

        return new RotationOutcome(result);
    }

    // =====================================================
    // LOGOUT
    // =====================================================

    @Override
    public void revoke(
            String rawRefreshToken,
            SecurityRequestContext context
    ) {

        Objects.requireNonNull(context);

        if (!isValidToken(rawRefreshToken)) {
            return;
        }

        String tokenHash =
                tokenGenerator.hash(rawRefreshToken);

        transactionTemplate.executeWithoutResult(status -> {

            LockedSession locked =
                    lockSession(tokenHash);

            if (locked == null) {
                return;
            }

            RefreshSessionFamily family =
                    locked.family();

            RefreshSession current =
                    locked.session();

            Instant now = clock.instant();

            boolean rotatedToken =
                    current.revokedAt() != null
                            && current.replacedBySessionId() != null;

            if (!current.isActive(now) && !rotatedToken) {
                return;
            }

            revokeFamily(
                    family,
                    now,
                    LOGOUT,
                    context
            );

            recordSuccess(
                    family,
                    SecurityAuditEventType.LOGOUT_SUCCESS,
                    context
            );
        });
    }

    // =====================================================
    // BLOQUEIOS E ISOLAMENTO
    // =====================================================

    private LockedSession lockSession(String tokenHash) {

        UUID familyId = sessionRepository
                .findFamilyIdByTokenHash(tokenHash)
                .orElse(null);

        if (familyId == null) {
            return null;
        }

        // Primeiro a família.
        RefreshSessionFamily family = familyRepository
                .findByIdForUpdate(familyId)
                .orElse(null);

        if (family == null
                || !family.isActive()
                || !family.belongsToContext(
                AuthenticationContext.PLATFORM
        )) {

            return null;
        }

        // Depois a sessão.
        RefreshSession session = sessionRepository
                .findByTokenHashForUpdate(tokenHash)
                .orElse(null);

        if (!RefreshSessionContextPolicy.permits(
                family,
                session,
                AuthenticationContext.PLATFORM
        )) {

            return null;
        }

        return new LockedSession(
                family,
                session
        );
    }

    // =====================================================
    // REVOGAÇÃO
    // =====================================================

    private void revokeFamily(
            RefreshSessionFamily family,
            Instant now,
            String reason,
            SecurityRequestContext context
    ) {

        familyRepository.save(
                family.revoke(now, reason)
        );

        sessionRepository.revokeActiveSessionsByFamilyId(
                family.id(),
                now
        );

        recordSuccess(
                family,
                SecurityAuditEventType.SESSION_FAMILY_REVOKED,
                context
        );
    }

    // =====================================================
    // AUDITORIA
    // =====================================================

    private RotationOutcome reject(
            RefreshSessionFamily family,
            SecurityAuditEventType event,
            SecurityRequestContext context
    ) {

        securityAudit.recordInCurrentTransaction(
                family == null ? null : family.userId(),
                null,
                event,
                SecurityAuditOutcome.FAILURE,
                context
        );

        return new RotationOutcome(null);
    }

    private void recordSuccess(
            RefreshSessionFamily family,
            SecurityAuditEventType event,
            SecurityRequestContext context
    ) {

        securityAudit.recordInCurrentTransaction(
                family.userId(),
                null,
                event,
                SecurityAuditOutcome.SUCCESS,
                context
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
    }
}
