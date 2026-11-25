package com.spaflow.booking.application.model;

public record BookingPolicyOverride(
        boolean authorized,
        String reason
) {

    public BookingPolicyOverride {

        if (authorized) {
            if (reason == null || reason.isBlank()) {
                throw new IllegalArgumentException(
                        "Justificativa obrigatória para exceção administrativa."
                );
            }

            reason = reason.trim();

            if (reason.length() > 500) {
                throw new IllegalArgumentException(
                        "A justificativa deve ter no máximo 500 caracteres."
                );
            }
        }
    }

    public static BookingPolicyOverride none() {
        return new BookingPolicyOverride(false, null);
    }

    public static BookingPolicyOverride authorized(String reason) {
        return new BookingPolicyOverride(true, reason);
    }

    public boolean shouldBypassAdvanceRules() {
        return authorized;
    }
}
