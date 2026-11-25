package com.spaflow.booking.application.usecase;

import com.spaflow.booking.application.port.out.PublicBookingVerifiedContactRepositoryPort;
import com.spaflow.booking.application.port.out.PublicBookingVerifiedContactRepositoryPort.VerifiedContact;
import org.springframework.stereotype.Service;

import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

@Service
public class MatchPublicBookingVerifiedContactUseCase {

    private final PublicBookingVerifiedContactRepositoryPort repository;

    public MatchPublicBookingVerifiedContactUseCase(
            PublicBookingVerifiedContactRepositoryPort repository
    ) {
        this.repository = repository;
    }

    public Optional<VerifiedContact> execute(
            UUID tenantId,
            UUID bookingId,
            String submittedContact
    ) {

        if (tenantId == null
                || bookingId == null
                || submittedContact == null
                || submittedContact.isBlank()
                || submittedContact.length() > 254) {

            return Optional.empty();
        }

        return repository.find(
                tenantId,
                bookingId
        ).filter(contact ->
                matches(contact, submittedContact)
        );
    }

    private boolean matches(
            VerifiedContact contact,
            String submittedContact
    ) {

        String submitted = submittedContact.strip();

        return switch (contact.channel()) {

            case EMAIL -> {

                String normalized = submitted
                        .toLowerCase(Locale.ROOT);

                String original = contact.email()
                        .strip()
                        .toLowerCase(Locale.ROOT);

                yield original.equals(normalized);
            }

            case SMS -> {

                if (!submitted.matches(
                        "^\\+[1-9][0-9]{7,14}$"
                )) {
                    yield false;
                }

                yield contact.phone().equals(submitted);
            }
        };
    }
}
