package com.spaflow.identity.application.port.out;

import com.spaflow.identity.domain.model.CustomerAccountToken;
import com.spaflow.identity.domain.model.CustomerAccountTokenPurpose;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface CustomerAccountTokenRepositoryPort {

    void save(CustomerAccountToken token);

    Optional<CustomerAccountToken> findByTokenHash(
            String tokenHash
    );

    Optional<CustomerAccountToken> findByTokenHashForUpdate(
            String tokenHash
    );

    void revokeOutstanding(
            UUID userId,
            CustomerAccountTokenPurpose purpose,
            Instant now
    );

    boolean consume(
            UUID tokenId,
            Instant now
    );
}
