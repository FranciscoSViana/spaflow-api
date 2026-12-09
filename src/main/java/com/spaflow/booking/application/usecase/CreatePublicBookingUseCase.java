package com.spaflow.booking.application.usecase;

import com.spaflow.shared.domain.exception.PublicCatalogUnavailableException;

import com.spaflow.booking.application.model.BookingPolicyOverride;
import com.spaflow.booking.application.port.out.PublicBookingIdempotencyPort;
import com.spaflow.booking.domain.exception.BookingConflictException;
import com.spaflow.booking.domain.model.Booking;
import com.spaflow.customer.application.port.in.ManageCustomersUseCase;
import com.spaflow.customer.application.port.out.CustomerVerificationRepositoryPort;
import com.spaflow.customer.application.usecase.OtpCryptoService;
import com.spaflow.customer.application.usecase.ResolvePublicCustomerIdentityUseCase;
import com.spaflow.service.application.usecase.PublicCatalogApplicationService;
import com.spaflow.shared.application.port.out.ScheduleLockPort;
import com.spaflow.tenant.application.usecase.FindPublicTenantUseCase;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

@Service
public class CreatePublicBookingUseCase {

    private final FindPublicTenantUseCase tenantFinder;
    private final CustomerVerificationRepositoryPort verifications;
    private final OtpCryptoService crypto;
    private final ResolvePublicCustomerIdentityUseCase identityResolver;
    private final ManageCustomersUseCase customers;
    private final PublicCatalogApplicationService catalog;
    private final CreateIdempotentBookingUseCase createBooking;
    private final PublicBookingIdempotencyPort idempotency;
    private final ScheduleLockPort scheduleLock;

    public CreatePublicBookingUseCase(
            FindPublicTenantUseCase tenantFinder,
            CustomerVerificationRepositoryPort verifications,
            OtpCryptoService crypto,
            ResolvePublicCustomerIdentityUseCase identityResolver,
            ManageCustomersUseCase customers,
            PublicCatalogApplicationService catalog,
            CreateIdempotentBookingUseCase createBooking,
            PublicBookingIdempotencyPort idempotency, ScheduleLockPort scheduleLock
    ) {
        this.tenantFinder = tenantFinder;
        this.verifications = verifications;
        this.crypto = crypto;
        this.identityResolver = identityResolver;
        this.customers = customers;
        this.catalog = catalog;
        this.createBooking = createBooking;
        this.idempotency = idempotency;
        this.scheduleLock = scheduleLock;
    }

    public record Command(
            String verificationToken,
            UUID serviceId,
            UUID professionalId,
            Instant start,
            String customerMessage
    ) {

        @Override
        public String toString() {
            return "Command[" +
                    "verificationToken=[REDACTED]" +
                    ", serviceId=" + serviceId +
                    ", professionalId=" + professionalId +
                    ", start=" + start +
                    ", customerMessage=[REDACTED]" +
                    "]";
        }
    }

    public record Result(
            Booking booking,
            boolean replayed
    ) {
    }

    @Transactional
    public Result execute(
            String slug,
            UUID idempotencyKey,
            Command command
    ) {

        validateCommand(idempotencyKey, command);

        UUID tenantId = tenantFinder.execute(slug).id();

        String tokenHash = crypto.hashToken(
                command.verificationToken()
        );

        // 1. Validar a credencial sem bloquear a agenda.
        var preliminaryVerification = verifications
                .findByTokenHash(
                        tenantId,
                        tokenHash
                )
                .orElseThrow(this::invalidVerification);

        validateVerification(
                tenantId,
                preliminaryVerification,
                Instant.now()
        );

        // 2. Adquirir o lock transacional do tenant.
        scheduleLock.acquire(tenantId);

        // 3. Consultar novamente e bloquear a verificação.
        var verification = verifications
                .findByTokenHashForUpdate(
                        tenantId,
                        tokenHash
                )
                .orElseThrow(this::invalidVerification);

        // 4. Revalidar a credencial após a espera pelo lock.
        validateVerification(
                tenantId,
                verification,
                Instant.now()
        );

        String requestHash = fingerprint(
                verification.id(),
                command
        );

        var existing = idempotency.find(
                tenantId,
                idempotencyKey
        );

        if (existing.isPresent()) {

            var entry = existing.get();

            if (!entry.verificationId().equals(
                    verification.id()
            ) || !entry.requestHash().equals(requestHash)) {

                throw new BookingConflictException(
                        "Chave de idempotência já utilizada."
                );
            }

            if (verification.consumedAt() == null) {
                throw new IllegalStateException(
                        "Estado inconsistente da verificação."
                );
            }

            return replay(
                    tenantId,
                    entry
            );
        }

        if (verification.consumedAt() != null) {
            throw invalidVerification();
        }

        validatePublicCatalog(slug, command);

        var decision = identityResolver.execute(
                tenantId,
                verification
        );

        UUID customerId = switch (decision.type()) {

            case EXISTING_CUSTOMER -> decision.customerId();

            case NEW_CUSTOMER -> customers.create(
                    tenantId,
                    verification.fullName(),
                    verification.phone(),
                    verification.email(),
                    null
            ).getId();

            case CONFLICT -> throw new BookingConflictException(
                    "Não foi possível identificar " +
                            "o cadastro do cliente."
            );
        };

        Booking booking = createBooking.execute(
                tenantId,
                internalKey(verification.id()),
                customerId,
                command.professionalId(),
                command.serviceId(),
                command.start(),
                command.customerMessage(),
                null,
                BookingPolicyOverride.none()
        ).booking();

        boolean consumed = verifications.consumeToken(
                tenantId,
                tokenHash,
                Instant.now()
        );

        if (!consumed) {
            throw invalidVerification();
        }

        idempotency.save(
                tenantId,
                idempotencyKey,
                verification.id(),
                requestHash,
                booking.id()
        );

        return new Result(booking, false);
    }

    private void validateCommand(
            UUID idempotencyKey,
            Command command
    ) {

        if (idempotencyKey == null || command == null) {
            throw new IllegalArgumentException(
                    "Solicitação de agendamento inválida."
            );
        }

        if (command.verificationToken() == null
                || !command.verificationToken()
                .matches("^[A-Za-z0-9_-]{43}$")) {

            throw invalidVerification();
        }

        if (command.serviceId() == null
                || command.professionalId() == null
                || command.start() == null) {

            throw new IllegalArgumentException(
                    "Serviço, profissional e horário são obrigatórios."
            );
        }

        if (command.customerMessage() != null
                && command.customerMessage().length() > 1000) {

            throw new IllegalArgumentException(
                    "Mensagem do cliente excede o limite permitido."
            );
        }
    }

    private void validateVerification(
            UUID tenantId,
            CustomerVerificationRepositoryPort.Verification verification,
            Instant now
    ) {

        if (!tenantId.equals(verification.tenantId())
                || verification.channel() == null
                || verification.verifiedAt() == null
                || verification.verifiedAt().isAfter(now)
                || verification.tokenHash() == null
                || verification.tokenExpiresAt() == null
                || !verification.tokenExpiresAt().isAfter(now)) {

            throw invalidVerification();
        }
    }

    private void validatePublicCatalog(
            String slug,
            Command command
    ) {

        boolean serviceAvailable = catalog.listServices(slug)
                .stream()
                .anyMatch(service ->
                        service.id().equals(command.serviceId())
                );

        if (!serviceAvailable) {

            throw new PublicCatalogUnavailableException(
                    PublicCatalogUnavailableException.Reason.SERVICE_NOT_PUBLICLY_AVAILABLE
            );
        }

        boolean professionalAvailable = catalog.listProfessionals(
                        slug,
                        command.serviceId()
                )
                .stream()
                .anyMatch(professional ->
                        professional.id().equals(
                                command.professionalId()
                        )
                );

        if (!professionalAvailable) {

            throw new PublicCatalogUnavailableException(
                    PublicCatalogUnavailableException.Reason.PROFESSIONAL_NOT_PUBLICLY_AVAILABLE
            );
        }
    }

    private String fingerprint(
            UUID verificationId,
            Command command
    ) {

        String encodedMessage =
                command.customerMessage() == null
                        ? "-"
                        : Base64.getEncoder().encodeToString(
                        command.customerMessage()
                                .getBytes(StandardCharsets.UTF_8)
                );

        String payload = String.join(
                ":",
                "SPAFLOW_PUBLIC_BOOKING_V1",
                verificationId.toString(),
                command.serviceId().toString(),
                command.professionalId().toString(),
                command.start().toString(),
                encodedMessage
        );

        return crypto.hashToken(payload);
    }

    private String internalKey(UUID verificationId) {
        return "public-booking:" + verificationId;
    }

    private IllegalArgumentException invalidVerification() {
        return new IllegalArgumentException(
                "Verificação de cliente inválida ou expirada."
        );
    }

    private Result replay(
            UUID tenantId,
            PublicBookingIdempotencyPort.Entry entry
    ) {

        Booking booking = createBooking.findExistingBooking(
                tenantId,
                entry.bookingId()
        );

        return new Result(booking, true);
    }
}
