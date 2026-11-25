package com.spaflow.booking.application.usecase;

import com.spaflow.booking.application.port.out.PublicBookingAccessTokenRepositoryPort;
import com.spaflow.booking.domain.model.PublicBookingAccessToken;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class AuthorizePublicBookingAccessUseCaseTest {

    private static final Instant NOW =
            Instant.parse("2026-11-25T15:00:00Z");

    private final UUID tenantId = UUID.randomUUID();

    private final UUID bookingId = UUID.randomUUID();

    private final String rawToken = "A".repeat(43);

    private PublicBookingAccessTokenRepositoryPort repository;

    private PublicBookingAccessTokenCryptoService crypto;

    private AuthorizePublicBookingAccessUseCase useCase;

    @BeforeEach
    void setUp() {

        repository = mock(
                PublicBookingAccessTokenRepositoryPort.class
        );

        crypto = new PublicBookingAccessTokenCryptoService();

        useCase = new AuthorizePublicBookingAccessUseCase(
                repository,
                crypto,
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }

    private PublicBookingAccessToken token(
            UUID ownerTenant,
            UUID ownerBooking,
            Instant expiresAt,
            Instant revokedAt
    ) {

        return new PublicBookingAccessToken(
                UUID.randomUUID(),
                ownerTenant,
                ownerBooking,
                crypto.hashToken(rawToken),
                NOW.minusSeconds(600),
                expiresAt,
                revokedAt
        );
    }

    private void mockToken(PublicBookingAccessToken token) {

        when(repository.find(
                tenantId,
                bookingId,
                crypto.hashToken(rawToken)
        )).thenReturn(Optional.of(token));
    }

    private void assertUnauthorized(String submittedToken) {

        assertThatThrownBy(
                () -> useCase.execute(
                        tenantId,
                        bookingId,
                        submittedToken
                )
        )
                .isInstanceOfSatisfying(
                        ResponseStatusException.class,
                        exception -> assertThat(
                                exception.getStatusCode()
                        ).isEqualTo(HttpStatus.UNAUTHORIZED)
                );
    }

    @Test
    void shouldAuthorizeValidToken() {

        PublicBookingAccessToken valid = token(
                tenantId,
                bookingId,
                NOW.plusSeconds(1800),
                null
        );

        mockToken(valid);

        assertThat(
                useCase.execute(tenantId, bookingId, rawToken)
        ).isEqualTo(valid);
    }

    @Test
    void shouldRejectUnknownToken() {

        when(repository.find(
                tenantId,
                bookingId,
                crypto.hashToken(rawToken)
        )).thenReturn(Optional.empty());

        assertUnauthorized(rawToken);
    }

    @Test
    void shouldRejectMalformedToken() {

        assertUnauthorized("invalid");

        verifyNoInteractions(repository);
    }

    @Test
    void shouldRejectExpiredToken() {

        mockToken(token(
                tenantId,
                bookingId,
                NOW.minusSeconds(1),
                null
        ));

        assertUnauthorized(rawToken);
    }

    @Test
    void shouldRejectRevokedToken() {

        mockToken(token(
                tenantId,
                bookingId,
                NOW.plusSeconds(1800),
                NOW.minusSeconds(1)
        ));

        assertUnauthorized(rawToken);
    }

    @Test
    void shouldRejectTokenFromAnotherTenant() {

        mockToken(token(
                UUID.randomUUID(),
                bookingId,
                NOW.plusSeconds(1800),
                null
        ));

        assertUnauthorized(rawToken);
    }

    @Test
    void shouldRejectTokenFromAnotherBooking() {

        mockToken(token(
                tenantId,
                UUID.randomUUID(),
                NOW.plusSeconds(1800),
                null
        ));

        assertUnauthorized(rawToken);
    }
}
