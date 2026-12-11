package com.spaflow.shared.security;

import com.spaflow.identity.application.port.out.CustomerAccountRepositoryPort;
import com.spaflow.identity.application.port.out.UserRepositoryPort;
import com.spaflow.identity.domain.model.CustomerAccount;
import com.spaflow.identity.domain.model.User;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

@Service("customerAuthorization")
public class CustomerAuthorizationService {

    private final UserRepositoryPort users;

    private final CustomerAccountRepositoryPort accounts;

    public CustomerAuthorizationService(
            UserRepositoryPort users,
            CustomerAccountRepositoryPort accounts
    ) {

        this.users = users;
        this.accounts = accounts;
    }

    @Transactional(readOnly = true)
    public boolean canAccess(Authentication authentication) {

        return resolveUserId(authentication)
                .filter(this::isEligible)
                .isPresent();
    }

    @Transactional(readOnly = true)
    public boolean isOwner(
            Authentication authentication,
            UUID userId
    ) {

        if (userId == null) {

            return false;
        }

        return resolveUserId(authentication)
                .filter(userId::equals)
                .filter(this::isEligible)
                .isPresent();
    }

    private Optional<UUID> resolveUserId(
            Authentication authentication
    ) {

        if (!(authentication instanceof
                JwtAuthenticationToken jwtAuthentication)
                || !authentication.isAuthenticated()) {

            return Optional.empty();
        }

        var jwt = jwtAuthentication.getToken();

        if (!"CUSTOMER".equals(
                jwt.getClaims().get("context")
        )) {

            return Optional.empty();
        }

        if (!"CUSTOMER".equals(
                jwt.getClaims().get("role")
        )) {

            return Optional.empty();
        }

        if (jwt.getClaims().containsKey("tenant_id")) {

            return Optional.empty();
        }

        try {

            String subject = jwt.getSubject();

            if (subject == null || subject.length() != 36) {

                return Optional.empty();
            }

            UUID userId = UUID.fromString(subject);

            if (!userId.toString().equalsIgnoreCase(subject)) {

                return Optional.empty();
            }

            return Optional.of(userId);

        } catch (IllegalArgumentException exception) {

            return Optional.empty();
        }
    }

    private boolean isEligible(UUID userId) {

        return users.findById(userId)
                .filter(User::canAuthenticate)
                .filter(user ->
                        user.emailVerifiedAt() != null
                )
                .flatMap(user ->
                        accounts.findByUserId(user.id())
                )
                .filter(CustomerAccount::canAuthenticate)
                .isPresent();
    }
}
