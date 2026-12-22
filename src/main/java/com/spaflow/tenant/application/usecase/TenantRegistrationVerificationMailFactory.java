package com.spaflow.tenant.application.usecase;

import com.spaflow.notification.domain.model.NotificationChannel;
import com.spaflow.notification.domain.model.NotificationMessage;
import com.spaflow.shared.config.HttpSecurityPolicy;
import com.spaflow.tenant.domain.model.TenantRegistration;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class TenantRegistrationVerificationMailFactory {

    private final Environment environment;

    private final HttpSecurityPolicy securityPolicy;

    public TenantRegistrationVerificationMailFactory(
            Environment environment
    ) {

        this.environment = environment;

        this.securityPolicy =
                new HttpSecurityPolicy(environment);
    }

    public NotificationMessage create(
            TenantRegistration registration,
            String rawToken
    ) {

        String publicOrigin =
                resolvePublicOrigin();

        String confirmationUrl =
                publicOrigin
                        + "/cadastro/confirmacao"
                        + "#token="
                        + rawToken;

        String subject =
                "SpaFlow - Confirme seu cadastro";

        String body = """
                Ola!
                
                Recebemos uma solicitacao de cadastro
                para o estabelecimento %s.
                
                Para confirmar seu e-mail, acesse:
                
                %s
                
                Caso necessario, utilize o codigo:
                
                %s
                
                A verificacao possui validade de uma hora.
                
                A confirmacao do e-mail nao representa
                a aprovacao do estabelecimento.
                
                Nossa equipe analisara sua solicitacao
                antes de liberar o acesso ao SpaFlow.
                
                Caso nao tenha solicitado esse cadastro,
                ignore esta mensagem.
                
                Equipe SpaFlow
                """.formatted(
                registration.data().establishmentName(),
                confirmationUrl,
                rawToken
        );

        return new NotificationMessage(
                NotificationChannel.EMAIL,
                registration.data().ownerEmail(),
                subject,
                body
        );
    }

    private String resolvePublicOrigin() {

        List<String> allowedOrigins =
                securityPolicy.allowedOrigins();

        String configuredOrigin =
                environment.getProperty(
                        "spaflow.tenant.registration.public-base-url"
                );

        if (configuredOrigin != null
                && !configuredOrigin.isBlank()) {

            if (!allowedOrigins.contains(
                    configuredOrigin
            )) {

                throw new IllegalStateException(
                        "Origem publica do cadastro invalida."
                );
            }

            return configuredOrigin;
        }

        if (allowedOrigins.size() != 1) {

            throw new IllegalStateException(
                    "Defina uma origem publica "
                            + "para o cadastro."
            );
        }

        return allowedOrigins.getFirst();
    }
}
