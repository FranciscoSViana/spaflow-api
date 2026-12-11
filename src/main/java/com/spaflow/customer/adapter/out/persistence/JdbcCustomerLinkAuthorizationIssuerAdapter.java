package com.spaflow.customer.adapter.out.persistence;

import com.spaflow.customer.application.port.out.CustomerLinkAuthorizationIssuerPort;
import com.spaflow.customer.domain.model.CustomerAccountLinkAuthorization;
import com.spaflow.customer.domain.model.CustomerLinkSecuritySnapshot;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.util.Objects;
import java.util.UUID;

@Repository
@Transactional(propagation = Propagation.MANDATORY)
public class JdbcCustomerLinkAuthorizationIssuerAdapter
        implements CustomerLinkAuthorizationIssuerPort {

    private final JdbcTemplate jdbc;

    public JdbcCustomerLinkAuthorizationIssuerAdapter(
            JdbcTemplate jdbc
    ) {
        this.jdbc = jdbc;
    }

    @Override
    public void insert(
            CustomerAccountLinkAuthorization authorization,
            CustomerLinkSecuritySnapshot snapshot,
            UUID authorizedByUserId
    ) {

        Objects.requireNonNull(authorization);
        Objects.requireNonNull(snapshot);
        Objects.requireNonNull(authorizedByUserId);

        if (!authorization.userId().equals(snapshot.userId())
                || !authorization.tenantId().equals(snapshot.tenantId())
                || !authorization.customerId().equals(snapshot.customerId())) {

            throw new IllegalArgumentException(
                    "Contexto de autorização incompatível."
            );
        }

        if (authorization.consumedAt() != null
                || authorization.revokedAt() != null) {

            throw new IllegalArgumentException(
                    "Estado de autorização inválido."
            );
        }

        int affected = jdbc.update(
                """
                        INSERT INTO customer_account_link_authorizations
                        (
                            id,
                            user_id,
                            tenant_id,
                            customer_id,
                            token_hash,
                            proof_type,
                            created_at,
                            expires_at,
                            authorized_by_user_id,
                            contact_revision,
                            credential_fingerprint
                        )
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """,
                authorization.id(),
                authorization.userId(),
                authorization.tenantId(),
                authorization.customerId(),
                authorization.tokenHash(),
                authorization.proofType().name(),
                Timestamp.from(authorization.createdAt()),
                Timestamp.from(authorization.expiresAt()),
                authorizedByUserId,
                snapshot.contactRevision(),
                snapshot.credentialFingerprint()
        );

        if (affected != 1) {

            throw new IllegalStateException(
                    "Não foi possível emitir a autorização."
            );
        }
    }
}
