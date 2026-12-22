package com.spaflow.tenant.domain.model;

import com.spaflow.shared.domain.policy.TenantTimezonePolicy;

import java.net.URI;
import java.util.Locale;
import java.util.Set;

public record TenantRegistrationData(

        String establishmentName,
        String requestedSlug,
        EstablishmentSegment segment,
        String ownerFullName,
        String ownerEmail,
        String phone,
        String commercialPhone,
        String postalCode,
        String city,
        String state,
        String addressLine,
        String addressNumber,
        String addressComplement,
        String neighborhood,
        String description,
        String websiteUrl,
        String instagramUrl,
        String timezone,
        String termsVersion,
        RegistrationApplicantData applicant

) {

    private static final Set<String> STATES = Set.of(
            "AC", "AL", "AP", "AM", "BA", "CE",
            "DF", "ES", "GO", "MA", "MT", "MS",
            "MG", "PA", "PB", "PR", "PE", "PI",
            "RJ", "RN", "RS", "RO", "RR", "SC",
            "SP", "SE", "TO"
    );

    public TenantRegistrationData(
            String establishmentName,
            String requestedSlug,
            EstablishmentSegment segment,
            String ownerFullName,
            String ownerEmail,
            String phone,
            String commercialPhone,
            String postalCode,
            String city,
            String state,
            String addressLine,
            String addressNumber,
            String addressComplement,
            String neighborhood,
            String description,
            String websiteUrl,
            String instagramUrl,
            String timezone,
            String termsVersion
    ) {

        this(
                establishmentName,
                requestedSlug,
                segment,
                ownerFullName,
                ownerEmail,
                phone,
                commercialPhone,
                postalCode,
                city,
                state,
                addressLine,
                addressNumber,
                addressComplement,
                neighborhood,
                description,
                websiteUrl,
                instagramUrl,
                timezone,
                termsVersion,
                null
        );
    }

    public TenantRegistrationData {

        establishmentName =
                required(establishmentName, 150);

        requestedSlug =
                required(requestedSlug, 100)
                        .toLowerCase(Locale.ROOT);

        if (!requestedSlug.matches(
                "[a-z0-9]++(?:-[a-z0-9]++)*+"
        )) {

            throw invalid();
        }

        if (segment == null) {

            throw invalid();
        }

        ownerFullName =
                required(ownerFullName, 150);

        ownerEmail =
                normalizeEmail(ownerEmail);

        phone =
                normalizePhone(phone);

        commercialPhone =
                optional(commercialPhone, 20);

        if (commercialPhone != null) {

            commercialPhone =
                    normalizePhone(commercialPhone);
        }

        postalCode =
                optional(postalCode, 9);

        if (postalCode != null) {

            postalCode =
                    postalCode.replace("-", "");

            if (!postalCode.matches("[0-9]{8}")) {

                throw invalid();
            }
        }

        city = required(city, 100);

        state = required(state, 2)
                .toUpperCase(Locale.ROOT);

        if (!STATES.contains(state)) {

            throw invalid();
        }

        addressLine =
                optional(addressLine, 250);

        addressNumber =
                optional(addressNumber, 30);

        addressComplement =
                optional(addressComplement, 150);

        neighborhood =
                optional(neighborhood, 100);

        description =
                optional(description, 2000);

        websiteUrl =
                validateUrl(websiteUrl, false);

        instagramUrl =
                validateUrl(instagramUrl, true);

        timezone =
                optional(timezone, 60);

        if (timezone == null) {

            timezone = "America/Sao_Paulo";
        }

        if (!TenantTimezonePolicy.isValid(timezone)) {

            throw invalid();
        }

        termsVersion =
                required(termsVersion, 40);
    }

    public static String normalizeEmail(
            String email
    ) {

        String value =
                required(email, 254)
                        .toLowerCase(Locale.ROOT);

        if (!value.matches(
                "[a-z0-9.!#$%&'*+/=?^_`{|}~-]+"
                        + "@[a-z0-9.-]+\\.[a-z]{2,63}"
        )) {

            throw invalid();
        }

        String localPart =
                value.substring(
                        0,
                        value.indexOf('@')
                );

        if (localPart.length() > 64
                || localPart.startsWith(".")
                || localPart.endsWith(".")
                || value.contains("..")) {

            throw invalid();
        }

        return value;
    }

    private static String normalizePhone(
            String phone
    ) {

        String normalized =
                required(phone, 20);

        if (!normalized.matches(
                "^[+][1-9][0-9]{7,14}$"
        )) {

            throw invalid();
        }

        return normalized;
    }

    private static String validateUrl(
            String value,
            boolean instagram
    ) {

        String normalized =
                optional(value, 2048);

        if (normalized == null) {

            return null;
        }

        try {

            URI uri =
                    URI.create(normalized);

            if (!"https".equalsIgnoreCase(
                    uri.getScheme()
            )
                    || uri.getHost() == null
                    || uri.getUserInfo() != null) {

                throw invalid();
            }

            if (instagram) {

                String host =
                        uri.getHost()
                                .toLowerCase(Locale.ROOT);

                if (!Set.of(
                        "instagram.com",
                        "www.instagram.com"
                ).contains(host)) {

                    throw invalid();
                }
            }

            return normalized;

        } catch (IllegalArgumentException exception) {

            throw invalid();
        }
    }

    private static String required(
            String value,
            int maxLength
    ) {

        String normalized =
                optional(value, maxLength);

        if (normalized == null) {

            throw invalid();
        }

        return normalized;
    }

    private static String optional(
            String value,
            int maxLength
    ) {

        if (value == null || value.isBlank()) {

            return null;
        }

        String normalized =
                value.strip();

        if (normalized.length() > maxLength
                || normalized.chars()
                .anyMatch(Character::isISOControl)) {

            throw invalid();
        }

        return normalized;
    }

    private static IllegalArgumentException invalid() {

        return new IllegalArgumentException(
                "Dados da solicitacao invalidos."
        );
    }

    @Override
    public String toString() {

        return "TenantRegistrationData[REDACTED]";
    }
}