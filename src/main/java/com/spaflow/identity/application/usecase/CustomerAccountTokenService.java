package com.spaflow.identity.application.usecase;

import com.spaflow.identity.application.port.out.CustomerAccountNotificationPort;
import com.spaflow.identity.application.port.out.CustomerAccountRepositoryPort;
import com.spaflow.identity.application.port.out.CustomerAccountTokenRepositoryPort;
import com.spaflow.identity.application.port.out.RefreshTokenGeneratorPort;
import com.spaflow.identity.domain.model.CustomerAccount;
import com.spaflow.identity.domain.model.CustomerAccountToken;
import com.spaflow.identity.domain.model.CustomerAccountTokenPurpose;
import com.spaflow.identity.domain.model.User;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;

@Service
public class CustomerAccountTokenService {

    private final CustomerAccountRepositoryPort accounts;

    private final CustomerAccountTokenRepositoryPort tokens;

    private final RefreshTokenGeneratorPort generator;

    private final CustomerAccountNotificationPort notifications;

    private final Clock clock;

    public CustomerAccountTokenService(
            CustomerAccountRepositoryPort accounts,
            CustomerAccountTokenRepositoryPort tokens,
            RefreshTokenGeneratorPort generator,
            CustomerAccountNotificationPort notifications,
            Clock clock
    ) {

        this.accounts = accounts;
        this.tokens = tokens;
        this.generator = generator;
        this.notifications = notifications;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void issue(
            User user,
            CustomerAccountTokenPurpose purpose
    ) {

        accounts.findByUserIdForUpdate(user.id())
                .filter(CustomerAccount::canAuthenticate)
                .orElseThrow(
                        () -> new IllegalStateException(
                                "Conta indisponível."
                        )
                );

        Instant now = clock.instant();

        tokens.revokeOutstanding(
                user.id(),
                purpose,
                now
        );

        String rawToken = generator.generate();

        CustomerAccountToken token =
                CustomerAccountToken.create(
                        user.id(),
                        purpose,
                        tokenHash(rawToken, purpose),
                        credentialFingerprint(user),
                        now
                );

        tokens.save(token);

        notifications.enqueue(
                user.id(),
                user.email(),
                purpose,
                rawToken,
                token.expiresAt()
        );
    }

    public String tokenHash(
            String rawToken,
            CustomerAccountTokenPurpose purpose
    ) {

        return sha256(
                "SPAFLOW_CUSTOMER_TOKEN_V1:"
                        + purpose.name()
                        + ":"
                        + rawToken
        );
    }

    public String credentialFingerprint(User user) {

        return sha256(
                "SPAFLOW_CUSTOMER_CREDENTIAL_V1:"
                        + user.id()
                        + ":"
                        + user.email()
                        + ":"
                        + user.passwordHash()
        );
    }

    public boolean matchesCredential(
            CustomerAccountToken token,
            User user
    ) {

        return MessageDigest.isEqual(
                token.credentialFingerprint()
                        .getBytes(StandardCharsets.UTF_8),
                credentialFingerprint(user)
                        .getBytes(StandardCharsets.UTF_8)
        );
    }

    private String sha256(String value) {

        try {

            MessageDigest digest =
                    MessageDigest.getInstance("SHA-256");

            return HexFormat.of().formatHex(
                    digest.digest(
                            value.getBytes(
                                    StandardCharsets.UTF_8
                            )
                    )
            );

        } catch (NoSuchAlgorithmException exception) {

            throw new IllegalStateException(
                    "Algoritmo criptográfico indisponível.",
                    exception
            );
        }
    }
}
