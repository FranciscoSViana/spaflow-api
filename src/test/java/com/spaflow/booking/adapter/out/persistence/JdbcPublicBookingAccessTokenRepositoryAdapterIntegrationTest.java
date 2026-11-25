
package com.spaflow.booking.adapter.out.persistence;

import com.spaflow.booking.application.port.out.PublicBookingAccessTokenRepositoryPort;
import com.spaflow.booking.application.usecase.AuthorizePublicBookingAccessUseCase;
import com.spaflow.booking.application.usecase.PublicBookingAccessTokenCryptoService;
import com.spaflow.booking.domain.model.PublicBookingAccessToken;
import com.spaflow.booking.support.PublicBookingIntegrationTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.web.server.ResponseStatusException;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JdbcPublicBookingAccessTokenRepositoryAdapterIntegrationTest
        extends PublicBookingIntegrationTestSupport {

    @Autowired
    private PublicBookingAccessTokenRepositoryPort repository;

    @Autowired
    private PublicBookingAccessTokenCryptoService crypto;

    @Autowired
    private AuthorizePublicBookingAccessUseCase authorization;

    private PublicBookingFixture primary;

    private Instant now;

    @BeforeEach
    void setUp() throws Exception {

        primary = createPublicBooking();

        // Evita diferenças de precisão entre Java e PostgreSQL.
        now = Instant.now().truncatedTo(ChronoUnit.MICROS);
    }

    private PublicBookingAccessToken newToken(
            PublicBookingFixture booking
    ) {

        return new PublicBookingAccessToken(
                UUID.randomUUID(),
                booking.tenantId(),
                booking.bookingId(),
                crypto.hashToken(crypto.generateToken()),
                now,
                now.plusSeconds(3600),
                null
        );
    }

    private PublicBookingAccessToken newToken(
            PublicBookingFixture booking,
            String rawToken,
            Instant createdAt,
            Instant expiresAt
    ) {

        return new PublicBookingAccessToken(
                UUID.randomUUID(),
                booking.tenantId(),
                booking.bookingId(),
                crypto.hashToken(rawToken),
                createdAt,
                expiresAt,
                null
        );
    }

    private void save(PublicBookingAccessToken token) {

        transactions.executeWithoutResult(
                status -> repository.save(token)
        );
    }

    private Optional<PublicBookingAccessToken> find(
            UUID tenantId,
            UUID bookingId,
            String hash
    ) {

        return transactions.execute(
                status -> repository.find(
                        tenantId,
                        bookingId,
                        hash
                )
        );
    }

    private Optional<PublicBookingAccessToken> find(
            PublicBookingAccessToken token
    ) {

        return find(
                token.tenantId(),
                token.bookingId(),
                token.tokenHash()
        );
    }

    private boolean revoke(
            PublicBookingAccessToken token,
            Instant revokedAt
    ) {

        return Boolean.TRUE.equals(
                transactions.execute(
                        status -> repository.revoke(
                                token.tenantId(),
                                token.bookingId(),
                                token.id(),
                                revokedAt
                        )
                )
        );
    }

    private int countTokens(PublicBookingFixture booking) {

        return jdbc.queryForObject("""
                        SELECT COUNT(*)
                        FROM public_booking_access_tokens
                        WHERE tenant_id = ?
                          AND booking_id = ?
                        """,
                Integer.class,
                booking.tenantId(),
                booking.bookingId()
        );
    }

    private void insertDirectly(
            UUID tenantId,
            UUID bookingId,
            String hash,
            Instant createdAt,
            Instant expiresAt,
            Instant revokedAt
    ) {

        jdbc.update("""
                        INSERT INTO public_booking_access_tokens (
                            id,
                            tenant_id,
                            booking_id,
                            token_hash,
                            created_at,
                            expires_at,
                            revoked_at
                        )
                        VALUES (?, ?, ?, ?, ?, ?, ?)
                        """,
                UUID.randomUUID(),
                tenantId,
                bookingId,
                hash,
                Timestamp.from(createdAt),
                Timestamp.from(expiresAt),
                revokedAt == null
                        ? null
                        : Timestamp.from(revokedAt)
        );
    }

    private void assertConstraintViolation(
            String constraint,
            Runnable operation
    ) {

        assertThatThrownBy(operation::run)
                .isInstanceOf(
                        DataIntegrityViolationException.class
                )
                .hasStackTraceContaining(constraint);
    }

    private void assertUnauthorized(
            UUID tenantId,
            UUID bookingId,
            String rawToken
    ) {

        assertThatThrownBy(
                () -> transactions.execute(
                        status -> authorization.execute(
                                tenantId,
                                bookingId,
                                rawToken
                        )
                )
        ).isInstanceOfSatisfying(
                ResponseStatusException.class,
                exception -> assertThat(
                        exception.getStatusCode()
                ).isEqualTo(HttpStatus.UNAUTHORIZED)
        );
    }

    // =====================================================
    // PERSISTÊNCIA E CONSULTA
    // =====================================================

    @Test
    void shouldPersistValidAccessToken() {

        PublicBookingAccessToken token = newToken(primary);

        save(token);

        assertThat(countTokens(primary)).isEqualTo(1);

        String persistedHash = jdbc.queryForObject("""
                        SELECT token_hash
                        FROM public_booking_access_tokens
                        WHERE id = ?
                        """,
                String.class,
                token.id()
        );

        assertThat(persistedHash)
                .isEqualTo(token.tokenHash())
                .matches("^[a-f0-9]{64}$");
    }

    @Test
    void shouldFindTokenByTenantBookingAndHash() {

        PublicBookingAccessToken token = newToken(primary);

        save(token);

        assertThat(find(token)).contains(token);
    }

    @Test
    void shouldNotFindTokenFromAnotherTenant()
            throws Exception {

        PublicBookingFixture secondary =
                createPublicBooking();

        PublicBookingAccessToken token = newToken(primary);

        save(token);

        assertThat(find(
                secondary.tenantId(),
                primary.bookingId(),
                token.tokenHash()
        )).isEmpty();
    }

    @Test
    void shouldNotFindTokenFromAnotherBooking() {

        PublicBookingAccessToken token = newToken(primary);

        save(token);

        assertThat(find(
                primary.tenantId(),
                UUID.randomUUID(),
                token.tokenHash()
        )).isEmpty();
    }

    // =====================================================
    // CONSTRAINTS DO POSTGRESQL
    // =====================================================

    @Test
    void shouldRejectDuplicateTokenHashAcrossTenants()
            throws Exception {

        PublicBookingFixture secondary =
                createPublicBooking();

        PublicBookingAccessToken first = newToken(primary);

        save(first);

        PublicBookingAccessToken duplicate =
                new PublicBookingAccessToken(
                        UUID.randomUUID(),
                        secondary.tenantId(),
                        secondary.bookingId(),
                        first.tokenHash(),
                        now,
                        now.plusSeconds(3600),
                        null
                );

        assertConstraintViolation(
                "uk_public_booking_access_token_hash",
                () -> save(duplicate)
        );

        assertThat(countTokens(primary)).isEqualTo(1);
        assertThat(countTokens(secondary)).isZero();
    }

    @Test
    void shouldRejectInvalidTokenHashAtDatabaseLevel() {

        assertConstraintViolation(
                "ck_public_booking_access_token_hash",
                () -> insertDirectly(
                        primary.tenantId(),
                        primary.bookingId(),
                        "INVALID",
                        now,
                        now.plusSeconds(3600),
                        null
                )
        );

        assertThat(countTokens(primary)).isZero();
    }

    @Test
    void shouldRejectInvalidExpirationAtDatabaseLevel() {

        assertConstraintViolation(
                "ck_public_booking_access_expiration",
                () -> insertDirectly(
                        primary.tenantId(),
                        primary.bookingId(),
                        crypto.hashToken(crypto.generateToken()),
                        now,
                        now,
                        null
                )
        );

        assertThat(countTokens(primary)).isZero();
    }

    @Test
    void shouldRejectInvalidRevocationAtDatabaseLevel() {

        assertConstraintViolation(
                "ck_public_booking_access_revocation",
                () -> insertDirectly(
                        primary.tenantId(),
                        primary.bookingId(),
                        crypto.hashToken(crypto.generateToken()),
                        now,
                        now.plusSeconds(3600),
                        now.minusSeconds(1)
                )
        );

        assertThat(countTokens(primary)).isZero();
    }

    @Test
    void shouldRejectBookingWithoutPublicOrigin() {

        // Mantém o appointment, mas remove sua origem pública.
        int removed = jdbc.update("""
                        DELETE FROM public_booking_idempotency
                        WHERE tenant_id = ?
                          AND booking_id = ?
                        """,
                primary.tenantId(),
                primary.bookingId()
        );

        assertThat(removed).isEqualTo(1);

        Integer appointments = jdbc.queryForObject("""
                        SELECT COUNT(*)
                        FROM appointments
                        WHERE tenant_id = ?
                          AND id = ?
                        """,
                Integer.class,
                primary.tenantId(),
                primary.bookingId()
        );

        assertThat(appointments).isEqualTo(1);

        assertConstraintViolation(
                "fk_public_booking_access_booking",
                () -> save(newToken(primary))
        );
    }

    @Test
    void shouldRejectBookingAssociatedWithWrongTenant()
            throws Exception {

        PublicBookingFixture secondary =
                createPublicBooking();

        assertConstraintViolation(
                "fk_public_booking_access_booking",
                () -> insertDirectly(
                        secondary.tenantId(),
                        primary.bookingId(),
                        crypto.hashToken(crypto.generateToken()),
                        now,
                        now.plusSeconds(3600),
                        null
                )
        );
    }

    // =====================================================
    // REVOGAÇÃO
    // =====================================================

    @Test
    void shouldRevokeAccessToken() {

        PublicBookingAccessToken token = newToken(primary);

        save(token);

        Instant revokedAt = now.plusSeconds(10);

        assertThat(revoke(token, revokedAt)).isTrue();

        PublicBookingAccessToken persisted =
                find(token).orElseThrow();

        assertThat(persisted.revokedAt())
                .isEqualTo(revokedAt);

        assertThat(persisted.isActiveAt(revokedAt))
                .isFalse();
    }

    @Test
    void shouldNotChangeRevocationTimestampOnRepeatedCall() {

        PublicBookingAccessToken token = newToken(primary);

        save(token);

        Instant firstRevocation = now.plusSeconds(10);

        assertThat(revoke(token, firstRevocation)).isTrue();

        assertThat(revoke(
                token,
                now.plusSeconds(20)
        )).isFalse();

        assertThat(find(token).orElseThrow().revokedAt())
                .isEqualTo(firstRevocation);
    }

    @Test
    void shouldRevokeAllTokensForBooking() {

        PublicBookingAccessToken first = newToken(primary);
        PublicBookingAccessToken second = newToken(primary);
        PublicBookingAccessToken third = newToken(primary);

        save(first);
        save(second);
        save(third);

        Instant previousRevocation = now.plusSeconds(5);

        assertThat(revoke(third, previousRevocation))
                .isTrue();

        Instant revokedAt = now.plusSeconds(10);

        Integer affected = transactions.execute(
                status -> repository.revokeAll(
                        primary.tenantId(),
                        primary.bookingId(),
                        revokedAt
                )
        );

        assertThat(affected).isEqualTo(2);

        assertThat(find(first).orElseThrow().revokedAt())
                .isEqualTo(revokedAt);

        assertThat(find(second).orElseThrow().revokedAt())
                .isEqualTo(revokedAt);

        assertThat(find(third).orElseThrow().revokedAt())
                .isEqualTo(previousRevocation);

        Integer repeated = transactions.execute(
                status -> repository.revokeAll(
                        primary.tenantId(),
                        primary.bookingId(),
                        now.plusSeconds(20)
                )
        );

        assertThat(repeated).isZero();
    }

    @Test
    void shouldNotRevokeTokensFromAnotherBooking()
            throws Exception {

        Fixture fixture = createFixture();

        PublicBookingFixture firstBooking =
                createPublicBooking(fixture);

        Fixture alternative = new Fixture(
                fixture.tenantId(),
                fixture.slug(),
                fixture.serviceId(),
                fixture.professionalId(),
                fixture.start().plusSeconds(7200)
        );

        PublicBookingFixture secondBooking =
                createPublicBooking(alternative);

        PublicBookingAccessToken first =
                newToken(firstBooking);

        PublicBookingAccessToken second =
                newToken(secondBooking);

        save(first);
        save(second);

        Integer affected = transactions.execute(
                status -> repository.revokeAll(
                        firstBooking.tenantId(),
                        firstBooking.bookingId(),
                        now.plusSeconds(10)
                )
        );

        assertThat(affected).isEqualTo(1);

        assertThat(find(first).orElseThrow().revokedAt())
                .isNotNull();

        assertThat(find(second).orElseThrow().revokedAt())
                .isNull();
    }

    @Test
    void shouldNotRevokeTokenUsingWrongTenant()
            throws Exception {

        PublicBookingFixture secondary =
                createPublicBooking();

        PublicBookingAccessToken token = newToken(primary);

        save(token);

        Boolean revoked = transactions.execute(
                status -> repository.revoke(
                        secondary.tenantId(),
                        primary.bookingId(),
                        token.id(),
                        now.plusSeconds(10)
                )
        );

        assertThat(revoked).isFalse();

        Integer affected = transactions.execute(
                status -> repository.revokeAll(
                        secondary.tenantId(),
                        primary.bookingId(),
                        now.plusSeconds(10)
                )
        );

        assertThat(affected).isZero();

        assertThat(find(token).orElseThrow().revokedAt())
                .isNull();
    }

    // =====================================================
    // TRANSAÇÕES
    // =====================================================

    @Test
    void shouldRollbackTokenPersistence() {

        PublicBookingAccessToken token = newToken(primary);

        transactions.executeWithoutResult(status -> {

            repository.save(token);

            assertThat(repository.find(
                    token.tenantId(),
                    token.bookingId(),
                    token.tokenHash()
            )).isPresent();

            status.setRollbackOnly();
        });

        assertThat(find(token)).isEmpty();

        assertThat(countTokens(primary)).isZero();
    }

    @Test
    void shouldRollbackTokenRevocation() {

        PublicBookingAccessToken token = newToken(primary);

        save(token);

        transactions.executeWithoutResult(status -> {

            boolean revoked = repository.revoke(
                    token.tenantId(),
                    token.bookingId(),
                    token.id(),
                    now.plusSeconds(10)
            );

            assertThat(revoked).isTrue();

            status.setRollbackOnly();
        });

        assertThat(find(token).orElseThrow().revokedAt())
                .isNull();
    }

    @Test
    void shouldRequireActiveTransactionForRepository() {

        PublicBookingAccessToken token = newToken(primary);

        assertThatThrownBy(() -> repository.save(token))
                .isInstanceOf(
                        IllegalTransactionStateException.class
                );

        assertThatThrownBy(
                () -> repository.find(
                        token.tenantId(),
                        token.bookingId(),
                        token.tokenHash()
                )
        ).isInstanceOf(
                IllegalTransactionStateException.class
        );

        assertThatThrownBy(
                () -> repository.revoke(
                        token.tenantId(),
                        token.bookingId(),
                        token.id(),
                        now
                )
        ).isInstanceOf(
                IllegalTransactionStateException.class
        );

        assertThatThrownBy(
                () -> repository.revokeAll(
                        token.tenantId(),
                        token.bookingId(),
                        now
                )
        ).isInstanceOf(
                IllegalTransactionStateException.class
        );

        assertThat(countTokens(primary)).isZero();
    }

    // =====================================================
    // AUTORIZAÇÃO REAL
    // =====================================================

    @Test
    void shouldAuthorizeValidPersistedToken() {

        String rawToken = crypto.generateToken();

        PublicBookingAccessToken token = newToken(
                primary,
                rawToken,
                now.minusSeconds(60),
                now.plusSeconds(3600)
        );

        save(token);

        PublicBookingAccessToken authorized =
                transactions.execute(
                        status -> authorization.execute(
                                primary.tenantId(),
                                primary.bookingId(),
                                rawToken
                        )
                );

        assertThat(authorized).isEqualTo(token);
    }

    @Test
    void shouldRejectExpiredPersistedToken() {

        String rawToken = crypto.generateToken();

        PublicBookingAccessToken token = newToken(
                primary,
                rawToken,
                now.minusSeconds(3600),
                now.minusSeconds(60)
        );

        save(token);

        assertUnauthorized(
                primary.tenantId(),
                primary.bookingId(),
                rawToken
        );
    }

    @Test
    void shouldRejectRevokedPersistedToken() {

        String rawToken = crypto.generateToken();

        PublicBookingAccessToken token = newToken(
                primary,
                rawToken,
                now.minusSeconds(60),
                now.plusSeconds(3600)
        );

        save(token);

        assertThat(revoke(token, now)).isTrue();

        assertUnauthorized(
                primary.tenantId(),
                primary.bookingId(),
                rawToken
        );
    }

    @Test
    void shouldRejectAuthorizationOutsideTokenScope()
            throws Exception {

        String rawToken = crypto.generateToken();

        PublicBookingAccessToken token = newToken(
                primary,
                rawToken,
                now.minusSeconds(60),
                now.plusSeconds(3600)
        );

        save(token);

        PublicBookingFixture secondary =
                createPublicBooking();

        assertUnauthorized(
                secondary.tenantId(),
                primary.bookingId(),
                rawToken
        );

        assertUnauthorized(
                primary.tenantId(),
                secondary.bookingId(),
                rawToken
        );

        assertUnauthorized(
                primary.tenantId(),
                primary.bookingId(),
                crypto.generateToken()
        );

        assertThatThrownBy(
                () -> authorization.execute(
                        primary.tenantId(),
                        primary.bookingId(),
                        rawToken
                )
        ).isInstanceOf(
                IllegalTransactionStateException.class
        );
    }
}
