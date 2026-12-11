package com.spaflow.customer.application.usecase;

import com.spaflow.customer.application.exception.InvalidCustomerLinkAuthorizationException;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

@Component
public class CustomerLinkTokenHasher {

    private static final String DOMAIN =
            "SPAFLOW_CUSTOMER_LINK_V1:";

    public String hash(String rawToken) {

        if (rawToken == null
                || !rawToken.matches("[A-Za-z0-9_-]{43}")) {

            throw new InvalidCustomerLinkAuthorizationException();
        }

        try {

            MessageDigest digest =
                    MessageDigest.getInstance("SHA-256");

            return HexFormat.of().formatHex(
                    digest.digest(
                            (DOMAIN + rawToken)
                                    .getBytes(StandardCharsets.UTF_8)
                    )
            );

        } catch (NoSuchAlgorithmException ex) {

            throw new IllegalStateException(
                    "Algoritmo de hash indisponível.",
                    ex
            );
        }
    }
}
