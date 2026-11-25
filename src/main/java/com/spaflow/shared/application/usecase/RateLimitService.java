package com.spaflow.shared.application.usecase;

import com.spaflow.shared.application.exception.RateLimitExceededException;
import com.spaflow.shared.application.exception.RateLimitUnavailableException;
import com.spaflow.shared.application.port.out.RateLimitRepositoryPort;
import com.spaflow.shared.config.RateLimitProperties;
import com.spaflow.shared.domain.ratelimit.RateLimitDecision;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionException;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Base64;
import java.util.HexFormat;

@Service
public class RateLimitService {

    private static final Logger log =
            LoggerFactory.getLogger(RateLimitService.class);

    private final RateLimitRepositoryPort repository;
    private final RateLimitProperties properties;
    private final SecretKeySpec secretKey;

    public RateLimitService(
            RateLimitRepositoryPort repository,
            RateLimitProperties properties
    ) {

        this.repository = repository;
        this.properties = properties;

        byte[] secret;

        try {

            secret = Base64.getDecoder().decode(
                    properties.hmacSecretBase64()
            );

        } catch (IllegalArgumentException
                 | NullPointerException exception) {

            throw new IllegalStateException(
                    "Chave HMAC de rate limiting inválida."
            );
        }

        if (secret.length < 32) {

            throw new IllegalStateException(
                    "Chave HMAC deve possuir pelo menos 256 bits."
            );
        }

        this.secretKey = new SecretKeySpec(
                secret,
                "HmacSHA256"
        );
    }

    public void enforce(
            String policyName,
            String subject
    ) {

        var policy = properties.policy(policyName);

        String subjectHash = hashSubject(
                policyName,
                subject
        );

        RateLimitDecision decision;

        try {

            decision = repository.consume(
                    policy,
                    subjectHash
            );

        } catch (DataAccessException
                 | TransactionException exception) {

            log.error(
                    "Rate limiting indisponível. exceptionType={}",
                    exception.getClass().getSimpleName()
            );

            throw new RateLimitUnavailableException();
        }

        if (!decision.allowed()) {

            throw new RateLimitExceededException(
                    decision.retryAfter()
            );
        }
    }

    private String hashSubject(
            String policy,
            String subject
    ) {

        if (subject == null
                || subject.isBlank()
                || subject.length() > 1024) {

            throw new IllegalArgumentException(
                    "Identificador de rate limiting inválido."
            );
        }

        String payload =
                "SPAFLOW_RATE_LIMIT_V1:"
                        + policy
                        + ":"
                        + subject;

        try {

            Mac mac = Mac.getInstance("HmacSHA256");

            mac.init(secretKey);

            return HexFormat.of().formatHex(
                    mac.doFinal(
                            payload.getBytes(
                                    StandardCharsets.UTF_8
                            )
                    )
            );

        } catch (GeneralSecurityException exception) {

            throw new IllegalStateException(
                    "Falha na proteção do identificador."
            );
        }
    }
}
