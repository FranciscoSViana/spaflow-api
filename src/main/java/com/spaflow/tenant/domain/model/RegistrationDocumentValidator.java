package com.spaflow.tenant.domain.model;

import java.util.Locale;
import java.util.regex.Pattern;

public final class RegistrationDocumentValidator {

    private static final Pattern CEP_PATTERN =
            Pattern.compile("[0-9]{5}-?[0-9]{3}");

    private static final Pattern CPF_PATTERN =
            Pattern.compile(
                    "[0-9]{11}|[0-9]{3}\\.[0-9]{3}\\.[0-9]{3}-[0-9]{2}"
            );

    private static final Pattern CNPJ_PATTERN =
            Pattern.compile(
                    "[A-Za-z0-9]{12}[0-9]{2}"
                            + "|[A-Za-z0-9]{2}\\."
                            + "[A-Za-z0-9]{3}\\."
                            + "[A-Za-z0-9]{3}/"
                            + "[A-Za-z0-9]{4}-[0-9]{2}"
            );

    private RegistrationDocumentValidator() {
    }

    public static String normalizeCep(String input) {

        String value = required(input, 9);

        if (!CEP_PATTERN.matcher(value).matches()) {
            throw invalid();
        }

        return value.replace("-", "");
    }

    public static String normalizeCpf(String input) {

        String value = required(input, 14);

        if (!CPF_PATTERN.matcher(value).matches()) {
            throw invalid();
        }

        String cpf = value
                .replace(".", "")
                .replace("-", "");

        if (allCharactersEqual(cpf)) {
            throw invalid();
        }

        int firstDigit = calculateCpfDigit(cpf, 9);
        int secondDigit = calculateCpfDigit(cpf, 10);

        if (cpf.charAt(9) - '0' != firstDigit
                || cpf.charAt(10) - '0' != secondDigit) {

            throw invalid();
        }

        return cpf;
    }

    public static String normalizeCnpj(String input) {

        String value = required(input, 18);

        if (!CNPJ_PATTERN.matcher(value).matches()) {
            throw invalid();
        }

        String cnpj = value
                .replace(".", "")
                .replace("/", "")
                .replace("-", "")
                .toUpperCase(Locale.ROOT);

        if (allCharactersEqual(cnpj)) {
            throw invalid();
        }

        int firstDigit = calculateCnpjDigit(cnpj, 12);
        int secondDigit = calculateCnpjDigit(cnpj, 13);

        if (cnpj.charAt(12) - '0' != firstDigit
                || cnpj.charAt(13) - '0' != secondDigit) {

            throw invalid();
        }

        return cnpj;
    }

    private static int calculateCpfDigit(
            String value,
            int length
    ) {

        int sum = 0;

        for (int index = 0; index < length; index++) {

            int digit = value.charAt(index) - '0';

            int weight = length + 1 - index;

            sum += digit * weight;
        }

        return modulusEleven(sum);
    }

    private static int calculateCnpjDigit(
            String value,
            int length
    ) {

        int sum = 0;
        int weight = 2;

        for (int index = length - 1; index >= 0; index--) {

            int digit = value.charAt(index) - '0';

            sum += digit * weight;

            weight = weight == 9 ? 2 : weight + 1;
        }

        return modulusEleven(sum);
    }

    private static int modulusEleven(int sum) {

        int remainder = sum % 11;

        return remainder < 2 ? 0 : 11 - remainder;
    }

    private static boolean allCharactersEqual(String value) {

        return value.chars()
                .allMatch(character -> character == value.charAt(0));
    }

    private static String required(
            String input,
            int maximumLength
    ) {

        if (input == null
                || input.length() > maximumLength) {

            throw invalid();
        }

        String value = input.trim();

        if (value.isEmpty()) {
            throw invalid();
        }

        return value;
    }

    private static IllegalArgumentException invalid() {

        return new IllegalArgumentException(
                "Documento ou código postal inválido."
        );
    }
}
