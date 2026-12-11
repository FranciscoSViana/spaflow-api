package com.spaflow.identity.application.port.out;

import com.spaflow.identity.domain.model.CustomerAccount;

import java.util.Optional;
import java.util.UUID;

public interface CustomerAccountRepositoryPort {

    void save(CustomerAccount account);

    Optional<CustomerAccount> findByUserId(
            UUID userId
    );

    Optional<CustomerAccount> findByUserIdForUpdate(
            UUID userId
    );
}
