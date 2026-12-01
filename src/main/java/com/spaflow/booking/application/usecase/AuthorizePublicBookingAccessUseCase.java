package com.spaflow.booking.application.usecase;

import com.spaflow.booking.application.port.out.PublicBookingAccessTokenRepositoryPort;
import com.spaflow.booking.domain.model.PublicBookingAccessToken;
import com.spaflow.shared.application.port.out.DatabaseTimePort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.Objects;
import java.util.UUID;

@Service
public class AuthorizePublicBookingAccessUseCase {

    private final PublicBookingAccessTokenRepositoryPort repository;

    private final PublicBookingAccessTokenCryptoService crypto;

    private final DatabaseTimePort databaseTime;

    public AuthorizePublicBookingAccessUseCase(
            PublicBookingAccessTokenRepositoryPort repository,
            PublicBookingAccessTokenCryptoService crypto,
            DatabaseTimePort databaseTime
    ) {

        this.repository = Objects.requireNonNull(repository);

        this.crypto = Objects.requireNonNull(crypto);

        this.databaseTime = Objects.requireNonNull(databaseTime);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public PublicBookingAccessToken execute(
            UUID tenantId,
            UUID bookingId,
            String rawToken
    ) {

        validateRequest(
                tenantId,
                bookingId,
                rawToken
        );

        String hash = crypto.hashToken(rawToken);

        PublicBookingAccessToken token = repository.find(
                tenantId,
                bookingId,
                hash
        ).orElseThrow(this::unauthorized);

        return validateCredential(
                tenantId,
                bookingId,
                token
        );
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public PublicBookingAccessToken executeForUpdate(
            UUID tenantId,
            UUID bookingId,
            String rawToken
    ) {

        validateRequest(
                tenantId,
                bookingId,
                rawToken
        );

        String hash = crypto.hashToken(rawToken);

        PublicBookingAccessToken token =
                repository.findForUpdate(
                        tenantId,
                        bookingId,
                        hash
                ).orElseThrow(this::unauthorized);

        // A referência temporal deve ser obtida somente
        // após a aquisição do bloqueio da credencial.
        return validateCredential(
                tenantId,
                bookingId,
                token
        );
    }

    private void validateRequest(
            UUID tenantId,
            UUID bookingId,
            String rawToken
    ) {

        if (tenantId == null
                || bookingId == null
                || !crypto.isValidFormat(rawToken)) {

            throw unauthorized();
        }
    }

    private PublicBookingAccessToken validateCredential(
            UUID tenantId,
            UUID bookingId,
            PublicBookingAccessToken token
    ) {

        if (!tenantId.equals(token.tenantId())
                || !bookingId.equals(token.bookingId())) {

            throw unauthorized();
        }

        if (!token.isActiveAt(databaseTime.now())) {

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
