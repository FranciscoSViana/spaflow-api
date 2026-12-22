package com.spaflow.tenant.adapter.in.web.dto;

import com.spaflow.tenant.domain.model.EstablishmentSegment;
import com.spaflow.tenant.domain.model.TenantRegistrationData;
import com.spaflow.tenant.domain.model.RegistrationApplicantData;
import jakarta.validation.constraints.*;

public record TenantRegistrationRequest(

        @NotBlank
        @Size(max = 150)
        String establishmentName,

        @NotBlank
        @Size(max = 100)
        String requestedSlug,

        @NotNull
        EstablishmentSegment segment,

        @NotBlank
        @Size(max = 150)
        String ownerFullName,

        @NotBlank
        @Email
        @Size(max = 254)
        String ownerEmail,

        @NotBlank
        @Size(max = 20)
        String phone,

        @Size(max = 20)
        String commercialPhone,

        @Size(max = 9)
        String postalCode,

        @NotBlank
        @Size(max = 100)
        String city,

        @NotBlank
        @Size(min = 2, max = 2)
        String state,

        @Size(max = 250)
        String addressLine,

        @Size(max = 30)
        String addressNumber,

        @Size(max = 150)
        String addressComplement,

        @Size(max = 100)
        String neighborhood,

        @Size(max = 2000)
        String description,

        @Size(max = 2048)
        String websiteUrl,

        @Size(max = 2048)
        String instagramUrl,

        @Size(max = 60)
        String timezone,

        @NotBlank
        @Size(max = 40)
        String termsVersion,

        @AssertTrue
        boolean termsAccepted,

        RegistrationApplicantData applicant

) {

    public TenantRegistrationRequest(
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
            boolean termsAccepted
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
                termsAccepted,
                null
        );
    }

    public TenantRegistrationData toData() {

        return new TenantRegistrationData(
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
                applicant
        );
    }

    @Override
    public String toString() {

        return "TenantRegistrationRequest[REDACTED]";
    }
}
