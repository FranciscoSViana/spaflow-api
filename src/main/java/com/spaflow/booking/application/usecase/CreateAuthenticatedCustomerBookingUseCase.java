package com.spaflow.booking.application.usecase;

import com.spaflow.booking.application.model.BookingPolicyOverride;
import com.spaflow.customer.application.port.in.ResolveAuthenticatedCustomerUseCase;
import com.spaflow.service.application.port.out.PublicCatalogQueryPort;
import com.spaflow.shared.application.port.out.ScheduleLockPort;
import com.spaflow.shared.domain.exception.PublicCatalogUnavailableException;
import com.spaflow.tenant.application.usecase.FindPublicTenantUseCase;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Service
public class CreateAuthenticatedCustomerBookingUseCase {

    private final FindPublicTenantUseCase tenantFinder;

    private final PublicCatalogQueryPort catalog;

    private final ResolveAuthenticatedCustomerUseCase customers;

    private final CreateIdempotentBookingUseCase createBooking;

    private final ScheduleLockPort scheduleLock;

    public CreateAuthenticatedCustomerBookingUseCase(
            FindPublicTenantUseCase tenantFinder,
            PublicCatalogQueryPort catalog,
            ResolveAuthenticatedCustomerUseCase customers,
            CreateIdempotentBookingUseCase createBooking,
            ScheduleLockPort scheduleLock
    ) {

        this.tenantFinder = tenantFinder;
        this.catalog = catalog;
        this.customers = customers;
        this.createBooking = createBooking;
        this.scheduleLock = scheduleLock;
    }

    public record Command(
            UUID serviceId,
            UUID professionalId,
            Instant start,
            String phone,
            String customerMessage
    ) {

        @Override
        public String toString() {

            return "Command["
                    + "serviceId=" + serviceId
                    + ", professionalId=" + professionalId
                    + ", start=" + start
                    + ", phone=[REDACTED]"
                    + ", customerMessage=[REDACTED]"
                    + "]";
        }
    }

    @Transactional
    public CreateIdempotentBookingUseCase.Result execute(
            UUID userId,
            String slug,
            UUID idempotencyKey,
            Command command
    ) {

        validate(userId, idempotencyKey, command);

        UUID tenantId = tenantFinder.execute(slug).id();

        // Preservar a ordem de bloqueio utilizada
        // pelo agendamento público existente.

        scheduleLock.acquire(tenantId);

        // Revalidar a disponibilidade pública após o bloqueio.

        UUID currentTenantId =
                tenantFinder.execute(slug).id();

        if (!tenantId.equals(currentTenantId)) {

            throw new IllegalStateException(
                    "Estabelecimento alterado durante a operação."
            );
        }

        validateCatalog(tenantId, command);

        UUID customerId = customers.resolve(
                userId,
                tenantId,
                command.phone()
        );

        // Namespace separado por conta global.
        // Impede colisão direta entre chaves CUSTOMER distintas.

        String internalKey =
                "customer-booking:"
                        + userId
                        + ":"
                        + idempotencyKey;

        return createBooking.execute(
                tenantId,
                internalKey,
                customerId,
                command.professionalId(),
                command.serviceId(),
                command.start(),
                command.customerMessage(),

                // Não registrar o CUSTOMER como administrador.
                null,

                // Clientes nunca possuem exceção administrativa.
                BookingPolicyOverride.none()
        );
    }

    private void validate(
            UUID userId,
            UUID key,
            Command command
    ) {

        Objects.requireNonNull(
                userId,
                "Identidade CUSTOMER obrigatória."
        );

        if (key == null
                || command == null
                || command.serviceId() == null
                || command.professionalId() == null
                || command.start() == null) {

            throw new IllegalArgumentException(
                    "Solicitação de agendamento inválida."
            );
        }

        if (command.phone() != null
                && command.phone().length() > 30) {

            throw new IllegalArgumentException(
                    "Telefone inválido."
            );
        }

        if (command.customerMessage() != null
                && command.customerMessage().length() > 1000) {

            throw new IllegalArgumentException(
                    "Mensagem do cliente excede o limite permitido."
            );
        }
    }

    private void validateCatalog(
            UUID tenantId,
            Command command
    ) {

        boolean serviceAvailable =
                catalog.findServices(tenantId)
                        .stream()
                        .anyMatch(service ->
                                service.id().equals(
                                        command.serviceId()
                                )
                        );

        if (!serviceAvailable) {

            throw new PublicCatalogUnavailableException(
                    PublicCatalogUnavailableException.Reason
                            .SERVICE_NOT_PUBLICLY_AVAILABLE
            );
        }

        boolean professionalAvailable =
                catalog.findProfessionals(
                                tenantId,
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
                    PublicCatalogUnavailableException.Reason
                            .PROFESSIONAL_NOT_PUBLICLY_AVAILABLE
            );
        }
    }
}
