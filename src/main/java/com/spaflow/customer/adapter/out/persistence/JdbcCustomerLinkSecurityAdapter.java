package com.spaflow.customer.adapter.out.persistence;

import com.spaflow.customer.application.port.out.CustomerLinkSecurityPort;
import com.spaflow.customer.domain.model.CustomerLinkSecuritySnapshot;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;

@Repository
@Transactional(propagation = Propagation.MANDATORY)
public class JdbcCustomerLinkSecurityAdapter
        implements CustomerLinkSecurityPort {

    private final JdbcTemplate jdbc;

    public JdbcCustomerLinkSecurityAdapter(
            JdbcTemplate jdbc
    ) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<CustomerLinkSecuritySnapshot> capture(
            UUID userId,
            UUID tenantId,
            UUID customerId
    ) {

        return jdbc.query(
                """
                        SELECT u.id AS user_id,
                               u.email,
                               u.password_hash,
                               u.access_tokens_revoked_before,
                               c.tenant_id,
                               c.id AS customer_id,
                               c.contact_revision
                          FROM users u
                          JOIN customer_accounts ca
                            ON ca.user_id = u.id
                          JOIN customers c
                            ON c.tenant_id = ?
                           AND c.id = ?
                          JOIN tenants t
                            ON t.id = c.tenant_id
                         WHERE u.id = ?
                           AND u.status = 'ACTIVE'
                           AND u.email_verified_at IS NOT NULL
                           AND ca.status = 'ACTIVE'
                           AND t.status IN ('ACTIVE', 'TRIAL')
                         FOR UPDATE OF u, ca, c
                        """,
                (rs, rowNum) ->
                        new CustomerLinkSecuritySnapshot(
                                rs.getObject(
                                        "user_id",
                                        UUID.class
                                ),
                                rs.getObject(
                                        "tenant_id",
                                        UUID.class
                                ),
                                rs.getObject(
                                        "customer_id",
                                        UUID.class
                                ),
                                rs.getLong("contact_revision"),
                                fingerprint(
                                        rs.getString("user_id"),
                                        rs.getString("email"),
                                        rs.getString("password_hash"),
                                        rs.getString(
                                                "access_tokens_revoked_before"
                                        )
                                )
                        ),
                tenantId,
                customerId,
                userId
        ).stream().findFirst();
    }

    @Override
    public boolean matchesCurrentState(
            UUID authorizationId,
            UUID userId
    ) {

        var expected = jdbc.query(
                """
                        SELECT tenant_id,
                               customer_id,
                               contact_revision,
                               credential_fingerprint
                          FROM customer_account_link_authorizations
                         WHERE id = ?
                           AND user_id = ?
                           AND consumed_at IS NULL
                           AND revoked_at IS NULL
                           AND contact_revision IS NOT NULL
                           AND credential_fingerprint IS NOT NULL
                        """,
                (rs, rowNum) ->
                        new CustomerLinkSecuritySnapshot(
                                userId,
                                rs.getObject(
                                        "tenant_id",
                                        UUID.class
                                ),
                                rs.getObject(
                                        "customer_id",
                                        UUID.class
                                ),
                                rs.getLong("contact_revision"),
                                rs.getString(
                                        "credential_fingerprint"
                                )
                        ),
                authorizationId,
                userId
        ).stream().findFirst();

        if (expected.isEmpty()) {
            return false;
        }

        var original = expected.get();

        return capture(
                userId,
                original.tenantId(),
                original.customerId()
        ).filter(current ->
                current.contactRevision()
                        == original.contactRevision()
        ).filter(current ->
                MessageDigest.isEqual(
                        current.credentialFingerprint()
                                .getBytes(StandardCharsets.US_ASCII),
                        original.credentialFingerprint()
                                .getBytes(StandardCharsets.US_ASCII)
                )
        ).isPresent();
    }

    private String fingerprint(
            String userId,
            String email,
            String passwordHash,
            String revokedBefore
    ) {

        String value =
                "SPAFLOW_CUSTOMER_LINK_CREDENTIAL_V1:"
                        + userId + "\n"
                        + email + "\n"
                        + passwordHash + "\n"
                        + revokedBefore;

        try {

            MessageDigest digest =
                    MessageDigest.getInstance("SHA-256");

            return HexFormat.of().formatHex(
                    digest.digest(
                            value.getBytes(
                                    StandardCharsets.UTF_8
                            )
                    )
            );

        } catch (NoSuchAlgorithmException exception) {

            throw new IllegalStateException(
                    "Algoritmo de segurança indisponível.",
                    exception
            );
        }
    }
}
