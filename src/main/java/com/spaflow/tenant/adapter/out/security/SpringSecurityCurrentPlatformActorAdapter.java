package com.spaflow.tenant.adapter.out.security;

import com.spaflow.tenant.application.usecase.CurrentPlatformActorPort;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
public class SpringSecurityCurrentPlatformActorAdapter
        implements CurrentPlatformActorPort {

    @Override
    public UUID requireUserId() {

        Authentication authentication =
                SecurityContextHolder.getContext()
                        .getAuthentication();

        if (authentication == null
                || !authentication.isAuthenticated()
                || authentication instanceof AnonymousAuthenticationToken) {

            throw new IllegalStateException(
                    "Não existe usuário autenticado."
            );
        }

        try {
            return UUID.fromString(authentication.getName());
        } catch (IllegalArgumentException exception) {
            throw new IllegalStateException(
                    "O identificador do usuário autenticado é inválido.",
                    exception
            );
        }
    }
}
