package com.spaflow.booking.domain.model;

import com.spaflow.customer.domain.model.VerificationChannel;

import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

public record PublicBookingAccessContact(
        VerificationChannel channel,
        String destination
) {

    private static final Pattern EMAIL =
            Pattern.compile(
                    "^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$"
            );

    private static final Pattern PHONE =
            Pattern.compile(
                    "^\\+[1-9][0-9]{7,14}$"
            );

    public PublicBookingAccessContact {

        Objects.requireNonNull(channel);

        Objects.requireNonNull(destination);

        if (destination.length() > 254) {
            throw invalidContact();
        }

        destination = destination.strip();

        switch (channel) {

            case EMAIL -> {

                destination = destination.toLowerCase(
                        Locale.ROOT
                );

                if (!EMAIL.matcher(destination).matches()) {
                    throw invalidContact();
                }
            }

            case SMS -> {

                if (!PHONE.matcher(destination).matches()) {
                    throw invalidContact();
                }
            }
        }
    }

    public static PublicBookingAccessContact parse(
            String submittedContact
    ) {

        if (submittedContact == null
                || submittedContact.isBlank()
                || submittedContact.length() > 254) {

            throw invalidContact();
        }

        String normalized = submittedContact.strip();

        if (normalized.contains("@")) {

            return new PublicBookingAccessContact(
                    VerificationChannel.EMAIL,
                    normalized
            );
        }

        return new PublicBookingAccessContact(
                VerificationChannel.SMS,
                normalized
        );
    }

    private static IllegalArgumentException invalidContact() {

        return new IllegalArgumentException(
                "Contato inválido."
        );
    }

    @Override
    public String toString() {

        return "PublicBookingAccessContact[" +
                "channel=" + channel +
                ", destination=REDACTED]";
    }
}
