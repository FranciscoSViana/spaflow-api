package com.spaflow.tenant.adapter.out.persistence;

import com.spaflow.tenant.application.port.out.TenantRegistrationRepositoryPort;
import com.spaflow.tenant.domain.model.EstablishmentSegment;
import com.spaflow.tenant.domain.model.RegistrationApplicantData;
import com.spaflow.tenant.domain.model.TenantRegistration;
import com.spaflow.tenant.domain.model.TenantRegistrationData;
import com.spaflow.tenant.domain.model.TenantRegistrationStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcTenantRegistrationRepository
        implements TenantRegistrationRepositoryPort {

    private final JdbcTemplate jdbc;

    public JdbcTenantRegistrationRepository(
            JdbcTemplate jdbc
    ) {

        this.jdbc = jdbc;
    }

    @Override
    public boolean insert(
            TenantRegistration registration
    ) {

        TenantRegistrationData d =
                registration.data();

        RegistrationApplicantData applicant =
                d.applicant();

        int affected = jdbc.update(
                """
                        INSERT INTO public.tenant_registration_requests
                        (
                            id,
                            idempotency_key,
                            establishment_name,
                            requested_slug,
                            segment,
                            owner_full_name,
                            owner_email,
                            phone,
                            commercial_phone,
                            postal_code,
                            city,
                            state,
                            address_line,
                            address_number,
                            address_complement,
                            neighborhood,
                            description,
                            website_url,
                            instagram_url,
                            timezone,
                            terms_version,
                            applicant_type,
                            cnpj,
                            legal_name,
                            trade_name,
                            cnae_code
                        )
                        VALUES
                        (
                            ?, ?, ?, ?, ?, ?, ?, ?,
                            ?, ?, ?, ?, ?, ?, ?, ?,
                            ?, ?, ?, ?, ?,
                            ?, ?, ?, ?, ?
                        )
                        ON CONFLICT (idempotency_key)
                        DO NOTHING
                        """,
                registration.id(),
                registration.idempotencyKey(),
                d.establishmentName(),
                d.requestedSlug(),
                d.segment().name(),
                d.ownerFullName(),
                d.ownerEmail(),
                d.phone(),
                d.commercialPhone(),
                d.postalCode(),
                d.city(),
                d.state(),
                d.addressLine(),
                d.addressNumber(),
                d.addressComplement(),
                d.neighborhood(),
                d.description(),
                d.websiteUrl(),
                d.instagramUrl(),
                d.timezone(),
                d.termsVersion(),
                applicant == null ? null : applicant.type().name(),
                applicant == null ? null : applicant.cnpj(),
                applicant == null ? null : applicant.legalName(),
                applicant == null ? null : applicant.tradeName(),
                applicant == null ? null : applicant.cnaeCode()
        );

        return affected == 1;
    }

    @Override
    public Optional<TenantRegistration> findByIdempotencyKey(
            UUID idempotencyKey
    ) {

        return jdbc.query(
                """
                        SELECT *
                        FROM public.tenant_registration_requests
                        WHERE idempotency_key = ?
                        """,
                this::map,
                idempotencyKey
        ).stream().findFirst();
    }

    @Override
    public Optional<TenantRegistration> findByIdForUpdate(
            UUID registrationId
    ) {

        return jdbc.query(
                """
                        SELECT *
                        FROM public.tenant_registration_requests
                        WHERE id = ?
                        FOR UPDATE
                        """,
                this::map,
                registrationId
        ).stream().findFirst();
    }

    @Override
    public Optional<UUID> findRegistrationIdByTokenHash(
            String tokenHash
    ) {

        return jdbc.query(
                """
                        SELECT registration_id
                        FROM public.tenant_registration_verifications
                        WHERE token_hash = ?
                        """,
                (rs, rowNum) ->
                        rs.getObject(
                                "registration_id",
                                UUID.class
                        ),
                tokenHash
        ).stream().findFirst();
    }

    @Override
    public Instant databaseNow() {

        return jdbc.queryForObject(
                "SELECT clock_timestamp()",
                (rs, rowNum) ->
                        rs.getTimestamp(1).toInstant()
        );
    }

    @Override
    public void insertVerification(
            UUID verificationId,
            UUID registrationId,
            String tokenHash,
            Instant createdAt,
            Instant expiresAt
    ) {

        jdbc.update(
                """
                        INSERT INTO public.tenant_registration_verifications
                        (
                            id,
                            registration_id,
                            token_hash,
                            created_at,
                            expires_at
                        )
                        VALUES (?, ?, ?, ?, ?)
                        """,
                verificationId,
                registrationId,
                tokenHash,
                Timestamp.from(createdAt),
                Timestamp.from(expiresAt)
        );
    }

    @Override
    public void revokeOutstandingVerifications(
            UUID registrationId
    ) {

        jdbc.update(
                """
                        UPDATE public.tenant_registration_verifications
                        SET revoked_at = clock_timestamp()
                        WHERE registration_id = ?
                          AND consumed_at IS NULL
                          AND revoked_at IS NULL
                        """,
                registrationId
        );
    }

    @Override
    public Optional<Instant> consumeVerification(
            UUID registrationId,
            String tokenHash
    ) {

        return jdbc.query(
                """
                        UPDATE public.tenant_registration_verifications
                        SET consumed_at = clock_timestamp()
                        WHERE registration_id = ?
                          AND token_hash = ?
                          AND consumed_at IS NULL
                          AND revoked_at IS NULL
                          AND expires_at > clock_timestamp()
                        RETURNING consumed_at
                        """,
                (rs, rowNum) ->
                        rs.getTimestamp(
                                "consumed_at"
                        ).toInstant(),
                registrationId,
                tokenHash
        ).stream().findFirst();
    }

    @Override
    public boolean markEmailVerified(
            UUID registrationId,
            Instant verifiedAt
    ) {

        return jdbc.update(
                """
                        UPDATE public.tenant_registration_requests
                        SET status = 'PENDING_REVIEW',
                            email_verified_at = ?
                        WHERE id = ?
                          AND status =
                              'PENDING_EMAIL_VERIFICATION'
                        """,
                Timestamp.from(verifiedAt),
                registrationId
        ) == 1;
    }

    static RegistrationApplicantData mapApplicant(
            ResultSet rs
    ) throws SQLException {

        String applicantType =
                rs.getString("applicant_type");

        if (applicantType == null) {

            return null;
        }

        return new RegistrationApplicantData(
                RegistrationApplicantData.Type.valueOf(applicantType),
                rs.getString("cnpj"),
                rs.getString("legal_name"),
                rs.getString("trade_name"),
                rs.getString("cnae_code")
        );
    }

    private TenantRegistration map(
            ResultSet rs,
            int rowNum
    ) throws SQLException {

        TenantRegistrationData data =
                new TenantRegistrationData(
                        rs.getString("establishment_name"),
                        rs.getString("requested_slug"),
                        EstablishmentSegment.valueOf(
                                rs.getString("segment")
                        ),
                        rs.getString("owner_full_name"),
                        rs.getString("owner_email"),
                        rs.getString("phone"),
                        rs.getString("commercial_phone"),
                        rs.getString("postal_code"),
                        rs.getString("city"),
                        rs.getString("state"),
                        rs.getString("address_line"),
                        rs.getString("address_number"),
                        rs.getString("address_complement"),
                        rs.getString("neighborhood"),
                        rs.getString("description"),
                        rs.getString("website_url"),
                        rs.getString("instagram_url"),
                        rs.getString("timezone"),
                        rs.getString("terms_version"),
                        mapApplicant(rs)
                );

        return new TenantRegistration(
                rs.getObject("id", UUID.class),
                rs.getObject(
                        "idempotency_key",
                        UUID.class
                ),
                data,
                TenantRegistrationStatus.valueOf(
                        rs.getString("status")
                )
        );
    }
}
