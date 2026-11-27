package com.spaflow.booking.application.usecase;

import com.spaflow.booking.application.model.BookingPolicyOverride;
import com.spaflow.booking.application.port.out.BookingIdempotencyPort;
import com.spaflow.booking.application.port.out.BookingRepositoryPort;
import com.spaflow.booking.domain.exception.BookingConflictException;
import com.spaflow.booking.domain.model.Booking;
import com.spaflow.shared.application.port.out.ScheduleLockPort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Objects;
import java.util.UUID;

@Service
public class CreateIdempotentBookingUseCase {

    private final BookingIdempotencyPort idempotency;
    private final BookingRepositoryPort repository;
    private final CreateBookingUseCase createBooking;
    private final ScheduleLockPort scheduleLock;

    public CreateIdempotentBookingUseCase(
            BookingIdempotencyPort idempotency,
            BookingRepositoryPort repository,
            CreateBookingUseCase createBooking, ScheduleLockPort scheduleLock
    ) {
        this.idempotency = idempotency;
        this.repository = repository;
        this.createBooking = createBooking;
        this.scheduleLock = scheduleLock;
    }

    public record Result(Booking booking, boolean replayed) {
    }

    @Transactional
    public Result execute(
            UUID tenantId,
            String key,
            UUID customerId,
            UUID professionalId,
            UUID serviceId,
            Instant start,
            String message,
            UUID actorId
    ) {
        return execute(
                tenantId,
                key,
                customerId,
                professionalId,
                serviceId,
                start,
                message,
                actorId,
                BookingPolicyOverride.none()
        );
    }

    @Transactional
    public Result execute(
            UUID tenantId,
            String key,
            UUID customerId,
            UUID professionalId,
            UUID serviceId,
            Instant start,
            String message,
            UUID actorId,
            BookingPolicyOverride override
    ) {
        Objects.requireNonNull(override, "Exceção administrativa obrigatória.");

        if (key == null || key.isBlank() || key.length() > 128) {
            throw new IllegalArgumentException(
                    "Idempotency-Key deve possuir entre 1 e 128 caracteres."
            );
        }

        String hash = fingerprint(
                customerId,
                professionalId,
                serviceId,
                start,
                message,
                override
        );

        Objects.requireNonNull(
                tenantId,
                "Tenant obrigatório."
        );

        // Adquirir o lock antes de modificar registros de idempotência.
        scheduleLock.acquire(tenantId);

        boolean claimed = idempotency.claim(
                tenantId,
                key,
                hash
        );

        if (!claimed) {
            var existing = idempotency.find(tenantId, key)
                    .orElseThrow(() -> new IllegalStateException(
                            "Registro de idempotência não encontrado."
                    ));

            if (!existing.requestHash().equals(hash)) {
                throw new BookingConflictException(
                        "Idempotency-Key já utilizada com dados diferentes."
                );
            }

            if (existing.bookingId() == null) {
                throw new IllegalStateException(
                        "Operação idempotente ainda não concluída."
                );
            }

            Booking booking = repository.findById(
                    tenantId, existing.bookingId()
            ).orElseThrow(() -> new IllegalStateException(
                    "Reserva vinculada à chave não encontrada."
            ));

            return new Result(booking, true);
        }

        Booking booking = createBooking.execute(
                tenantId,
                customerId,
                professionalId,
                serviceId,
                start,
                message,
                actorId,
                override
        );

        idempotency.complete(tenantId, key, booking.id());

        return new Result(booking, false);
    }

    @Transactional(readOnly = true)
    public Booking findExistingBooking(
            UUID tenantId,
            UUID bookingId
    ) {

        return repository.findById(
                tenantId,
                bookingId
        ).orElseThrow(() -> new IllegalStateException(
                "Agendamento idempotente não encontrado."
        ));
    }

    private String fingerprint(
            UUID customerId,
            UUID professionalId,
            UUID serviceId,
            Instant start,
            String message,
            BookingPolicyOverride override
    ) {
        Objects.requireNonNull(override, "Exceção administrativa obrigatória.");

        String canonical = String.join("\n",
                Objects.toString(customerId, ""),
                Objects.toString(professionalId, ""),
                Objects.toString(serviceId, ""),
                Objects.toString(start, ""),
                Objects.toString(message, "")
        );

        if (override.authorized()) {
            canonical += "\nBOOKING_OVERRIDE_V1\n"
                    + override.reason();
        }

        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(canonical.getBytes(StandardCharsets.UTF_8));

            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(
                    "SHA-256 indisponível.",
                    exception
            );
        }
    }
}
