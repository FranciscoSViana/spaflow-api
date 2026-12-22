package com.spaflow.tenant.adapter.out.persistence;

import com.spaflow.notification.domain.model.EncryptedNotificationPayload;
import com.spaflow.tenant.application.port.in.TenantRegistrationManagementUseCase.Registration;
import com.spaflow.tenant.application.port.out.TenantRegistrationManagementRepositoryPort;
import com.spaflow.tenant.domain.model.TenantRegistrationStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class JdbcTenantRegistrationManagementRepository
        implements TenantRegistrationManagementRepositoryPort {

    private static final String SELECT = """
            SELECT r.*,
                   i.delivery_status AS invitation_delivery_status,
                   i.expires_at AS invitation_expires_at,
                   i.activated_at AS owner_activated_at
            FROM public.tenant_registration_requests r
            LEFT JOIN public.tenant_owner_invitations i
                ON i.registration_id = r.id
            """;

    private final JdbcTemplate jdbc;

    public JdbcTenantRegistrationManagementRepository(
            JdbcTemplate jdbc
    ) {
        this.jdbc = jdbc;
    }

    private static Instant instant(ResultSet rs, String column)
            throws SQLException {

        Timestamp value = rs.getTimestamp(column);

        return value == null ? null : value.toInstant();
    }

    private static final RowMapper<Registration> MAPPER =
            (rs, row) -> new Registration(
                    rs.getObject("id", UUID.class),
                    rs.getString("establishment_name"),
                    rs.getString("requested_slug"),
                    rs.getString("segment"),
                    rs.getString("owner_full_name"),
                    rs.getString("owner_email"),
                    rs.getString("phone"),
                    rs.getString("commercial_phone"),
                    rs.getString("city"),
                    rs.getString("state"),
                    rs.getString("description"),
                    rs.getString("website_url"),
                    rs.getString("instagram_url"),
                    rs.getString("timezone"),
                    TenantRegistrationStatus.valueOf(
                            rs.getString("status")
                    ),
                    instant(rs, "created_at"),
                    instant(rs, "email_verified_at"),
                    rs.getObject("reviewed_by_user_id", UUID.class),
                    instant(rs, "reviewed_at"),
                    rs.getString("rejection_reason"),
                    rs.getObject("approved_tenant_id", UUID.class),
                    rs.getString("invitation_delivery_status"),
                    instant(rs, "invitation_expires_at"),
                    instant(rs, "owner_activated_at"),
                    rs.getString("postal_code"),
                    rs.getString("address_line"),
                    rs.getString("address_number"),
                    rs.getString("address_complement"),
                    rs.getString("neighborhood"),
                    JdbcTenantRegistrationRepository.mapApplicant(rs)
            );

    @Override
    public List<Registration> list(
            TenantRegistrationStatus status,
            long offset,
            int size
    ) {

        if (status == null) {
            return jdbc.query(
                    SELECT + """
                            ORDER BY r.created_at DESC, r.id
                            LIMIT ? OFFSET ?
                            """,
                    MAPPER,
                    size,
                    offset
            );
        }

        return jdbc.query(
                SELECT + """
                        WHERE r.status = ?
                        ORDER BY r.created_at DESC, r.id
                        LIMIT ? OFFSET ?
                        """,
                MAPPER,
                status.name(),
                size,
                offset
        );
    }

    @Override
    public long count(TenantRegistrationStatus status) {

        Long result;

        if (status == null) {
            result = jdbc.queryForObject(
                    """
                            SELECT COUNT(*)
                            FROM public.tenant_registration_requests
                            """,
                    Long.class
            );
        } else {
            result = jdbc.queryForObject(
                    """
                            SELECT COUNT(*)
                            FROM public.tenant_registration_requests
                            WHERE status = ?
                            """,
                    Long.class,
                    status.name()
            );
        }

        return result == null ? 0 : result;
    }

    @Override
    public Optional<Registration> find(
            UUID registrationId,
            boolean forUpdate
    ) {

        String sql = SELECT + " WHERE r.id = ?";

        if (forUpdate) {
            sql += " FOR UPDATE OF r";
        }

        return jdbc.query(
                sql,
                MAPPER,
                registrationId
        ).stream().findFirst();
    }

    @Override
    public void approve(
            UUID registrationId,
            UUID reviewerId,
            UUID tenantId
    ) {

        requireOne(jdbc.update(
                """
                        UPDATE public.tenant_registration_requests
                        SET status = 'APPROVED',
                            reviewed_by_user_id = ?,
                            reviewed_at = clock_timestamp(),
                            approved_tenant_id = ?,
                            updated_at = clock_timestamp()
                        WHERE id = ?
                          AND status = 'PENDING_REVIEW'
                        """,
                reviewerId,
                tenantId,
                registrationId
        ));
    }

    @Override
    public void reject(
            UUID registrationId,
            UUID reviewerId,
            String reason
    ) {

        requireOne(jdbc.update(
                """
                        UPDATE public.tenant_registration_requests
                        SET status = 'REJECTED',
                            reviewed_by_user_id = ?,
                            reviewed_at = clock_timestamp(),
                            rejection_reason = ?,
                            updated_at = clock_timestamp()
                        WHERE id = ?
                          AND status = 'PENDING_REVIEW'
                        """,
                reviewerId,
                reason,
                registrationId
        ));
    }

    @Override
    public boolean issueInvitation(
            UUID registrationId,
            String tokenHash,
            UUID messageId,
            EncryptedNotificationPayload payload
    ) {

        return jdbc.update(
                """
                        INSERT INTO public.tenant_owner_invitations (
                            registration_id,
                            token_hash,
                            issued_at,
                            expires_at,
                            message_id,
                            encrypted_payload,
                            key_version,
                            delivery_status,
                            next_attempt_at
                        )
                        VALUES (
                            ?, ?, clock_timestamp(),
                            clock_timestamp() + interval '24 hours',
                            ?, ?, ?, 'PENDING', clock_timestamp()
                        )
                        ON CONFLICT (registration_id)
                        DO UPDATE SET
                            token_hash = EXCLUDED.token_hash,
                            issued_at = EXCLUDED.issued_at,
                            expires_at = EXCLUDED.expires_at,
                            message_id = EXCLUDED.message_id,
                            encrypted_payload = EXCLUDED.encrypted_payload,
                            key_version = EXCLUDED.key_version,
                            delivery_status = 'PENDING',
                            attempts = 0,
                            next_attempt_at = clock_timestamp(),
                            lease_id = NULL,
                            lease_until = NULL
                        WHERE tenant_owner_invitations.activated_at IS NULL
                          AND tenant_owner_invitations.issued_at
                              <= clock_timestamp() - interval '60 seconds'
                        """,
                registrationId,
                tokenHash,
                messageId,
                payload.ciphertext(),
                payload.keyVersion()
        ) == 1;
    }

    @Override
    public boolean lockValidInvitation(
            UUID registrationId,
            String tokenHash
    ) {

        return !jdbc.query(
                """
                        SELECT registration_id
                        FROM public.tenant_owner_invitations
                        WHERE registration_id = ?
                          AND token_hash = ?
                          AND activated_at IS NULL
                          AND expires_at > clock_timestamp()
                        FOR UPDATE
                        """,
                (rs, row) -> rs.getObject(1, UUID.class),
                registrationId,
                tokenHash
        ).isEmpty();
    }

    @Override
    public boolean lockActiveTenant(UUID tenantId) {

        return !jdbc.query(
                """
                        SELECT id
                        FROM public.tenants
                        WHERE id = ?
                          AND status = 'ACTIVE'
                        FOR UPDATE
                        """,
                (rs, row) -> rs.getObject(1, UUID.class),
                tenantId
        ).isEmpty();
    }

    @Override
    public Optional<ExistingUser> lockUser(String email) {

        return jdbc.query(
                """
                        SELECT id, password_hash, status, email_verified_at
                        FROM public.users
                        WHERE lower(email) = ?
                        FOR UPDATE
                        """,
                (rs, row) -> new ExistingUser(
                        rs.getObject("id", UUID.class),
                        rs.getString("password_hash"),
                        rs.getString("status"),
                        instant(rs, "email_verified_at")
                ),
                email
        ).stream().findFirst();
    }

    @Override
    public UUID createUser(
            String email,
            String fullName,
            String passwordHash
    ) {

        UUID id = UUID.randomUUID();

        int inserted = jdbc.update(
                """
                        INSERT INTO public.users (
                            id,
                            email,
                            password_hash,
                            full_name,
                            status,
                            email_verified_at,
                            created_at,
                            updated_at
                        )
                        VALUES (
                            ?, ?, ?, ?, 'ACTIVE',
                            clock_timestamp(),
                            clock_timestamp(),
                            clock_timestamp()
                        )
                        ON CONFLICT DO NOTHING
                        """,
                id,
                email,
                passwordHash,
                fullName
        );

        return inserted == 1 ? id : null;
    }

    @Override
    public void grantOwner(UUID tenantId, UUID userId) {

        requireOne(jdbc.update(
                """
                        INSERT INTO public.tenant_memberships (
                            tenant_id,
                            user_id,
                            role,
                            status
                        )
                        VALUES (?, ?, 'TENANT_OWNER', 'ACTIVE')
                        """,
                tenantId,
                userId
        ));

        requireOne(jdbc.update(
                """
                        INSERT INTO public.tenant_access_assignments (
                            tenant_id,
                            user_id,
                            role_id
                        )
                        SELECT ?, ?, id
                        FROM public.access_roles
                        WHERE tenant_id = ?
                          AND code = 'TENANT_OWNER'
                          AND system_role = TRUE
                          AND protected_role = TRUE
                        """,
                tenantId,
                userId,
                tenantId
        ));

        requireOne(jdbc.update(
                """
                        INSERT INTO public.access_audit_events (
                            actor_user_id,
                            target_user_id,
                            tenant_id,
                            action,
                            details
                        )
                        VALUES (
                            ?, ?, ?,
                            'TENANT_OWNER_ACTIVATED',
                            jsonb_build_object(
                                'role', 'TENANT_OWNER',
                                'source', 'TENANT_REGISTRATION'
                            )
                        )
                        """,
                userId,
                userId,
                tenantId
        ));
    }

    @Override
    public void activateInvitation(
            UUID registrationId,
            UUID userId
    ) {

        requireOne(jdbc.update(
                """
                        UPDATE public.tenant_owner_invitations
                        SET activated_at = clock_timestamp(),
                            activated_user_id = ?,
                            delivery_status = CASE
                                WHEN delivery_status = 'SENT' THEN 'SENT'
                                ELSE 'CANCELLED'
                            END,
                            encrypted_payload = NULL,
                            key_version = NULL,
                            lease_id = NULL,
                            lease_until = NULL
                        WHERE registration_id = ?
                          AND activated_at IS NULL
                          AND expires_at > clock_timestamp()
                        """,
                userId,
                registrationId
        ));
    }

    @Override
    public void cleanupDeliveries() {

        jdbc.update(
                """
                        UPDATE public.tenant_owner_invitations
                        SET delivery_status = CASE
                                WHEN expires_at <= clock_timestamp()
                                    THEN 'CANCELLED'
                                ELSE 'FAILED'
                            END,
                            encrypted_payload = NULL,
                            key_version = NULL,
                            lease_id = NULL,
                            lease_until = NULL
                        WHERE (
                            delivery_status = 'PENDING'
                            OR (
                                delivery_status = 'PROCESSING'
                                AND lease_until <= clock_timestamp()
                            )
                        )
                        AND (
                            expires_at <= clock_timestamp()
                            OR attempts >= 5
                        )
                        """
        );
    }

    @Override
    public Optional<Delivery> claimDelivery(UUID leaseId) {

        return jdbc.query(
                """
                        WITH candidate AS (
                            SELECT registration_id
                            FROM public.tenant_owner_invitations
                            WHERE activated_at IS NULL
                              AND expires_at > clock_timestamp()
                              AND attempts < 5
                              AND (
                                  (
                                      delivery_status = 'PENDING'
                                      AND next_attempt_at <= clock_timestamp()
                                  )
                                  OR
                                  (
                                      delivery_status = 'PROCESSING'
                                      AND lease_until <= clock_timestamp()
                                  )
                              )
                            ORDER BY next_attempt_at, registration_id
                            LIMIT 1
                            FOR UPDATE SKIP LOCKED
                        )
                        UPDATE public.tenant_owner_invitations i
                        SET delivery_status = 'PROCESSING',
                            attempts = i.attempts + 1,
                            lease_id = ?,
                            lease_until =
                                clock_timestamp() + interval '2 minutes'
                        FROM candidate c
                        WHERE i.registration_id = c.registration_id
                        RETURNING i.registration_id,
                                  i.message_id,
                                  i.lease_id,
                                  i.encrypted_payload,
                                  i.key_version
                        """,
                (rs, row) -> new Delivery(
                        rs.getObject("registration_id", UUID.class),
                        rs.getObject("message_id", UUID.class),
                        rs.getObject("lease_id", UUID.class),
                        new EncryptedNotificationPayload(
                                rs.getString("encrypted_payload"),
                                rs.getString("key_version")
                        )
                ),
                leaseId
        ).stream().findFirst();
    }

    @Override
    public void finishDelivery(
            UUID registrationId,
            UUID leaseId,
            boolean successful
    ) {

        if (successful) {

            jdbc.update(
                    """
                            UPDATE public.tenant_owner_invitations
                            SET delivery_status = 'SENT',
                                encrypted_payload = NULL,
                                key_version = NULL,
                                lease_id = NULL,
                                lease_until = NULL
                            WHERE registration_id = ?
                              AND lease_id = ?
                              AND delivery_status = 'PROCESSING'
                            """,
                    registrationId,
                    leaseId
            );

            return;
        }

        jdbc.update(
                """
                        UPDATE public.tenant_owner_invitations
                        SET delivery_status = CASE
                                WHEN attempts >= 5 THEN 'FAILED'
                                WHEN expires_at <= clock_timestamp()
                                    THEN 'CANCELLED'
                                ELSE 'PENDING'
                            END,
                            encrypted_payload = CASE
                                WHEN attempts >= 5
                                  OR expires_at <= clock_timestamp()
                                    THEN NULL
                                ELSE encrypted_payload
                            END,
                            key_version = CASE
                                WHEN attempts >= 5
                                  OR expires_at <= clock_timestamp()
                                    THEN NULL
                                ELSE key_version
                            END,
                            next_attempt_at = clock_timestamp()
                                + attempts * interval '30 seconds',
                            lease_id = NULL,
                            lease_until = NULL
                        WHERE registration_id = ?
                          AND lease_id = ?
                          AND delivery_status = 'PROCESSING'
                        """,
                registrationId,
                leaseId
        );
    }

    private static void requireOne(int affectedRows) {

        if (affectedRows != 1) {
            throw new IllegalStateException(
                    "Não foi possível concluir a operação de cadastro."
            );
        }
    }
}
