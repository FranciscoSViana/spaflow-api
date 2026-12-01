package com.spaflow.booking.application.usecase;

import com.spaflow.booking.application.port.out.PublicBookingAccessTokenRepositoryPort;
import com.spaflow.booking.domain.model.PublicBookingAccessToken;
import com.spaflow.shared.application.port.out.DatabaseTimePort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class AuthorizePublicBookingAccessUseCaseTest {

    private static final Instant NOW = Instant.parse("2026-11-25T15:00:00.123456Z");

    private final UUID tenantId = UUID.randomUUID();

    private final UUID bookingId = UUID.randomUUID();

    private final String rawToken = "A".repeat(43);

    private PublicBookingAccessTokenRepositoryPort repository;

    private PublicBookingAccessTokenCryptoService crypto;

    private DatabaseTimePort databaseTime;

    private AuthorizePublicBookingAccessUseCase useCase;

    @BeforeEach
    void setUp() {

        repository = mock(
                PublicBookingAccessTokenRepositoryPort.class
        );

        databaseTime = mock(DatabaseTimePort.class);

        crypto = new PublicBookingAccessTokenCryptoService();

        when(databaseTime.now()).thenReturn(NOW);

        useCase = new AuthorizePublicBookingAccessUseCase(
                repository,
                crypto,
                databaseTime
        );
    }

    // =========================================================
    // AUTORIZAÇÃO FUNCIONAL
    // =========================================================

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void shouldAuthorizeValidToken(boolean forUpdate) {

        PublicBookingAccessToken valid = token(
                tenantId,
                bookingId,
                NOW.minusSeconds(600),
                NOW.plusSeconds(1800),
                null
        );

        mockToken(valid, forUpdate);

        assertThat(execute(forUpdate, rawToken))
                .isEqualTo(valid);

        verifyLookup(forUpdate);

        verify(databaseTime).now();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void shouldRejectUnknownToken(boolean forUpdate) {

        assertUnauthorized(forUpdate, rawToken);

        verifyLookup(forUpdate);

        verifyNoInteractions(databaseTime);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void shouldRejectMalformedToken(boolean forUpdate) {

        assertUnauthorized(forUpdate, "invalid");

        verifyNoInteractions(
                repository,
                databaseTime
        );
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void shouldRejectNullToken(boolean forUpdate) {

        assertUnauthorized(forUpdate, null);

        verifyNoInteractions(
                repository,
                databaseTime
        );
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void shouldRejectExpiredToken(boolean forUpdate) {

        mockToken(
                token(
                        tenantId,
                        bookingId,
                        NOW.minusSeconds(600),
                        NOW.minusSeconds(1),
                        null
                ),
                forUpdate
        );

        assertUnauthorized(forUpdate, rawToken);

        verify(databaseTime).now();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void shouldRejectRevokedToken(boolean forUpdate) {

        mockToken(
                token(
                        tenantId,
                        bookingId,
                        NOW.minusSeconds(600),
                        NOW.plusSeconds(1800),
                        NOW.minusSeconds(1)
                ),
                forUpdate
        );

        assertUnauthorized(forUpdate, rawToken);
    }

    // =========================================================
    // ISOLAMENTO MULTI-TENANT
    // =========================================================

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void shouldRejectTokenFromAnotherTenant(
            boolean forUpdate
    ) {

        mockToken(
                token(
                        UUID.randomUUID(),
                        bookingId,
                        NOW.minusSeconds(600),
                        NOW.plusSeconds(1800),
                        null
                ),
                forUpdate
        );

        assertUnauthorized(forUpdate, rawToken);

        verifyNoInteractions(databaseTime);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void shouldRejectTokenFromAnotherBooking(
            boolean forUpdate
    ) {

        mockToken(
                token(
                        tenantId,
                        UUID.randomUUID(),
                        NOW.minusSeconds(600),
                        NOW.plusSeconds(1800),
                        null
                ),
                forUpdate
        );

        assertUnauthorized(forUpdate, rawToken);

        verifyNoInteractions(databaseTime);
    }

    @Test
    void shouldRejectNullTenant() {

        assertThatThrownBy(() ->
                useCase.execute(
                        null,
                        bookingId,
                        rawToken
                )
        ).isInstanceOfSatisfying(
                ResponseStatusException.class,
                exception -> assertThat(
                        exception.getStatusCode()
                ).isEqualTo(HttpStatus.UNAUTHORIZED)
        );

        verifyNoInteractions(
                repository,
                databaseTime
        );
    }

    @Test
    void shouldRejectNullBooking() {

        assertThatThrownBy(() ->
                useCase.executeForUpdate(
                        tenantId,
                        null,
                        rawToken
                )
        ).isInstanceOfSatisfying(
                ResponseStatusException.class,
                exception -> assertThat(
                        exception.getStatusCode()
                ).isEqualTo(HttpStatus.UNAUTHORIZED)
        );

        verifyNoInteractions(
                repository,
                databaseTime
        );
    }

    // =========================================================
    // FRONTEIRAS TEMPORAIS
    // =========================================================

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void shouldRejectTokenAtExactExpiration(
            boolean forUpdate
    ) {

        mockToken(
                token(
                        tenantId,
                        bookingId,
                        NOW.minusSeconds(600),
                        NOW,
                        null
                ),
                forUpdate
        );

        assertUnauthorized(forUpdate, rawToken);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void shouldAuthorizeOneMicrosecondBeforeExpiration(
            boolean forUpdate
    ) {

        PublicBookingAccessToken valid = token(
                tenantId,
                bookingId,
                NOW.minusSeconds(600),
                NOW.plusNanos(1000),
                null
        );

        mockToken(valid, forUpdate);

        assertThat(execute(forUpdate, rawToken))
                .isEqualTo(valid);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void shouldAuthorizeAtExactCreationTime(
            boolean forUpdate
    ) {

        PublicBookingAccessToken valid = token(
                tenantId,
                bookingId,
                NOW,
                NOW.plusSeconds(1800),
                null
        );

        mockToken(valid, forUpdate);

        assertThat(execute(forUpdate, rawToken))
                .isEqualTo(valid);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void shouldRejectTokenBeforeCreationTime(
            boolean forUpdate
    ) {

        mockToken(
                token(
                        tenantId,
                        bookingId,
                        NOW.plusNanos(1000),
                        NOW.plusSeconds(1800),
                        null
                ),
                forUpdate
        );

        assertUnauthorized(forUpdate, rawToken);
    }

    // =========================================================
    // ORDEM DE BLOQUEIO E REFERÊNCIA TEMPORAL
    // =========================================================

    @Test
    void shouldReadDatabaseTimeAfterCredentialLookup() {

        PublicBookingAccessToken valid = token(
                tenantId,
                bookingId,
                NOW.minusSeconds(600),
                NOW.plusSeconds(1800),
                null
        );

        mockToken(valid, false);

        assertThat(execute(false, rawToken))
                .isEqualTo(valid);

        InOrder order = inOrder(
                repository,
                databaseTime
        );

        order.verify(repository).find(
                tenantId,
                bookingId,
                crypto.hashToken(rawToken)
        );

        order.verify(databaseTime).now();

        order.verifyNoMoreInteractions();
    }

    @Test
    void shouldReadDatabaseTimeAfterCredentialLock() {

        PublicBookingAccessToken valid = token(
                tenantId,
                bookingId,
                NOW.minusSeconds(600),
                NOW.plusSeconds(1800),
                null
        );

        mockToken(valid, true);

        assertThat(execute(true, rawToken))
                .isEqualTo(valid);

        InOrder order = inOrder(
                repository,
                databaseTime
        );

        order.verify(repository).findForUpdate(
                tenantId,
                bookingId,
                crypto.hashToken(rawToken)
        );

        order.verify(databaseTime).now();

        order.verifyNoMoreInteractions();
    }

    @Test
    void shouldRejectTokenThatExpiresWhileWaitingForLock() {

        PublicBookingAccessToken credential = token(
                tenantId,
                bookingId,
                NOW.minusSeconds(600),
                NOW.plusSeconds(5),
                null
        );

        when(repository.findForUpdate(
                tenantId,
                bookingId,
                crypto.hashToken(rawToken)
        )).thenAnswer(invocation -> {

            // Simula a passagem do tempo durante
            // a espera pelo bloqueio da credencial.
            when(databaseTime.now())
                    .thenReturn(NOW.plusSeconds(6));

            return Optional.of(credential);
        });

        assertUnauthorized(true, rawToken);

        InOrder order = inOrder(
                repository,
                databaseTime
        );

        order.verify(repository).findForUpdate(
                tenantId,
                bookingId,
                crypto.hashToken(rawToken)
        );

        order.verify(databaseTime).now();
    }

    // =========================================================
    // FALHAS DA INFRAESTRUTURA
    // =========================================================

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void shouldNotAuthorizeWhenDatabaseTimeFails(
            boolean forUpdate
    ) {

        mockToken(
                token(
                        tenantId,
                        bookingId,
                        NOW.minusSeconds(600),
                        NOW.plusSeconds(1800),
                        null
                ),
                forUpdate
        );

        IllegalStateException failure =
                new IllegalStateException(
                        "Relógio do banco indisponível."
                );

        when(databaseTime.now()).thenThrow(failure);

        assertThatThrownBy(() ->
                execute(forUpdate, rawToken)
        ).isSameAs(failure);
    }

    // =========================================================
    // HELPERS
    // =========================================================

    private PublicBookingAccessToken token(
            UUID ownerTenant,
            UUID ownerBooking,
            Instant createdAt,
            Instant expiresAt,
            Instant revokedAt
    ) {

        return new PublicBookingAccessToken(
                UUID.randomUUID(),
                ownerTenant,
                ownerBooking,
                crypto.hashToken(rawToken),
                createdAt,
                expiresAt,
                revokedAt
        );
    }

    private void mockToken(
            PublicBookingAccessToken token,
            boolean forUpdate
    ) {

        String hash = crypto.hashToken(rawToken);

        if (forUpdate) {

            when(repository.findForUpdate(
                    tenantId,
                    bookingId,
                    hash
            )).thenReturn(Optional.of(token));

        } else {

            when(repository.find(
                    tenantId,
                    bookingId,
                    hash
            )).thenReturn(Optional.of(token));
        }
    }

    private PublicBookingAccessToken execute(
            boolean forUpdate,
            String submittedToken
    ) {

        if (forUpdate) {

            return useCase.executeForUpdate(
                    tenantId,
                    bookingId,
                    submittedToken
            );
        }

        return useCase.execute(
                tenantId,
                bookingId,
                submittedToken
        );
    }

    private void assertUnauthorized(
            boolean forUpdate,
            String submittedToken
    ) {

        assertThatThrownBy(() ->
                execute(forUpdate, submittedToken)
        ).isInstanceOfSatisfying(
                ResponseStatusException.class,
                exception -> assertThat(
                        exception.getStatusCode()
                ).isEqualTo(HttpStatus.UNAUTHORIZED)
        );
    }

    private void verifyLookup(boolean forUpdate) {

        String hash = crypto.hashToken(rawToken);

        if (forUpdate) {

            verify(repository).findForUpdate(
                    tenantId,
                    bookingId,
                    hash
            );

            verify(repository, never()).find(
                    any(),
                    any(),
                    anyString()
            );

        } else {

            verify(repository).find(
                    tenantId,
                    bookingId,
                    hash
            );

            verify(repository, never()).findForUpdate(
                    any(),
                    any(),
                    anyString()
            );
        }
    }
}
