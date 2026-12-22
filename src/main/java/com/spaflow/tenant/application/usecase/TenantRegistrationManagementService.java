package com.spaflow.tenant.application.usecase;

import com.spaflow.identity.application.port.out.PasswordHasherPort;
import com.spaflow.identity.domain.model.CustomerPasswordPolicy;
import com.spaflow.notification.application.port.out.NotificationPayloadCryptoPort;
import com.spaflow.notification.domain.model.NotificationChannel;
import com.spaflow.notification.domain.model.NotificationMessage;
import com.spaflow.shared.config.HttpSecurityPolicy;
import com.spaflow.tenant.application.port.in.CreateTenantUseCase;
import com.spaflow.tenant.application.port.in.TenantRegistrationManagementUseCase;
import com.spaflow.tenant.application.port.out.TenantRegistrationManagementRepositoryPort;
import com.spaflow.tenant.domain.model.TenantRegistrationStatus;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.util.HexFormat;
import java.util.UUID;

@Service
public class TenantRegistrationManagementService
        implements TenantRegistrationManagementUseCase {

    private final TenantRegistrationManagementRepositoryPort repository;
    private final CreateTenantUseCase createTenant;
    private final CurrentPlatformActorPort currentActor;
    private final TenantRegistrationTokenService tokens;
    private final PasswordHasherPort passwordHasher;
    private final NotificationPayloadCryptoPort crypto;
    private final Environment environment;
    private final Clock clock;

    public TenantRegistrationManagementService(
            TenantRegistrationManagementRepositoryPort repository,
            CreateTenantUseCase createTenant,
            CurrentPlatformActorPort currentActor,
            TenantRegistrationTokenService tokens,
            PasswordHasherPort passwordHasher,
            NotificationPayloadCryptoPort crypto,
            Environment environment,
            Clock clock
    ) {

        this.repository = repository;
        this.createTenant = createTenant;
        this.currentActor = currentActor;
        this.tokens = tokens;
        this.passwordHasher = passwordHasher;
        this.crypto = crypto;
        this.environment = environment;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public Page list(
            TenantRegistrationStatus status,
            int page,
            int size
    ) {

        if (page < 0 || size < 1 || size > 100) {
            throw new IllegalArgumentException(
                    "Paginação inválida."
            );
        }

        return new Page(
                repository.list(status, (long) page * size, size),
                page,
                size,
                repository.count(status)
        );
    }

    @Override
    @Transactional(readOnly = true)
    public Registration find(UUID registrationId) {
        return requireRegistration(registrationId, false);
    }

    @Override
    @Transactional
    public Registration approve(UUID registrationId) {

        UUID reviewerId = currentActor.requireUserId();

        Registration registration =
                requireRegistration(registrationId, true);

        // Aprovação idempotente.
        if (registration.status() == TenantRegistrationStatus.APPROVED) {
            return requireRegistration(registrationId, false);
        }

        requirePendingReview(registration);

        var tenant = createTenant.execute(
                registration.establishmentName(),
                registration.requestedSlug(),
                registration.timezone()
        );

        repository.approve(
                registrationId,
                reviewerId,
                tenant.getId()
        );

        issueInvitation(registration);

        return requireRegistration(registrationId, false);
    }

    @Override
    @Transactional
    public Registration reject(
            UUID registrationId,
            String reason
    ) {

        UUID reviewerId = currentActor.requireUserId();

        if (reason == null
                || reason.isBlank()
                || reason.trim().length() > 1000) {

            throw new IllegalArgumentException(
                    "Informe um motivo de recusa válido."
            );
        }

        Registration registration =
                requireRegistration(registrationId, true);

        String normalizedReason = reason.trim();

        if (registration.status() == TenantRegistrationStatus.REJECTED
                && normalizedReason.equals(registration.rejectionReason())) {

            return registration;
        }

        requirePendingReview(registration);

        repository.reject(
                registrationId,
                reviewerId,
                normalizedReason
        );

        return requireRegistration(registrationId, false);
    }

    @Override
    @Transactional
    public void resendInvitation(UUID registrationId) {

        currentActor.requireUserId();

        Registration registration =
                requireRegistration(registrationId, true);

        if (registration.status() != TenantRegistrationStatus.APPROVED
                || registration.ownerActivatedAt() != null) {

            throw new ManagementException(
                    FailureReason.INVALID_STATE,
                    "A solicitação não permite um novo convite."
            );
        }

        issueInvitation(registration);
    }

    @Override
    @Transactional
    public void activateOwner(
            UUID registrationId,
            String token,
            String password
    ) {

        if (registrationId == null
                || token == null
                || !token.matches("[A-Za-z0-9_-]{43}")
                || password == null
                || password.isBlank()
                || password.length() > 256) {

            throw invalidActivation();
        }

        Registration registration = repository
                .find(registrationId, true)
                .orElseThrow(this::invalidActivation);

        if (registration.status() != TenantRegistrationStatus.APPROVED
                || registration.approvedTenantId() == null
                || !repository.lockValidInvitation(
                registrationId,
                invitationHash(token)
        )) {

            throw invalidActivation();
        }

        UUID tenantId = registration.approvedTenantId();

        if (!repository.lockActiveTenant(tenantId)) {
            throw invalidActivation();
        }

        var existingUser = repository.lockUser(
                registration.ownerEmail()
        );

        UUID userId;

        if (existingUser.isPresent()) {

            var user = existingUser.get();

            // Nunca redefinir a senha de uma conta existente.
            if (!"ACTIVE".equals(user.status())
                    || user.emailVerifiedAt() == null
                    || !passwordHasher.matches(
                    password,
                    user.passwordHash()
            )) {

                throw invalidActivation();
            }

            userId = user.id();

        } else {

            CustomerPasswordPolicy.validate(password);

            userId = repository.createUser(
                    registration.ownerEmail(),
                    registration.ownerFullName(),
                    passwordHasher.hash(password)
            );

            // Possível criação concorrente da identidade.
            if (userId == null) {
                throw invalidActivation();
            }
        }

        repository.grantOwner(tenantId, userId);

        repository.activateInvitation(
                registrationId,
                userId
        );
    }

    private void issueInvitation(Registration registration) {

        String rawToken = tokens.issue(clock.instant()).rawToken();

        UUID messageId = UUID.randomUUID();

        String link = frontendBaseUrl()
                + "/cadastro/ativacao"
                + "#registrationId=" + registration.id()
                + "&token=" + rawToken;

        NotificationMessage message = new NotificationMessage(
                NotificationChannel.EMAIL,
                registration.ownerEmail(),
                "SpaFlow - Seu estabelecimento foi aprovado",
                """
                        Sua solicitação de cadastro foi aprovada.
                        
                        Acesse o endereço abaixo para ativar sua conta
                        de proprietário do estabelecimento:
                        
                        %s
                        
                        O convite é válido por 24 horas.
                        
                        Se você já possui uma conta no SpaFlow,
                        utilize a senha que já possui.
                        
                        Caso não tenha solicitado este cadastro,
                        ignore a mensagem.
                        """.formatted(link)
        );

        var encrypted = crypto.encrypt(
                registration.id(),
                messageId,
                message
        );

        boolean issued = repository.issueInvitation(
                registration.id(),
                invitationHash(rawToken),
                messageId,
                encrypted
        );

        if (!issued) {

            throw new ManagementException(
                    FailureReason.INVITATION_UNAVAILABLE,
                    "Não foi possível emitir outro convite. Aguarde antes de tentar novamente."
            );
        }
    }

    private Registration requireRegistration(
            UUID id,
            boolean forUpdate
    ) {

        return repository.find(id, forUpdate)
                .orElseThrow(() -> new ManagementException(
                        FailureReason.NOT_FOUND,
                        "Solicitação não encontrada."
                ));
    }

    private void requirePendingReview(
            Registration registration
    ) {

        if (registration.status()
                != TenantRegistrationStatus.PENDING_REVIEW) {

            throw new ManagementException(
                    FailureReason.INVALID_STATE,
                    "A solicitação não está pendente de análise."
            );
        }
    }

    private ManagementException invalidActivation() {

        return new ManagementException(
                FailureReason.INVALID_ACTIVATION,
                "Convite ou credenciais inválidos."
        );
    }

    private String frontendBaseUrl() {

        var origins = new HttpSecurityPolicy(environment)
                .allowedOrigins();

        String configured = environment.getProperty(
                "spaflow.tenant.registration.public-base-url"
        );

        if (configured != null && origins.contains(configured)) {
            return configured;
        }

        if (configured == null && origins.size() == 1) {
            return origins.getFirst();
        }

        throw new IllegalStateException(
                "Origem pública do SpaFlow não identificada."
        );
    }

    private static String invitationHash(String token) {

        try {

            byte[] bytes = (
                    "SPAFLOW_OWNER_INVITATION_V1:" + token
            ).getBytes(StandardCharsets.UTF_8);

            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256")
                            .digest(bytes)
            );

        } catch (NoSuchAlgorithmException exception) {

            throw new IllegalStateException(
                    "Algoritmo criptográfico indisponível."
            );
        }
    }
}
