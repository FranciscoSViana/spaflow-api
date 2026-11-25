package com.spaflow.booking.application.usecase;

import com.spaflow.booking.application.model.BookingPolicyOverride;
import com.spaflow.shared.security.PermissionAuthorizationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthorizeBookingPolicyOverrideUseCaseTest {

    @Mock
    private PermissionAuthorizationService authorization;

    @Mock
    private Authentication authentication;

    private AuthorizeBookingPolicyOverrideUseCase useCase;

    private final UUID tenantId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        useCase = new AuthorizeBookingPolicyOverrideUseCase(
                authorization
        );
    }

    @Test
    void shouldReturnNoneWhenOverrideNotRequested() {

        BookingPolicyOverride result = useCase.execute(
                authentication,
                tenantId,
                false,
                null
        );

        assertFalse(result.authorized());
        assertNull(result.reason());

        verifyNoInteractions(authorization);
    }

    @Test
    void shouldAuthorizeOverrideWhenUserHasPermission() {

        when(authorization.can(
                authentication,
                "tenant.bookings.policy.override",
                tenantId
        )).thenReturn(true);

        BookingPolicyOverride result = useCase.execute(
                authentication,
                tenantId,
                true,
                "Cliente solicitou atendimento excepcional."
        );

        assertTrue(result.authorized());
        assertEquals(
                "Cliente solicitou atendimento excepcional.",
                result.reason()
        );
    }

    @Test
    void shouldRejectOverrideWithoutPermission() {

        when(authorization.can(
                authentication,
                "tenant.bookings.policy.override",
                tenantId
        )).thenReturn(false);

        assertThrows(
                AccessDeniedException.class,
                () -> useCase.execute(
                        authentication,
                        tenantId,
                        true,
                        "Solicitação administrativa"
                )
        );
    }

    @Test
    void shouldRejectOverrideWithoutReason() {
        when(authorization.can(
                authentication,
                "tenant.bookings.policy.override",
                tenantId
        )).thenReturn(true);

        assertThrows(
                IllegalArgumentException.class,
                () -> useCase.execute(
                        authentication,
                        tenantId,
                        true,
                        null
                )
        );
    }

    @Test
    void shouldRejectOverrideWithBlankReason() {

        when(authorization.can(
                authentication,
                "tenant.bookings.policy.override",
                tenantId
        )).thenReturn(true);

        assertThrows(
                IllegalArgumentException.class,
                () -> useCase.execute(
                        authentication,
                        tenantId,
                        true,
                        "   "
                )
        );
    }

    @Test
    void shouldRejectOverrideWithReasonLongerThan500Characters() {

        when(authorization.can(
                authentication,
                "tenant.bookings.policy.override",
                tenantId
        )).thenReturn(true);

        assertThrows(
                IllegalArgumentException.class,
                () -> useCase.execute(
                        authentication,
                        tenantId,
                        true,
                        "A".repeat(501)
                )
        );
    }
}
