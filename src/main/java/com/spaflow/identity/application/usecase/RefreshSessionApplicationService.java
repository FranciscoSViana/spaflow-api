package com.spaflow.identity.application.usecase;

import com.spaflow.identity.application.exception.InvalidRefreshSessionException;
import com.spaflow.identity.application.port.in.*;
import com.spaflow.identity.application.port.out.*;
import com.spaflow.identity.domain.model.*;
import com.spaflow.tenant.application.port.out.TenantRepositoryPort;
import com.spaflow.tenant.domain.model.TenantStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Service
public class RefreshSessionApplicationService
        implements RotateRefreshTokenUseCase,
        RevokeRefreshSessionUseCase {

    private static final String LOGOUT = "LOGOUT";

    private static final String REUSE_DETECTED =
            "REUSE_DETECTED";

    private static final String TOKEN_PATTERN =
            "[A-Za-z0-9_-]{43}";

    private final RefreshSessionRepositoryPort sessionRepository;
    private final RefreshSessionFamilyRepositoryPort familyRepository;
    private final RefreshTokenGeneratorPort tokenGenerator;
    private final UserRepositoryPort userRepository;
    private final TenantMembershipRepositoryPort membershipRepository;
    private final TenantRepositoryPort tenantRepository;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;
    private final RefreshSessionPolicy sessionPolicy;
    private final AccessTokenPort accessTokenPort;
    private final SecurityAuditApplicationService securityAudit;

    public RefreshSessionApplicationService(
            RefreshSessionRepositoryPort sessionRepository,
            RefreshSessionFamilyRepositoryPort familyRepository,
            RefreshTokenGeneratorPort tokenGenerator,
            UserRepositoryPort userRepository,
            TenantMembershipRepositoryPort membershipRepository,
            TenantRepositoryPort tenantRepository,
            TransactionTemplate transactionTemplate,
            Clock clock,
            RefreshSessionPolicy sessionPolicy,
            AccessTokenPort accessTokenPort,
            SecurityAuditApplicationService securityAudit
    ) {
        this.sessionRepository = sessionRepository;
        this.familyRepository = familyRepository;
        this.tokenGenerator = tokenGenerator;
        this.userRepository = userRepository;
        this.membershipRepository = membershipRepository;
        this.tenantRepository = tenantRepository;
        this.transactionTemplate = transactionTemplate;
        this.clock = clock;
        this.sessionPolicy = sessionPolicy;
        this.accessTokenPort = accessTokenPort;
        this.securityAudit = securityAudit;
    }

    @Override
    public RotatedRefreshToken rotate(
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
                    "Não foi possível processar a rotação da sessão."
            );
        }

        // Preserva a confirmação das revogações
        // e auditorias antes de lançar a exceção.
        if (outcome.token() == null) {
            throw new InvalidRefreshSessionException();
        }

        return outcome.token();
    }

    private RotationOutcome rotateInsideTransaction(
            String tokenHash,
            SecurityRequestContext context
    ) {

        UUID familyId = sessionRepository
                .findFamilyIdByTokenHash(tokenHash)
                .orElse(null);

        if (familyId == null) {
            return rejectUnknown(context);
        }

        // 1. Bloquear a família.
        RefreshSessionFamily family = familyRepository
                .findByIdForUpdate(familyId)
                .orElse(null);

        // Isolamento obrigatório antes da rotação.
        if (family == null
                || !family.isActive()
                || !family.belongsToContext(
                AuthenticationContext.TENANT
        )) {

            return rejectUnknown(context);
        }

        // 2. Bloquear a sessão.
        RefreshSession current = sessionRepository
                .findByTokenHashForUpdate(tokenHash)
                .orElse(null);

        if (!RefreshSessionContextPolicy.permits(
                family,
                current,
                AuthenticationContext.TENANT
        )) {

            return rejectUnknown(context);
        }

        Instant now = clock.instant();

        // 3. Detectar reutilização.
        if (current.revokedAt() != null) {

            if (current.replacedBySessionId() != null) {

                revokeFamily(
                        family,
                        now,
                        REUSE_DETECTED,
                        context
                );

                return rejectKnown(
                        family,
                        SecurityAuditEventType.REFRESH_REUSE_DETECTED,
                        context
                );
            }

            return rejectKnown(
                    family,
                    SecurityAuditEventType.REFRESH_FAILURE,
                    context
            );
        }

        // 4. Validar integridade temporal.
        if (now.isBefore(family.createdAt())
                || now.isBefore(current.createdAt())) {

            return rejectKnown(
                    family,
                    SecurityAuditEventType.REFRESH_FAILURE,
                    context
            );
        }

        // 5. Validar expiração absoluta da família.
        if (sessionPolicy.isFamilyExpired(
                family.createdAt(),
                now
        )) {

            return rejectKnown(
                    family,
                    SecurityAuditEventType.REFRESH_FAMILY_EXPIRED,
                    context
            );
        }

        // 6. Validar expiração da sessão.
        if (!current.isActive(now)) {

            return rejectKnown(
                    family,
                    SecurityAuditEventType.REFRESH_SESSION_EXPIRED,
                    context
            );
        }

        // 7. Revalidar o usuário.
        User user = userRepository
                .findById(current.userId())
                .orElse(null);

        if (user == null
                || !user.canAuthenticate()
                || user.emailVerifiedAt() == null) {

            return rejectKnown(
                    family,
                    SecurityAuditEventType.REFRESH_FAILURE,
                    context
            );
        }

        // 8. Revalidar o estabelecimento.
        boolean tenantActive = tenantRepository
                .findById(current.tenantId())
                .map(tenant ->
                        tenant.getStatus() == TenantStatus.ACTIVE
                )
                .orElse(false);

        if (!tenantActive) {

            return rejectKnown(
                    family,
                    SecurityAuditEventType.REFRESH_FAILURE,
                    context
            );
        }

        // 9. Revalidar o vínculo administrativo.
        TenantMembership membership = membershipRepository
                .findByTenantIdAndUserId(
                        current.tenantId(),
                        user.id()
                )
                .orElse(null);

        if (membership == null
                || !membership.canAccess(
                current.tenantId()
        )) {

            return rejectKnown(
                    family,
                    SecurityAuditEventType.REFRESH_FAILURE,
                    context
            );
        }

        // 10. Gerar a sessão substituta.
        String newRawToken =
                tokenGenerator.generate();

        String newTokenHash =
                tokenGenerator.hash(newRawToken);

        UUID newSessionId =
                UUID.randomUUID();

        Instant expiresAt =
                sessionPolicy.calculateExpiration(
                        family.createdAt(),
                        now
                );

        RefreshSession replacement =
                new RefreshSession(
                        newSessionId,
                        family.id(),
                        user.id(),
                        current.tenantId(),
                        newTokenHash,
                        now,
                        expiresAt,
                        null,
                        null
                );

        sessionRepository.save(replacement);

        // 11. Revogar a sessão anterior.
        sessionRepository.save(
                current.revoke(
                        now,
                        newSessionId
                )
        );

        // 12. Emitir JWT administrativo.
        AuthenticatedIdentity identity =
                new AuthenticatedIdentity(
                        user.id(),
                        current.tenantId(),
                        user.email(),
                        user.fullName(),
                        membership.role()
                );

        String accessToken =
                accessTokenPort.issue(identity);

        RotatedRefreshToken rotatedToken =
                new RotatedRefreshToken(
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

        return RotationOutcome.success(
                rotatedToken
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

        String tokenHash =
                tokenGenerator.hash(rawRefreshToken);

        transactionTemplate.executeWithoutResult(status -> {

            UUID familyId = sessionRepository
                    .findFamilyIdByTokenHash(tokenHash)
                    .orElse(null);

            if (familyId == null) {
                return;
            }

            // Preserva a ordem dos bloqueios.
            RefreshSessionFamily family = familyRepository
                    .findByIdForUpdate(familyId)
                    .orElse(null);

            // Logout administrativo não pode
            // revogar sessões globais ou de clientes.
            if (family == null
                    || !family.isActive()
                    || !family.belongsToContext(
                    AuthenticationContext.TENANT
            )) {

                return;
            }

            RefreshSession current = sessionRepository
                    .findByTokenHashForUpdate(tokenHash)
                    .orElse(null);

            if (!RefreshSessionContextPolicy.permits(
                    family,
                    current,
                    AuthenticationContext.TENANT
            )) {

                return;
            }

            Instant now = clock.instant();

            boolean rotatedToken =
                    current.revokedAt() != null
                            && current.replacedBySessionId() != null;

            if (!current.isActive(now)
                    && !rotatedToken) {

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

    private boolean isValidToken(String token) {

        return token != null
                && token.matches(TOKEN_PATTERN);
    }

    private RotationOutcome rejectUnknown(
            SecurityRequestContext context
    ) {

        securityAudit.recordInCurrentTransaction(
                null,
                null,
                SecurityAuditEventType.REFRESH_FAILURE,
                SecurityAuditOutcome.FAILURE,
                context
        );

        return RotationOutcome.rejected();
    }

    private RotationOutcome rejectKnown(
            RefreshSessionFamily family,
            SecurityAuditEventType eventType,
            SecurityRequestContext context
    ) {

        securityAudit.recordInCurrentTransaction(
                family.userId(),
                family.tenantId(),
                eventType,
                SecurityAuditOutcome.FAILURE,
                context
        );

        return RotationOutcome.rejected();
    }

    private void recordSuccess(
            RefreshSessionFamily family,
            SecurityAuditEventType eventType,
            SecurityRequestContext context
    ) {

        securityAudit.recordInCurrentTransaction(
                family.userId(),
                family.tenantId(),
                eventType,
                SecurityAuditOutcome.SUCCESS,
                context
        );
    }

    private record RotationOutcome(
            RotatedRefreshToken token
    ) {

        static RotationOutcome success(
                RotatedRefreshToken token
        ) {

            return new RotationOutcome(token);
        }

        static RotationOutcome rejected() {

            return new RotationOutcome(null);
        }
    }
}
