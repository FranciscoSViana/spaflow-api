package com.spaflow.identity.application.usecase;

import com.spaflow.identity.application.exception.InvalidCredentialsException;
import com.spaflow.identity.application.port.in.CustomerLoginUseCase;
import com.spaflow.identity.application.port.in.ScopedAuthenticatedIdentity;
import com.spaflow.identity.application.port.out.CustomerAccountRepositoryPort;
import com.spaflow.identity.domain.model.CustomerAccount;
import com.spaflow.identity.domain.model.User;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CustomerLoginApplicationService
        implements CustomerLoginUseCase {

    private final GlobalCredentialAuthenticationService credentials;

    private final CustomerAccountRepositoryPort customerAccounts;

    public CustomerLoginApplicationService(
            GlobalCredentialAuthenticationService credentials,
            CustomerAccountRepositoryPort customerAccounts
    ) {

        this.credentials = credentials;
        this.customerAccounts = customerAccounts;
    }

    @Override
    @Transactional
    public ScopedAuthenticatedIdentity login(
            String email,
            String password
    ) {

        // Validação preliminar antes de bloquear a conta.

        User preliminaryUser = credentials.authenticate(
                email,
                password
        );

        // Mesmo bloqueio utilizado pela recuperação de senha.

        customerAccounts.findByUserIdForUpdate(
                        preliminaryUser.id()
                )
                .filter(CustomerAccount::canAuthenticate)
                .orElseThrow(
                        InvalidCredentialsException::new
                );

        // Revalidar as credenciais após adquirir o bloqueio.
        // Uma alteração de senha pode ter ocorrido durante a espera.

        User currentUser = credentials.authenticate(
                email,
                password
        );

        if (!preliminaryUser.id().equals(currentUser.id())) {

            throw new InvalidCredentialsException();
        }

        return ScopedAuthenticatedIdentity.customer(
                currentUser.id(),
                currentUser.email(),
                currentUser.fullName()
        );
    }
}
