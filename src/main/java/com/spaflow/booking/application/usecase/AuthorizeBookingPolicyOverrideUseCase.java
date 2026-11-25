package com.spaflow.booking.application.usecase;

import com.spaflow.booking.application.model.BookingPolicyOverride;
import com.spaflow.shared.security.PermissionAuthorizationService;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;

import java.util.UUID;

@Service
public class AuthorizeBookingPolicyOverrideUseCase {

    public static final String OVERRIDE_PERMISSION =
            "tenant.bookings.policy.override";

    private final PermissionAuthorizationService authorization;

    public AuthorizeBookingPolicyOverrideUseCase(
            PermissionAuthorizationService authorization
    ) {
        this.authorization = authorization;
    }

    public BookingPolicyOverride execute(
            Authentication authentication,
            UUID tenantId,
            boolean overrideRequested,
            String reason
    ) {
        if (!overrideRequested) {
            return BookingPolicyOverride.none();
        }

        if (tenantId == null) {
            throw new IllegalArgumentException(
                    "Tenant obrigatório."
            );
        }

        if (!authorization.can(
                authentication,
                OVERRIDE_PERMISSION,
                tenantId
        )) {
            throw new AccessDeniedException(
                    "Usuário não autorizado a aplicar exceções " +
                            "às políticas de agendamento."
            );
        }

        return BookingPolicyOverride.authorized(reason);
    }
}
