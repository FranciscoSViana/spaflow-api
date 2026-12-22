package com.spaflow.tenant.domain.model;

public record RegistrationApplicantData(

        Type type,

        String cnpj,

        String legalName,

        String tradeName,

        String cnaeCode

) {

    public enum Type {

        INDIVIDUAL,

        LEGAL_ENTITY
    }

    public RegistrationApplicantData {

        if (type == null) {

            throw invalid();
        }

        cnpj = optional(cnpj, 18);

        legalName = optional(legalName, 250);

        tradeName = optional(tradeName, 250);

        cnaeCode = optional(cnaeCode, 7);

        if (type == Type.INDIVIDUAL) {

            if (cnpj != null
                    || legalName != null
                    || tradeName != null
                    || cnaeCode != null) {

                throw invalid();
            }

        } else {

            if (cnpj == null || legalName == null) {

                throw invalid();
            }

            cnpj = RegistrationDocumentValidator
                    .normalizeCnpj(cnpj);

            if (cnaeCode != null
                    && !cnaeCode.matches("[0-9]{7}")) {

                throw invalid();
            }
        }
    }

    private static String optional(
            String value,
            int maximumLength
    ) {

        if (value == null || value.isBlank()) {

            return null;
        }

        String normalized = value.strip();

        if (normalized.length() > maximumLength

                || normalized.chars()
                .anyMatch(Character::isISOControl)) {

            throw invalid();
        }

        return normalized;
    }

    private static IllegalArgumentException invalid() {

        return new IllegalArgumentException(
                "Dados de identificacao do solicitante invalidos."
        );
    }

    @Override
    public String toString() {

        return "RegistrationApplicantData[REDACTED]";
    }
}
