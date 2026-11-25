package com.spaflow.booking.domain.model;

import com.spaflow.customer.domain.model.VerificationChannel;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record PublicBookingAccessVerification(
        UUID id,
        UUID tenantId,
        UUID bookingId,
        VerificationChannel channel,
        String codeHash,
        int attempts,
        int resendCount,
        Instant createdAt,
        Instant expiresAt,
        Instant lastSentAt,
        Instant verifiedAt,
        Instant consumedAt
) {

    public static final int MAX_ATTEMPTS = 5;

    public static final int MAX_RESENDS = 3;

    public PublicBookingAccessVerification {

        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(tenantId, "tenantId");
        Objects.requireNonNull(bookingId, "bookingId");
        Objects.requireNonNull(channel, "channel");
        Objects.requireNonNull(codeHash, "codeHash");
        Objects.requireNonNull(createdAt, "createdAt");
        Objects.requireNonNull(expiresAt, "expiresAt");
        Objects.requireNonNull(lastSentAt, "lastSentAt");

        if (!codeHash.matches("^[a-f0-9]{64}$")) {
            throw new IllegalArgumentException(
                    "Hash do código inválido."
            );
        }

        if (attempts < 0 || attempts > MAX_ATTEMPTS) {
            throw new IllegalArgumentException(
                    "Quantidade de tentativas inválida."
            );
        }

        if (resendCount < 0 || resendCount > MAX_RESENDS) {
            throw new IllegalArgumentException(
                    "Quantidade de reenvios inválida."
            );
        }

        if (!expiresAt.isAfter(createdAt)) {
            throw new IllegalArgumentException(
                    "Expiração inválida."
            );
        }

        if (lastSentAt.isBefore(createdAt)) {
            throw new IllegalArgumentException(
                    "Data de envio inválida."
            );
        }

        if (verifiedAt != null
                && verifiedAt.isBefore(createdAt)) {
            throw new IllegalArgumentException(
                    "Data de verificação inválida."
            );
        }

        if ((verifiedAt == null) != (consumedAt == null)) {
            throw new IllegalArgumentException(
                    "Verificação e consumo devem ser atômicos."
            );
        }

        if (consumedAt != null
                && consumedAt.isBefore(verifiedAt)) {
            throw new IllegalArgumentException(
                    "Data de consumo inválida."
            );
        }
    }

    public boolean isConsumed() {
        return consumedAt != null;
    }

    public boolean isExpiredAt(Instant now) {

        Objects.requireNonNull(now, "now");

        return !now.isBefore(expiresAt);
    }

    public boolean canVerifyAt(Instant now) {

        Objects.requireNonNull(now, "now");

        return !isConsumed()
                && verifiedAt == null
                && !now.isBefore(createdAt)
                && !isExpiredAt(now)
                && attempts < MAX_ATTEMPTS;
    }

    public boolean canResendAt(
            Instant now,
            Duration cooldown
    ) {

        Objects.requireNonNull(now, "now");
        Objects.requireNonNull(cooldown, "cooldown");

        if (cooldown.isNegative()) {
            throw new IllegalArgumentException(
                    "Intervalo de reenvio inválido."
            );
        }

        return !isConsumed()
                && verifiedAt == null
                && resendCount < MAX_RESENDS
                && !now.isBefore(
                lastSentAt.plus(cooldown)
        );
    }

    @Override
    public String toString() {

        return "PublicBookingAccessVerification[" +
                "id=" + id +
                ", tenantId=" + tenantId +
                ", bookingId=" + bookingId +
                ", channel=" + channel +
                ", attempts=" + attempts +
                ", resendCount=" + resendCount +
                ", expiresAt=" + expiresAt +
                ", consumed=" + isConsumed() +
                ", codeHash=[REDACTED]]";
    }
}
