package com.spaflow.access.application;

import com.spaflow.access.application.port.in.SupportGrantUseCase;
import com.spaflow.access.application.port.out.SupportGrantRepositoryPort;
import com.spaflow.access.domain.model.SupportGrant;
import com.spaflow.access.domain.model.SupportGrantPermission;
import com.spaflow.access.domain.model.SupportGrantStatus;
import com.spaflow.shared.security.PermissionAuthorizationService;
import com.spaflow.shared.security.PlatformOwnerAuthorization;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;

@Service
public class SupportGrantService implements SupportGrantUseCase {

    private static final Duration MAX_DURATION =
            Duration.ofHours(24);

    private static final int MAX_PAGE_SIZE = 100;

    private static final int MAX_PERMISSIONS = 50;

    private static final UUID NIL_UUID =
            new UUID(0L, 0L);

    private final SupportGrantRepositoryPort repository;

    private final PermissionAuthorizationService authorization;

    private final JdbcTemplate jdbc;

    public SupportGrantService(
            SupportGrantRepositoryPort repository,
            PermissionAuthorizationService authorization,
            JdbcTemplate jdbc
    ) {

        this.repository = repository;
        this.authorization = authorization;
        this.jdbc = jdbc;
    }

    @Override
    @Transactional(readOnly = true)
    public List<SupportGrantPermission> findAllowedPermissions(
            Authentication authentication
    ) {

        requireOwner(authentication);

        return List.copyOf(
                repository.findAllowedPermissions()
        );
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public SupportGrant create(
            Authentication authentication,
            GrantCommand command
    ) {

        UUID actorId = requireOwner(authentication);

        if (command == null) {

            throw badRequest("Concessão inválida");
        }

        requireUuid(command.userId());

        requireUuid(command.tenantId());

        if (actorId.equals(command.userId())) {

            throw badRequest(
                    "Não é permitido conceder suporte a si mesmo"
            );
        }

        String reason = command.reason() == null
                ? ""
                : command.reason().trim();

        if (reason.isBlank()
                || reason.length() > 500) {

            throw badRequest(
                    "Informe uma justificativa válida"
            );
        }

        if (command.expiresAt() == null) {

            throw badRequest(
                    "Informe a data de expiração"
            );
        }

        List<String> permissionCodes =
                validatePermissionCodes(
                        command.permissionCodes()
                );

        repository.lockBeneficiary(
                command.userId()
        );

        if (!repository.isEligibleBeneficiary(
                command.userId()
        )) {

            throw badRequest(
                    "Beneficiário não elegível para suporte"
            );
        }

        if (!repository.isOperationalTenant(
                command.tenantId()
        )) {

            throw badRequest(
                    "Estabelecimento indisponível"
            );
        }

        if (!repository.lockAndValidateAllowedPermissions(
                permissionCodes
        )) {

            throw badRequest(
                    "Uma ou mais permissões não são elegíveis "
                            + "para suporte"
            );
        }

        Instant now = Instant.now();

        if (!command.expiresAt().isAfter(now)
                || command.expiresAt().isAfter(
                now.plus(MAX_DURATION)
        )) {

            throw badRequest(
                    "A validade deve ser superior ao horário atual "
                            + "e não pode exceder 24 horas"
            );
        }

        if (repository.hasActiveGrant(
                command.userId(),
                command.tenantId(),
                now
        )) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Já existe uma concessão ativa"
            );
        }

        SupportGrant grant = new SupportGrant(
                UUID.randomUUID(),
                command.userId(),
                command.tenantId(),
                actorId,
                reason,
                command.expiresAt(),
                null,
                now,
                permissionCodes
        );

        repository.insert(grant);

        repository.audit(
                actorId,
                grant,
                "SUPPORT_GRANT_CREATED"
        );

        return grant;
    }

    @Override
    @Transactional(readOnly = true)
    public SupportGrant findById(
            Authentication authentication,
            UUID grantId
    ) {

        requireOwner(authentication);

        requireUuid(grantId);

        return repository.findById(grantId)
                .orElseThrow(this::notFound);
    }

    @Override
    @Transactional(
            readOnly = true,
            isolation = Isolation.REPEATABLE_READ
    )
    public GrantPage findAll(
            Authentication authentication,
            UUID userId,
            UUID tenantId,
            SupportGrantStatus status,
            int page,
            int size
    ) {

        requireOwner(authentication);

        if (userId != null) {

            requireUuid(userId);
        }

        if (tenantId != null) {

            requireUuid(tenantId);
        }

        if (page < 0
                || size < 1
                || size > MAX_PAGE_SIZE) {

            throw badRequest(
                    "Paginação inválida"
            );
        }

        Instant now = Instant.now();

        long total = repository.count(
                userId,
                tenantId,
                status,
                now
        );

        List<SupportGrant> content =
                repository.findAll(
                        userId,
                        tenantId,
                        status,
                        now,
                        page,
                        size
                );

        long totalPages = total == 0
                ? 0
                : 1 + ((total - 1) / size);

        return new GrantPage(
                content,
                page,
                size,
                total,
                totalPages
        );
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void revoke(
            Authentication authentication,
            UUID grantId
    ) {

        UUID actorId = requireOwner(authentication);

        requireUuid(grantId);

        SupportGrant grant = repository
                .findById(grantId)
                .orElseThrow(this::notFound);

        repository.lockBeneficiary(
                grant.userId()
        );

        grant = repository.findById(grantId)
                .orElseThrow(this::notFound);

        if (grant.revokedAt() != null) {

            return;
        }

        Instant now = Instant.now();

        if (!grant.isActiveAt(now)) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "A concessão já expirou"
            );
        }

        boolean revoked = repository.revoke(
                grantId,
                now
        );

        if (!revoked) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "A concessão não está mais ativa"
            );
        }

        repository.audit(
                actorId,
                grant,
                "SUPPORT_GRANT_REVOKED"
        );
    }

    private List<String> validatePermissionCodes(
            List<String> permissionCodes
    ) {

        if (permissionCodes == null
                || permissionCodes.isEmpty()
                || permissionCodes.size() > MAX_PERMISSIONS) {

            throw badRequest(
                    "Selecione entre 1 e 50 permissões de suporte"
            );
        }

        for (String code : permissionCodes) {

            if (code == null
                    || code.isBlank()
                    || code.length() > 150
                    || !code.startsWith("tenant.")
                    || !code.equals(code.trim())) {

                throw badRequest(
                        "Código de permissão inválido"
                );
            }
        }

        if (new HashSet<>(permissionCodes).size()
                != permissionCodes.size()) {

            throw badRequest(
                    "Não são permitidas permissões duplicadas"
            );
        }

        return permissionCodes.stream()
                .sorted()
                .toList();
    }

    private UUID requireOwner(
            Authentication authentication
    ) {

        if (!(authentication
                instanceof JwtAuthenticationToken token)
                || !token.isAuthenticated()
                || !PlatformOwnerAuthorization.isOwner(
                authentication,
                jdbc
        )
                || !authorization.can(
                authentication,
                "platform.support.grant",
                null
        )) {

            throw new AccessDeniedException(
                    "Operação restrita ao proprietário da plataforma"
            );
        }

        try {

            UUID actorId = UUID.fromString(
                    token.getToken().getSubject()
            );

            if (NIL_UUID.equals(actorId)) {

                throw new IllegalArgumentException(
                        "Identidade inválida"
                );
            }

            return actorId;

        } catch (IllegalArgumentException
                 | NullPointerException exception) {

            throw new AccessDeniedException(
                    "Identidade inválida"
            );
        }
    }

    private void requireUuid(UUID id) {

        if (id == null || NIL_UUID.equals(id)) {

            throw badRequest(
                    "Identificador inválido"
            );
        }
    }

    private ResponseStatusException badRequest(
            String message
    ) {

        return new ResponseStatusException(
                HttpStatus.BAD_REQUEST,
                message
        );
    }

    private ResponseStatusException notFound() {

        return new ResponseStatusException(
                HttpStatus.NOT_FOUND,
                "Concessão não encontrada"
        );
    }
}
