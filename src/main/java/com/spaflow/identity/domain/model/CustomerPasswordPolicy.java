package com.spaflow.identity.domain.model;

import java.nio.charset.StandardCharsets;

public final class CustomerPasswordPolicy {

    private CustomerPasswordPolicy() {
    }

    public static void validate(String password) {

        if (password == null
                || password.isBlank()
                || password.codePointCount(
                0,
                password.length()
        ) < 12
                || password.getBytes(
                StandardCharsets.UTF_8
        ).length > 72) {

            throw new IllegalArgumentException(
                    "A senha deve possuir pelo menos 12 caracteres "
                            + "e no máximo 72 bytes em UTF-8."
            );
        }
    }
}
