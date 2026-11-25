package com.spaflow.identity.application.usecase;

import com.spaflow.identity.application.exception.InvalidRefreshSessionException;
import com.spaflow.identity.application.port.in.AuthenticatedIdentity;
import com.spaflow.identity.application.port.in.RevokeRefreshSessionUseCase;
import com.spaflow.identity.application.port.in.RotateRefreshTokenUseCase;
import com.spaflow.identity.application.port.in.RotatedRefreshToken;
import com.spaflow.identity.application.port.out.*;
import com.spaflow.identity.domain.model.RefreshSession;
import com.spaflow.identity.domain.model.RefreshSessionFamily;
import com.spaflow.identity.domain.model.TenantMembership;
import com.spaflow.identity.domain.model.User;
import com.spaflow.tenant.application.port.out.TenantRepositoryPort;
import com.spaflow.tenant.domain.model.TenantStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Service
public class RefreshSessionApplicationService
        implements RotateRefreshTokenUseCase, RevokeRefreshSessionUseCase {

    private static final Duration REFRESH_TTL = Duration.ofDays(7);

    private static final String REUSE_DETECTED = "REUSE_DETECTED";

    private static final String TOKEN_PATTERN = "[A-Za-z0-9_-]{43}";

    private final RefreshSessionRepositoryPort sessionRepository;
    private final RefreshSessionFamilyRepositoryPort familyRepository;
    private final RefreshTokenGeneratorPort tokenGenerator;
    private final UserRepositoryPort userRepository;
    private final TenantMembershipRepositoryPort membershipRepository;
    private final TenantRepositoryPort tenantRepository;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    public RefreshSessionApplicationService(
            RefreshSessionRepositoryPort sessionRepository,
            RefreshSessionFamilyRepositoryPort familyRepository,
            RefreshTokenGeneratorPort tokenGenerator,
            UserRepositoryPort userRepository,
            TenantMembershipRepositoryPort membershipRepository,
            TenantRepositoryPort tenantRepository,
            TransactionTemplate transactionTemplate,
            Clock clock
    ) {
        this.sessionRepository = sessionRepository;
        this.familyRepository = familyRepository;
        this.tokenGenerator = tokenGenerator;
        this.userRepository = userRepository;
        this.membershipRepository = membershipRepository;
        this.tenantRepository = tenantRepository;
        this.transactionTemplate = transactionTemplate;
        this.clock = clock;
    }

    @Override
    public RotatedRefreshToken rotate(String rawRefreshToken) {

        if (!isValidToken(rawRefreshToken)) {
            throw new InvalidRefreshSessionException();
        }

        String tokenHash = tokenGenerator.hash(rawRefreshToken);

        RotationOutcome outcome = transactionTemplate.execute(
                status -> rotateInsideTransaction(tokenHash)
        );

        // Rejeitamos fora da transação para não desfazer
        // a revogação da família em caso de replay.
        if (outcome == null || outcome.token() == null) {
            throw new InvalidRefreshSessionException();
        }

        return outcome.token();
    }

    private RotationOutcome rotateInsideTransaction(String tokenHash) {

        // Consulta escalar: não carrega a entidade JPA.
        UUID familyId = sessionRepository
                .findFamilyIdByTokenHash(tokenHash)
                .orElse(null);

        if (familyId == null) {
            return RotationOutcome.rejected();
        }

        // Primeiro bloqueamos a família.
        RefreshSessionFamily family = familyRepository
                .findByIdForUpdate(familyId)
                .orElse(null);

        if (family == null || !family.isActive()) {
            return RotationOutcome.rejected();
        }

        // Somente após bloquear a família,
        // carregamos e bloqueamos a sessão.
        RefreshSession current = sessionRepository
                .findByTokenHashForUpdate(tokenHash)
                .orElse(null);

        if (current == null || !belongsToFamily(current, family)) {
            return RotationOutcome.rejected();
        }

        Instant now = clock.instant();

        // Token revogado e anteriormente substituído:
        // possível reutilização de refresh token.
        if (current.revokedAt() != null) {

            if (current.replacedBySessionId() != null) {

                RefreshSessionFamily revokedFamily =
                        family.revoke(now, REUSE_DETECTED);

                familyRepository.save(revokedFamily);

                // Revoga também os tokens sucessores
                // que ainda estejam ativos.
                sessionRepository.revokeActiveSessionsByFamilyId(
                        family.id(),
                        now
                );
            }

            return RotationOutcome.rejected();
        }

        if (!current.isActive(now) || current.tenantId() == null) {
            return RotationOutcome.rejected();
        }

        User user = userRepository
                .findById(current.userId())
                .orElse(null);

        if (user == null
                || !user.canAuthenticate()
                || user.emailVerifiedAt() == null) {
            return RotationOutcome.rejected();
        }

        boolean tenantActive = tenantRepository
                .findById(current.tenantId())
                .map(tenant ->
                        tenant.getStatus() == TenantStatus.ACTIVE
                )
                .orElse(false);

        if (!tenantActive) {
            return RotationOutcome.rejected();
        }

        TenantMembership membership = membershipRepository
                .findByTenantIdAndUserId(
                        current.tenantId(),
                        user.id()
                )
                .orElse(null);

        if (membership == null
                || !membership.canAccess(current.tenantId())) {
            return RotationOutcome.rejected();
        }

        String newRawToken = tokenGenerator.generate();
        String newTokenHash = tokenGenerator.hash(newRawToken);

        UUID newSessionId = UUID.randomUUID();

        RefreshSession replacement = new RefreshSession(
                newSessionId,
                family.id(),
                user.id(),
                current.tenantId(),
                newTokenHash,
                now,
                now.plus(REFRESH_TTL),
                null,
                null
        );

        sessionRepository.save(replacement);

        RefreshSession revoked = current.revoke(
                now,
                newSessionId
        );

        sessionRepository.save(revoked);

        AuthenticatedIdentity identity = new AuthenticatedIdentity(
                user.id(),
                current.tenantId(),
                user.email(),
                user.fullName(),
                membership.role()
        );

        return RotationOutcome.success(
                new RotatedRefreshToken(
                        newRawToken,
                        identity
                )
        );
    }

    @Override
    public void revoke(String rawRefreshToken) {

        if (!isValidToken(rawRefreshToken)) {
            return;
        }

        String tokenHash = tokenGenerator.hash(rawRefreshToken);

        transactionTemplate.executeWithoutResult(status -> {

            UUID familyId = sessionRepository
                    .findFamilyIdByTokenHash(tokenHash)
                    .orElse(null);

            if (familyId == null) {
                return;
            }

            // Mantém a mesma ordem de bloqueios da rotação.
            RefreshSessionFamily family = familyRepository
                    .findByIdForUpdate(familyId)
                    .orElse(null);

            if (family == null || !family.isActive()) {
                return;
            }

            RefreshSession current = sessionRepository
                    .findByTokenHashForUpdate(tokenHash)
                    .orElse(null);

            if (current == null || !belongsToFamily(current, family)) {
                return;
            }

            Instant now = clock.instant();

            if (current.revokedAt() != null || !current.isActive(now)) {
                return;
            }

            // Logout revoga apenas esta sessão.
            sessionRepository.save(
                    current.revoke(now, null)
            );
        });
    }

    private boolean belongsToFamily(
            RefreshSession session,
            RefreshSessionFamily family
    ) {
        return session.familyId().equals(family.id())
                && session.userId().equals(family.userId())
                && Objects.equals(
                session.tenantId(),
                family.tenantId()
        );
    }

    private boolean isValidToken(String token) {
        return token != null && token.matches(TOKEN_PATTERN);
    }

    private record RotationOutcome(
            RotatedRefreshToken token
    ) {

        static RotationOutcome success(RotatedRefreshToken token) {
            return new RotationOutcome(token);
        }

        static RotationOutcome rejected() {
            return new RotationOutcome(null);
        }
    }
}
