package com.spaflow.identity.adapter.out.security;

import com.spaflow.identity.application.port.out.PasswordHasherPort;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.stereotype.Component;

@Component
public class Argon2PasswordHasherAdapter implements PasswordHasherPort {

    private final Argon2PasswordEncoder encoder;

    public Argon2PasswordHasherAdapter() {
        this.encoder = new Argon2PasswordEncoder(
                16,
                32,
                1,
                65536,
                3
        );
    }

    @Override
    public String hash(String rawPassword) {
        if (rawPassword == null || rawPassword.isBlank()) {
            throw new IllegalArgumentException(
                    "Senha obrigatória."
            );
        }

        return encoder.encode(rawPassword);
    }

    @Override
    public boolean matches(
            String rawPassword,
            String encodedPassword
    ) {
        if (rawPassword == null
                || encodedPassword == null
                || encodedPassword.isBlank()) {
            return false;
        }

        return encoder.matches(
                rawPassword,
                encodedPassword
        );
    }
}
