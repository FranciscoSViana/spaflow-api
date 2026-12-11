package com.spaflow.identity.application.usecase;

import com.spaflow.identity.application.port.in.ScopedAuthenticatedIdentity;
import com.spaflow.identity.application.port.out.CustomerAccountRepositoryPort;
import com.spaflow.identity.application.port.out.UserRepositoryPort;
import com.spaflow.identity.domain.model.AuthenticationContext;
import com.spaflow.identity.domain.model.CustomerAccount;
import com.spaflow.identity.domain.model.RefreshSessionFamily;
import com.spaflow.identity.domain.model.User;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

@Service
public class CustomerSessionIdentityResolver {

    private final UserRepositoryPort users;

    private final CustomerAccountRepositoryPort customerAccounts;

    public CustomerSessionIdentityResolver(
            UserRepositoryPort users,
            CustomerAccountRepositoryPort customerAccounts
    ) {

        this.users = users;
        this.customerAccounts = customerAccounts;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public boolean lockAccount(UUID userId) {

        if (userId == null) {

            return false;
        }

        return customerAccounts.findByUserIdForUpdate(userId)
                .isPresent();
    }

    public Optional<ScopedAuthenticatedIdentity> resolve(
            RefreshSessionFamily family
    ) {

        if (family == null
                || !family.isActive()
                || family.tenantId() != null
                || !family.belongsToContext(
                AuthenticationContext.CUSTOMER
        )) {

            return Optional.empty();
        }

        return users.findById(family.userId())
                .filter(User::canAuthenticate)
                .filter(user ->
                        user.emailVerifiedAt() != null
                )
                .flatMap(user ->
                        customerAccounts.findByUserId(user.id())
                                .filter(
                                        CustomerAccount::canAuthenticate
                                )
                                .map(account ->
                                        ScopedAuthenticatedIdentity.customer(
                                                user.id(),
                                                user.email(),
                                                user.fullName()
                                        )
                                )
                );
    }
}
