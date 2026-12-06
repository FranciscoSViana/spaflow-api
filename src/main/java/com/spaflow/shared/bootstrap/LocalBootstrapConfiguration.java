package com.spaflow.shared.bootstrap;

import com.spaflow.identity.application.port.out.PasswordHasherPort;
import com.spaflow.identity.application.port.out.TenantMembershipRepositoryPort;
import com.spaflow.identity.application.port.out.UserRepositoryPort;
import com.spaflow.identity.domain.model.TenantMembership;
import com.spaflow.identity.domain.model.TenantRole;
import com.spaflow.identity.domain.model.User;
import com.spaflow.identity.domain.model.UserStatus;
import com.spaflow.tenant.application.port.in.CreateTenantUseCase;
import com.spaflow.tenant.domain.model.Tenant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

@Configuration
@Profile("local & local-bootstrap & !prod & !production")
public class LocalBootstrapConfiguration {

    private static final Logger log =
            LoggerFactory.getLogger(
                    LocalBootstrapConfiguration.class
            );

    @Bean
    ApplicationRunner createInitialOwner(
            CreateTenantUseCase createTenantUseCase,
            UserRepositoryPort userRepository,
            TenantMembershipRepositoryPort membershipRepository,
            PasswordHasherPort passwordHasher,
            TransactionTemplate transactionTemplate,
            Environment environment
    ) {

        return args -> {

            boolean enabled = environment.getProperty(
                    "SPAFLOW_BOOTSTRAP_ENABLED",
                    Boolean.class,
                    false
            );

            if (!enabled) {
                return;
            }

            String tenantName = required(
                    environment,
                    "SPAFLOW_BOOTSTRAP_TENANT_NAME"
            );

            String tenantSlug = required(
                    environment,
                    "SPAFLOW_BOOTSTRAP_TENANT_SLUG"
            ).toLowerCase(Locale.ROOT);

            String tenantTimezone = required(
                    environment,
                    "SPAFLOW_BOOTSTRAP_TENANT_TIMEZONE"
            );

            String ownerName = required(
                    environment,
                    "SPAFLOW_BOOTSTRAP_OWNER_NAME"
            );

            String ownerEmail = required(
                    environment,
                    "SPAFLOW_BOOTSTRAP_OWNER_EMAIL"
            ).toLowerCase(Locale.ROOT);

            String password = environment.getProperty(
                    "SPAFLOW_BOOTSTRAP_PASSWORD"
            );

            validatePassword(password);

            UUID tenantId = transactionTemplate.execute(
                    status -> {

                        if (userRepository.existsByEmail(
                                ownerEmail
                        )) {

                            throw new IllegalStateException(
                                    "O usuário inicial já existe. "
                                            + "Bootstrap cancelado."
                            );
                        }

                        Tenant tenant =
                                createTenantUseCase.execute(
                                        tenantName,
                                        tenantSlug,
                                        tenantTimezone
                                );

                        String passwordHash =
                                passwordHasher.hash(password);

                        User initialUser = User.create(
                                ownerEmail,
                                passwordHash,
                                ownerName
                        );

                        Instant now = Instant.now();

                        // Exclusivamente para homologação local.
                        User verifiedUser = new User(
                                initialUser.id(),
                                initialUser.email(),
                                initialUser.passwordHash(),
                                initialUser.fullName(),
                                UserStatus.ACTIVE,
                                now,
                                initialUser.createdAt(),
                                now
                        );

                        User savedUser =
                                userRepository.save(
                                        verifiedUser
                                );

                        membershipRepository.save(
                                TenantMembership.create(
                                        tenant.getId(),
                                        savedUser.id(),
                                        TenantRole.TENANT_OWNER
                                )
                        );

                        return tenant.getId();
                    }
            );

            if (tenantId == null) {

                throw new IllegalStateException(
                        "Bootstrap não retornou o tenant criado."
                );
            }

            // Registrado somente após o commit.
            log.info(
                    "Bootstrap local concluído. "
                            + "tenantId={}, slug={}, role={}",
                    tenantId,
                    tenantSlug,
                    TenantRole.TENANT_OWNER
            );
        };
    }

    private static String required(
            Environment environment,
            String property
    ) {

        String value = environment.getProperty(property);

        if (value == null || value.isBlank()) {

            throw new IllegalStateException(
                    "Variável obrigatória não configurada: "
                            + property
            );
        }

        return value.trim();
    }

    private static void validatePassword(String password) {

        if (password == null
                || password.isBlank()
                || password.length() < 12) {

            throw new IllegalStateException(
                    "A senha de bootstrap deve possuir "
                            + "pelo menos 12 caracteres."
            );
        }

        if (password.getBytes(
                StandardCharsets.UTF_8
        ).length > 72) {

            throw new IllegalStateException(
                    "A senha de bootstrap deve possuir "
                            + "no máximo 72 bytes em UTF-8 "
                            + "para compatibilidade com BCrypt."
            );
        }
    }
}
