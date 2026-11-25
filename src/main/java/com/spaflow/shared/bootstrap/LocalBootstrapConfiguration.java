package com.spaflow.shared.bootstrap;

import com.spaflow.identity.application.port.out.PasswordHasherPort;
import com.spaflow.identity.application.port.out.TenantMembershipRepositoryPort;
import com.spaflow.identity.application.port.out.UserRepositoryPort;
import com.spaflow.identity.domain.model.TenantMembership;
import com.spaflow.identity.domain.model.TenantRole;
import com.spaflow.identity.domain.model.User;
import com.spaflow.identity.domain.model.UserStatus;
import com.spaflow.tenant.application.port.out.TenantRepositoryPort;
import com.spaflow.tenant.domain.model.Tenant;

import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;

@Configuration
@Profile("local-bootstrap")
public class LocalBootstrapConfiguration {

    private static final String TENANT_NAME = "Spa do Dev";
    private static final String TENANT_SLUG = "spa-do-dev";
    private static final String TENANT_TIMEZONE = "America/Sao_Paulo";

    private static final String OWNER_NAME = "Francisco Viana";
    private static final String OWNER_EMAIL = "francisco@spaflow.test";

    @Bean
    ApplicationRunner createInitialOwner(
            TenantRepositoryPort tenantRepository,
            UserRepositoryPort userRepository,
            TenantMembershipRepositoryPort membershipRepository,
            PasswordHasherPort passwordHasher,
            TransactionTemplate transactionTemplate
    ) {
        return args -> {

            String enabled = System.getenv(
                    "SPAFLOW_BOOTSTRAP_ENABLED"
            );

            if (!"true".equalsIgnoreCase(enabled)) {
                return;
            }

            String password = System.getenv(
                    "SPAFLOW_BOOTSTRAP_PASSWORD"
            );

            if (password == null || password.length() < 12) {
                throw new IllegalStateException(
                        "Defina SPAFLOW_BOOTSTRAP_PASSWORD "
                                + "com pelo menos 12 caracteres."
                );
            }

            if (password.length() > 72) {
                throw new IllegalStateException(
                        "A senha de bootstrap deve ter no máximo "
                                + "72 caracteres para manter compatibilidade "
                                + "com BCrypt."
                );
            }

            transactionTemplate.executeWithoutResult(status -> {

                if (tenantRepository.existsBySlug(TENANT_SLUG)) {
                    throw new IllegalStateException(
                            "O tenant spa-do-dev já existe. "
                                    + "Bootstrap cancelado para evitar duplicação."
                    );
                }

                if (userRepository.existsByEmail(OWNER_EMAIL)) {
                    throw new IllegalStateException(
                            "O usuário inicial já existe. "
                                    + "Bootstrap cancelado."
                    );
                }

                Tenant tenant = tenantRepository.save(
                        Tenant.create(
                                TENANT_NAME,
                                TENANT_SLUG,
                                TENANT_TIMEZONE
                        )
                );

                String passwordHash = passwordHasher.hash(password);

                User initialUser = User.create(
                        OWNER_EMAIL,
                        passwordHash,
                        OWNER_NAME
                );

                Instant now = Instant.now();

                // Somente neste bootstrap administrativo local
                // consideramos o e-mail previamente verificado.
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

                User savedUser = userRepository.save(verifiedUser);

                membershipRepository.save(
                        TenantMembership.create(
                                tenant.getId(),
                                savedUser.id(),
                                TenantRole.TENANT_OWNER
                        )
                );

                System.out.println();
                System.out.println("====================================");
                System.out.println("SpaFlow - Bootstrap concluído");
                System.out.println("====================================");
                System.out.println("Tenant: " + tenant.getName());
                System.out.println("Tenant ID: " + tenant.getId());
                System.out.println("Usuário: " + savedUser.fullName());
                System.out.println("E-mail: " + savedUser.email());
                System.out.println("Perfil: TENANT_OWNER");
                System.out.println("====================================");
                System.out.println();
            });
        };
    }
}