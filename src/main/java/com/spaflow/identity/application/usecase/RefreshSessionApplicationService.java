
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
public class RefreshSessionApplicationService implements RotateRefreshTokenUseCase, RevokeRefreshSessionUseCase {

    private static final String LOGOUT = "LOGOUT";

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

        // A exceção é lançada fora da transação
        // para preservar a revogação e a auditoria.
        if (outcome.token() == null) {

            throw new InvalidRefreshSessionException();
        }

        return outcome.token();
    }

    private RotationOutcome rotateInsideTransaction(
            String tokenHash,
            SecurityRequestContext context
    ) {

        // Consulta escalar: não carrega a entidade JPA.
        UUID familyId = sessionRepository
                .findFamilyIdByTokenHash(tokenHash)
                .orElse(null);

        if (familyId == null) {
            return rejectUnknown(context);
        }

        // Primeiro bloqueamos a família.
        RefreshSessionFamily family = familyRepository
                .findByIdForUpdate(familyId)
                .orElse(null);

        if (family == null || !family.isActive()) {
            return rejectUnknown(context);
        }

        // Depois bloqueamos a sessão.
        RefreshSession current = sessionRepository
                .findByTokenHashForUpdate(tokenHash)
                .orElse(null);

        if (current == null
                || !belongsToFamily(current, family)) {

            return rejectUnknown(context);
        }

        Instant now = clock.instant();

        // ==========================================
        // 1. DETECÇÃO DE REUTILIZAÇÃO
        // ==========================================

        if (current.revokedAt() != null) {

            if (current.replacedBySessionId() != null) {

                RefreshSessionFamily revokedFamily =
                        family.revoke(now, REUSE_DETECTED);

                familyRepository.save(revokedFamily);

                sessionRepository
                        .revokeActiveSessionsByFamilyId(
                                family.id(),
                                now
                        );

                recordSuccess(
                        family,
                        SecurityAuditEventType.SESSION_FAMILY_REVOKED,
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

        // ==========================================
        // 2. EXPIRAÇÃO DA SESSÃO
        // ==========================================

        if (!current.isActive(now)) {

            return rejectKnown(
                    family,
                    SecurityAuditEventType.REFRESH_SESSION_EXPIRED,
                    context
            );
        }

        // ==========================================
        // 3. VALIDAÇÃO DO CONTEXTO DA FAMÍLIA
        // ==========================================

        if (current.tenantId() == null
                || now.isBefore(family.createdAt())) {

            return rejectKnown(
                    family,
                    SecurityAuditEventType.REFRESH_FAILURE,
                    context
            );
        }

        // ==========================================
        // 4. EXPIRAÇÃO ABSOLUTA DA FAMÍLIA
        // ==========================================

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

        // ==========================================
        // 5. VALIDAÇÃO DO USUÁRIO
        // ==========================================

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

        // ==========================================
        // 6. VALIDAÇÃO DO TENANT
        // ==========================================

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

        // ==========================================
        // 7. VALIDAÇÃO DA MEMBERSHIP
        // ==========================================

        TenantMembership membership = membershipRepository
                .findByTenantIdAndUserId(
                        current.tenantId(),
                        user.id()
                )
                .orElse(null);

        if (membership == null
                || !membership.canAccess(current.tenantId())) {

            return rejectKnown(
                    family,
                    SecurityAuditEventType.REFRESH_FAILURE,
                    context
            );
        }

        // ==========================================
        // 8. GERAÇÃO DO NOVO REFRESH TOKEN
        // ==========================================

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
                        user.id(),
                        current.tenantId(),
                        newTokenHash,
                        now,
                        expiresAt,
                        null,
                        null
                );

        sessionRepository.save(replacement);

        // Revoga a sessão anterior e vincula a sucessora.
        RefreshSession revoked =
                current.revoke(
                        now,
                        newSessionId
                );

        sessionRepository.save(revoked);

        // ==========================================
        // 9. EMISSÃO DO ACCESS TOKEN
        // ==========================================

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

        // ==========================================
        // 10. AUDITORIA DE SUCESSO
        // ==========================================

        recordSuccess(
                family,
                SecurityAuditEventType.REFRESH_SUCCESS,
                context
        );

        return RotationOutcome.success(rotatedToken);
    }

    // ==============================================
    // LOGOUT E REVOGAÇÃO DA FAMÍLIA
    // ==============================================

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

            // Preserva a ordem global dos bloqueios:
            // primeiro a família, depois a sessão.
            RefreshSessionFamily family = familyRepository
                    .findByIdForUpdate(familyId)
                    .orElse(null);

            if (family == null || !family.isActive()) {
                return;
            }

            RefreshSession current = sessionRepository
                    .findByTokenHashForUpdate(tokenHash)
                    .orElse(null);

            if (current == null
                    || !belongsToFamily(current, family)) {

                return;
            }

            Instant now = clock.instant();

            // Permite identificar a família durante
            // um logout concorrente com a rotação.
            boolean rotatedToken =
                    current.revokedAt() != null
                            && current.replacedBySessionId() != null;

            if (!current.isActive(now) && !rotatedToken) {
                return;
            }

            RefreshSessionFamily revokedFamily =
                    family.revoke(now, LOGOUT);

            familyRepository.save(revokedFamily);

            sessionRepository
                    .revokeActiveSessionsByFamilyId(
                            family.id(),
                            now
                    );

            // Auditoria da revogação efetiva.
            recordSuccess(
                    family,
                    SecurityAuditEventType.SESSION_FAMILY_REVOKED,
                    context
            );

            // Auditoria do logout.
            recordSuccess(
                    family,
                    SecurityAuditEventType.LOGOUT_SUCCESS,
                    context
            );
        });
    }

    // ==============================================
    // VALIDAÇÕES AUXILIARES
    // ==============================================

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

        return token != null
                && token.matches(TOKEN_PATTERN);
    }

    // ==============================================
    // AUDITORIA DE FALHA SEM IDENTIDADE CONHECIDA
    // ==============================================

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

    // ==============================================
    // AUDITORIA DE FALHA COM IDENTIDADE CONHECIDA
    // ==============================================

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

    // ==============================================
    // AUDITORIA DE SUCESSO
    // ==============================================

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

    // ==============================================
    // RESULTADO INTERNO DA ROTAÇÃO
    // ==============================================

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
