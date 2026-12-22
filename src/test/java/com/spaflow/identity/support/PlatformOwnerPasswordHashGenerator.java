package com.spaflow.identity.support;

import com.spaflow.identity.adapter.out.security.Argon2PasswordHasherAdapter;

import javax.swing.JOptionPane;
import javax.swing.JPasswordField;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

public final class PlatformOwnerPasswordHashGenerator {

    private PlatformOwnerPasswordHashGenerator() {
    }

    public static void main(String[] args) {

        JPasswordField passwordField = new JPasswordField(30);

        int result = JOptionPane.showConfirmDialog(
                null,
                passwordField,
                "Senha do proprietário do SpaFlow",
                JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE
        );

        if (result != JOptionPane.OK_OPTION) {
            passwordField.setText("");
            return;
        }

        char[] password = passwordField.getPassword();

        passwordField.setText("");

        try {

            String rawPassword = new String(password);

            int characters = rawPassword.codePointCount(
                    0,
                    rawPassword.length()
            );

            int bytes = rawPassword.getBytes(
                    StandardCharsets.UTF_8
            ).length;

            if (rawPassword.isBlank()
                    || characters < 12
                    || bytes > 72) {

                throw new IllegalArgumentException(
                        "Utilize pelo menos 16 caracteres "
                                + "e no máximo 72 bytes UTF-8."
                );
            }

            Argon2PasswordHasherAdapter passwordHasher =
                    new Argon2PasswordHasherAdapter();

            String passwordHash =
                    passwordHasher.hash(rawPassword);

            if (!passwordHasher.matches(
                    rawPassword,
                    passwordHash
            )) {

                throw new IllegalStateException(
                        "Falha na validação do hash."
                );
            }

            System.out.println(
                    "HASH GERADO E VALIDADO:"
            );

            System.out.println(passwordHash);

        } finally {

            Arrays.fill(password, '\0');
        }
    }
}
