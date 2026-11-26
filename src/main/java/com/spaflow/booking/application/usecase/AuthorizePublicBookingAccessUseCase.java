package com.spaflow.booking.application.usecase;

import com.spaflow.booking.application.port.out.PublicBookingAccessTokenRepositoryPort;
import com.spaflow.booking.domain.model.PublicBookingAccessToken;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.util.UUID;

@Service
public class AuthorizePublicBookingAccessUseCase {

    private final PublicBookingAccessTokenRepositoryPort repository;

    private final PublicBookingAccessTokenCryptoService crypto;

    private final Clock clock;

    public AuthorizePublicBookingAccessUseCase(
            PublicBookingAccessTokenRepositoryPort repository,
            PublicBookingAccessTokenCryptoService crypto,
            Clock clock
    ) {
        this.repository = repository;
        this.crypto = crypto;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public PublicBookingAccessToken execute(
            UUID tenantId,
            UUID bookingId,
            String rawToken
    ) {

        if (tenantId == null
                || bookingId == null
                || !crypto.isValidFormat(rawToken)) {

            throw unauthorized();
        }

        String hash = crypto.hashToken(rawToken);

        PublicBookingAccessToken token = repository.find(
                tenantId,
                bookingId,
                hash
        ).orElseThrow(this::unauthorized);

        if (!tenantId.equals(token.tenantId())
                || !bookingId.equals(token.bookingId())
                || !token.isActiveAt(clock.instant())) {

            throw unauthorized();
        }

        return token;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public PublicBookingAccessToken executeForUpdate(
            UUID tenantId,
            UUID bookingId,
            String rawToken
    ) {

        if (tenantId == null
                || bookingId == null
                || !crypto.isValidFormat(rawToken)) {

            throw unauthorized();
        }

        String hash = crypto.hashToken(rawToken);

        PublicBookingAccessToken token =
                repository.findForUpdate(
                        tenantId,
                        bookingId,
                        hash
                ).orElseThrow(this::unauthorized);

        if (!tenantId.equals(token.tenantId())
                || !bookingId.equals(token.bookingId())
                || !token.isActiveAt(clock.instant())) {

            throw unauthorized();
        }

        return token;
    }

    private ResponseStatusException unauthorized() {

        return new ResponseStatusException(
                HttpStatus.UNAUTHORIZED,
                "Credencial de agendamento inválida ou expirada."
        );
    }
}
