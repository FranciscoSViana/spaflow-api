package com.spaflow.booking.domain.model;

import java.util.Objects;
import java.util.UUID;

public record BookingActor(
        BookingActorType type,
        UUID userId,
        UUID customerId
) {

    public BookingActor {

        Objects.requireNonNull(type);

        switch (type) {

            case ADMIN_USER -> {

                Objects.requireNonNull(userId);

                if (customerId != null) {
                    throw new IllegalArgumentException(
                            "Ator administrativo inválido."
                    );
                }
            }

            case PUBLIC_CUSTOMER -> {

                Objects.requireNonNull(customerId);

                if (userId != null) {
                    throw new IllegalArgumentException(
                            "Ator público inválido."
                    );
                }
            }

            case SYSTEM, LEGACY_UNSPECIFIED -> {

                if (userId != null || customerId != null) {
                    throw new IllegalArgumentException(
                            "Ator sem identidade inválido."
                    );
                }
            }
        }
    }

    public static BookingActor admin(UUID userId) {

        return new BookingActor(
                BookingActorType.ADMIN_USER,
                userId,
                null
        );
    }

    public static BookingActor customer(UUID customerId) {

        return new BookingActor(
                BookingActorType.PUBLIC_CUSTOMER,
                null,
                customerId
        );
    }

    public static BookingActor system() {

        return new BookingActor(
                BookingActorType.SYSTEM,
                null,
                null
        );
    }

    public static BookingActor legacy(UUID changedBy) {

        return changedBy == null
                ? new BookingActor(
                BookingActorType.LEGACY_UNSPECIFIED,
                null,
                null
        )
                : admin(changedBy);
    }
}
