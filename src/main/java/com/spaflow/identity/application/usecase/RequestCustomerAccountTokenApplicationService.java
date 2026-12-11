package com.spaflow.identity.application.usecase;

import com.spaflow.identity.application.port.in.RequestCustomerAccountTokenUseCase;
import com.spaflow.identity.application.port.out.CustomerAccountRepositoryPort;
import com.spaflow.identity.application.port.out.UserRepositoryPort;
import com.spaflow.identity.domain.model.CustomerAccount;
import com.spaflow.identity.domain.model.CustomerAccountTokenPurpose;
import com.spaflow.identity.domain.model.User;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;

@Service
public class RequestCustomerAccountTokenApplicationService
        implements RequestCustomerAccountTokenUseCase {

    private final UserRepositoryPort users;

    private final CustomerAccountRepositoryPort accounts;

    private final CustomerAccountTokenService tokenService;

    public RequestCustomerAccountTokenApplicationService(
            UserRepositoryPort users,
            CustomerAccountRepositoryPort accounts,
            CustomerAccountTokenService tokenService
    ) {

        this.users = users;
        this.accounts = accounts;
        this.tokenService = tokenService;
    }

    @Override
    @Transactional
    public void resendVerification(String email) {

        request(
                email,
                CustomerAccountTokenPurpose.EMAIL_VERIFICATION
        );
    }

    @Override
    @Transactional
    public void requestPasswordReset(String email) {

        request(
                email,
                CustomerAccountTokenPurpose.PASSWORD_RESET
        );
    }

    private void request(
            String email,
            CustomerAccountTokenPurpose purpose
    ) {

        if (email == null
                || email.isBlank()
                || email.length() > 254) {

            return;
        }

        String normalized =
                email.trim().toLowerCase(Locale.ROOT);

        users.findByEmail(normalized)
                .filter(User::canAuthenticate)
                .ifPresent(user -> {

                    boolean activeAccount =
                            accounts.findByUserIdForUpdate(user.id())
                                    .filter(
                                            CustomerAccount::canAuthenticate
                                    )
                                    .isPresent();

                    if (!activeAccount) {
                        return;
                    }

                    users.findById(user.id())
                            .filter(User::canAuthenticate)
                            .filter(current -> isEligible(
                                    current,
                                    purpose
                            ))
                            .ifPresent(current ->
                                    tokenService.issue(
                                            current,
                                            purpose
                                    )
                            );
                });
    }

    private boolean isEligible(
            User user,
            CustomerAccountTokenPurpose purpose
    ) {

        return switch (purpose) {

            case EMAIL_VERIFICATION -> user.emailVerifiedAt() == null;

            case PASSWORD_RESET -> user.emailVerifiedAt() != null;
        };
    }
}
