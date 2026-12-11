package com.spaflow.identity.application.usecase;

import com.spaflow.identity.application.exception.InvalidCredentialsException;
import com.spaflow.identity.application.port.in.*;
import com.spaflow.identity.application.port.out.RefreshTokenGeneratorPort;
import com.spaflow.identity.application.port.out.TenantLoginSelectionRepositoryPort;
import com.spaflow.identity.application.port.out.TenantMembershipRepositoryPort;
import com.spaflow.identity.application.port.out.UserRepositoryPort;
import com.spaflow.identity.domain.model.SecurityAuditEventType;
import com.spaflow.identity.domain.model.TenantLoginSelection;
import com.spaflow.identity.domain.model.TenantMembership;
import com.spaflow.identity.domain.model.User;
import com.spaflow.tenant.application.port.out.TenantRepositoryPort;
import com.spaflow.tenant.domain.model.Tenant;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class TenantLoginApplicationService
        implements TenantLoginUseCase {

    private static final Duration SELECTION_TTL =
            Duration.ofMinutes(5);

    private final GlobalCredentialAuthenticationService credentials;

    private final UserRepositoryPort users;

    private final TenantMembershipRepositoryPort memberships;

    private final TenantRepositoryPort tenants;

    private final TenantLoginSelectionRepositoryPort selections;

    private final RefreshTokenGeneratorPort tokenGenerator;

    private final TenantSessionIssuer sessionIssuer;

    private final TransactionTemplate transactionTemplate;

    private final Clock clock;

    private final SecurityAuditApplicationService securityAudit;

    public TenantLoginApplicationService(
            GlobalCredentialAuthenticationService credentials,
            UserRepositoryPort users,
            TenantMembershipRepositoryPort memberships,
            TenantRepositoryPort tenants,
            TenantLoginSelectionRepositoryPort selections,
            RefreshTokenGeneratorPort tokenGenerator,
            TenantSessionIssuer sessionIssuer,
            TransactionTemplate transactionTemplate,
            Clock clock,
            SecurityAuditApplicationService securityAudit
    ) {

        this.credentials = credentials;
        this.users = users;
        this.memberships = memberships;
        this.tenants = tenants;
        this.selections = selections;
        this.tokenGenerator = tokenGenerator;
        this.sessionIssuer = sessionIssuer;
        this.transactionTemplate = transactionTemplate;
        this.clock = clock;
        this.securityAudit = securityAudit;
    }

    @Override
    public TenantLoginResult login(
            String email,
            String password,
            UUID requestedTenantId,
            SecurityRequestContext context
    ) {

        Objects.requireNonNull(context);

        try {

            return Objects.requireNonNull(
                    transactionTemplate.execute(
                            status -> loginInsideTransaction(
                                    email,
                                    password,
                                    requestedTenantId,
                                    context
                            )
                    )
            );

        } catch (InvalidCredentialsException exception) {

            auditFailure(context);

            throw exception;
        }
    }

    private TenantLoginResult loginInsideTransaction(
            String email,
            String password,
            UUID requestedTenantId,
            SecurityRequestContext context
    ) {

        User user = credentials.authenticate(
                email,
                password
        );

        List<EligibleTenant> eligible =
                findEligibleTenants(user.id());

        if (eligible.isEmpty()) {

            throw new InvalidCredentialsException();
        }

        // Compatibilidade temporária com clientes existentes
        // que ainda enviam tenantId no login.
        if (requestedTenantId != null) {

            boolean allowed = eligible.stream()
                    .anyMatch(option ->
                            option.tenantId()
                                    .equals(requestedTenantId)
                    );

            if (!allowed) {

                throw new InvalidCredentialsException();
            }

            return authenticated(
                    user,
                    requestedTenantId,
                    context
            );
        }

        if (eligible.size() == 1) {

            return authenticated(
                    user,
                    eligible.getFirst().tenantId(),
                    context
            );
        }

        Instant now = clock.instant();

        String rawToken = tokenGenerator.generate();

        TenantLoginSelection selection =
                new TenantLoginSelection(
                        UUID.randomUUID(),
                        user.id(),
                        selectionHash(rawToken),
                        credentialFingerprint(user),
                        eligible.stream()
                                .map(EligibleTenant::tenantId)
                                .collect(Collectors.toUnmodifiableSet()),
                        now,
                        now.plus(SELECTION_TTL),
                        null
                );

        selections.save(selection);

        return new TenantLoginResult.SelectionRequired(
                rawToken,
                selection.expiresAt(),
                eligible
        );
    }

    @Override
    public IssuedLoginSession selectTenant(
            String selectionToken,
            UUID tenantId,
            SecurityRequestContext context
    ) {

        Objects.requireNonNull(context);

        try {

            if (selectionToken == null
                    || !selectionToken.matches(
                    "[A-Za-z0-9_-]{43}"
            )
                    || tenantId == null) {

                throw new InvalidCredentialsException();
            }

            return Objects.requireNonNull(
                    transactionTemplate.execute(
                            status -> selectInsideTransaction(
                                    selectionToken,
                                    tenantId,
                                    context
                            )
                    )
            );

        } catch (InvalidCredentialsException exception) {

            auditFailure(context);

            throw exception;
        }
    }

    private IssuedLoginSession selectInsideTransaction(
            String rawToken,
            UUID tenantId,
            SecurityRequestContext context
    ) {

        TenantLoginSelection selection =
                selections.findByTokenHashForUpdate(
                                selectionHash(rawToken)
                        )
                        .orElseThrow(
                                InvalidCredentialsException::new
                        );

        Instant now = clock.instant();

        if (!selection.canSelect(tenantId, now)) {

            throw new InvalidCredentialsException();
        }

        User user = users.findById(selection.userId())
                .filter(User::canAuthenticate)
                .filter(candidate ->
                        candidate.emailVerifiedAt() != null
                )
                .orElseThrow(
                        InvalidCredentialsException::new
                );

        if (!sameFingerprint(
                selection.credentialFingerprint(),
                credentialFingerprint(user)
        )) {

            throw new InvalidCredentialsException();
        }

        AuthenticatedIdentity identity =
                resolveIdentity(user, tenantId);

        if (!selections.consume(
                selection.id(),
                clock.instant()
        )) {

            throw new InvalidCredentialsException();
        }

        return sessionIssuer.issue(
                identity,
                context
        );
    }

    private TenantLoginResult.Authenticated authenticated(
            User user,
            UUID tenantId,
            SecurityRequestContext context
    ) {

        AuthenticatedIdentity identity =
                resolveIdentity(user, tenantId);

        return new TenantLoginResult.Authenticated(
                sessionIssuer.issue(identity, context)
        );
    }

    private AuthenticatedIdentity resolveIdentity(
            User user,
            UUID tenantId
    ) {

        tenants.findById(tenantId)
                .filter(Tenant::canOperate)
                .orElseThrow(
                        InvalidCredentialsException::new
                );

        TenantMembership membership =
                memberships.findByTenantIdAndUserId(
                                tenantId,
                                user.id()
                        )
                        .filter(candidate ->
                                candidate.canAccess(tenantId)
                        )
                        .orElseThrow(
                                InvalidCredentialsException::new
                        );

        return new AuthenticatedIdentity(
                user.id(),
                tenantId,
                user.email(),
                user.fullName(),
                membership.role()
        );
    }

    private List<EligibleTenant> findEligibleTenants(
            UUID userId
    ) {

        return memberships.findByUserId(userId)
                .stream()
                .filter(membership ->
                        membership.canAccess(
                                membership.tenantId()
                        )
                )
                .flatMap(membership ->
                        tenants.findById(
                                        membership.tenantId()
                                )
                                .filter(Tenant::canOperate)
                                .map(tenant ->
                                        new EligibleTenant(
                                                tenant.getId(),
                                                tenant.getName(),
                                                tenant.getSlug(),
                                                membership.role()
                                        )
                                )
                                .stream()
                )
                .distinct()
                .sorted(
                        Comparator.comparing(
                                EligibleTenant::name,
                                String.CASE_INSENSITIVE_ORDER
                        ).thenComparing(
                                EligibleTenant::tenantId
                        )
                )
                .toList();
    }

    private String selectionHash(
            String rawToken
    ) {

        return tokenGenerator.hash(
                "TENANT_SELECTION_V1:" + rawToken
        );
    }

    private String credentialFingerprint(
            User user
    ) {

        return tokenGenerator.hash(
                "TENANT_SELECTION_CREDENTIAL_V1:"
                        + user.id()
                        + ":"
                        + user.passwordHash()
        );
    }

    private boolean sameFingerprint(
            String expected,
            String actual
    ) {

        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                actual.getBytes(StandardCharsets.UTF_8)
        );
    }

    private void auditFailure(
            SecurityRequestContext context
    ) {

        securityAudit.recordIndependentFailure(
                SecurityAuditEventType.LOGIN_FAILURE,
                context
        );
    }
}
