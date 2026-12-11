package com.spaflow.identity.adapter.out.persistence;

import com.spaflow.identity.application.port.out.CustomerAccountNotificationPort;
import com.spaflow.identity.domain.model.CustomerAccountTokenPurpose;
import com.spaflow.notification.application.port.out.NotificationPayloadCryptoPort;
import com.spaflow.notification.domain.model.EncryptedNotificationPayload;
import com.spaflow.notification.domain.model.NotificationChannel;
import com.spaflow.notification.domain.model.NotificationMessage;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Objects;
import java.util.UUID;

@Repository
public class JdbcCustomerAccountNotificationAdapter
        implements CustomerAccountNotificationPort {

    private final JdbcTemplate jdbc;

    private final NotificationPayloadCryptoPort crypto;

    private final Clock clock;

    public JdbcCustomerAccountNotificationAdapter(
            JdbcTemplate jdbc,
            NotificationPayloadCryptoPort crypto,
            Clock clock
    ) {

        this.jdbc = jdbc;
        this.crypto = crypto;
        this.clock = clock;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void enqueue(
            UUID userId,
            String email,
            CustomerAccountTokenPurpose purpose,
            String rawToken,
            Instant expiresAt
    ) {

        Objects.requireNonNull(userId);
        Objects.requireNonNull(purpose);
        Objects.requireNonNull(expiresAt);

        if (rawToken == null
                || !rawToken.matches("[A-Za-z0-9_-]{43}")) {

            throw new IllegalArgumentException(
                    "Token de identidade inválido."
            );
        }

        Instant now = clock.instant();

        if (!expiresAt.isAfter(now)) {

            throw new IllegalArgumentException(
                    "Notificação expirada."
            );
        }

        UUID notificationId = UUID.randomUUID();

        NotificationMessage message = createMessage(
                email,
                purpose,
                rawToken
        );

        EncryptedNotificationPayload payload =
                crypto.encrypt(
                        userId,
                        notificationId,
                        message
                );

        jdbc.update(
                """
                        INSERT INTO customer_identity_outbox (
                            id,
                            user_id,
                            purpose,
                            token_hash,
                            encrypted_payload,
                            key_version,
                            status,
                            attempts,
                            created_at,
                            expires_at,
                            next_attempt_at
                        )
                        VALUES (?, ?, ?, ?, ?, ?, 'PENDING', 0, ?, ?, ?)
                        """,
                notificationId,
                userId,
                purpose.name(),
                tokenHash(rawToken, purpose),
                payload.ciphertext(),
                payload.keyVersion(),
                Timestamp.from(now),
                Timestamp.from(expiresAt),
                Timestamp.from(now)
        );
    }

    private NotificationMessage createMessage(
            String email,
            CustomerAccountTokenPurpose purpose,
            String rawToken
    ) {

        String subject = switch (purpose) {

            case EMAIL_VERIFICATION -> "SpaFlow - Confirmação de e-mail";

            case PASSWORD_RESET -> "SpaFlow - Recuperação de senha";
        };

        String action = switch (purpose) {

            case EMAIL_VERIFICATION -> "confirmar seu endereço de e-mail";

            case PASSWORD_RESET -> "redefinir sua senha";
        };

        String body = """
                Olá!
                
                Utilize o código abaixo para %s:
                
                %s
                
                Este código é de uso único e possui validade de %d minutos.
                
                Não compartilhe este código.
                
                Caso não tenha solicitado esta operação,
                ignore esta mensagem.
                
                Equipe SpaFlow
                """.formatted(
                action,
                rawToken,
                purpose.ttl().toMinutes()
        );

        return new NotificationMessage(
                NotificationChannel.EMAIL,
                email,
                subject,
                body
        );
    }

    private String tokenHash(
            String rawToken,
            CustomerAccountTokenPurpose purpose
    ) {

        try {

            String value =
                    "SPAFLOW_CUSTOMER_TOKEN_V1:"
                            + purpose.name()
                            + ":"
                            + rawToken;

            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256")
                            .digest(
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
