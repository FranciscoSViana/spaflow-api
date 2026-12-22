package com.spaflow.tenant.adapter.in.web;

import com.spaflow.shared.adapter.in.web.ClientIpResolver;
import com.spaflow.shared.application.usecase.RateLimitService;
import com.spaflow.tenant.application.port.in.TenantRegistrationManagementUseCase;
import com.spaflow.tenant.application.port.in.TenantRegistrationManagementUseCase.FailureReason;
import com.spaflow.tenant.application.port.in.TenantRegistrationManagementUseCase.ManagementException;
import com.spaflow.tenant.application.port.in.TenantRegistrationManagementUseCase.Page;
import com.spaflow.tenant.application.port.in.TenantRegistrationManagementUseCase.Registration;
import com.spaflow.tenant.domain.model.TenantRegistrationStatus;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.ResponseEntity;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TenantRegistrationManagementControllerF9Test {

    private final TenantRegistrationManagementUseCase service =
            mock(TenantRegistrationManagementUseCase.class);

    private final RateLimitService rateLimit =
            mock(RateLimitService.class);

    private final ClientIpResolver clientIp =
            mock(ClientIpResolver.class);

    private final TenantRegistrationManagementController controller =
            new TenantRegistrationManagementController(
                    service,
                    rateLimit,
                    clientIp
            );

    private final UUID registrationId =
            UUID.randomUUID();

    @Test
    void shouldListPendingRegistrationsWithoutCaching() {

        var registration = mock(Registration.class);

        var page = new Page(
                List.of(registration),
                0,
                20,
                1
        );

        when(service.list(
                TenantRegistrationStatus.PENDING_REVIEW,
                0,
                20
        )).thenReturn(page);

        var response = controller.list(
                TenantRegistrationStatus.PENDING_REVIEW,
                0,
                20
        );

        assertNoStore(response);
        assertSame(page, response.getBody());

        verify(service).list(
                TenantRegistrationStatus.PENDING_REVIEW,
                0,
                20
        );
    }

    @Test
    void shouldListWithoutStatusFilter() {

        var page = new Page(
                List.of(),
                2,
                10,
                0
        );

        when(service.list(null, 2, 10))
                .thenReturn(page);

        var response = controller.list(null, 2, 10);

        assertNoStore(response);
        assertSame(page, response.getBody());

        verify(service).list(null, 2, 10);
    }

    @Test
    void shouldFindRegistration() {

        var registration = mock(Registration.class);

        when(service.find(registrationId))
                .thenReturn(registration);

        var response = controller.find(registrationId);

        assertNoStore(response);

        assertSame(
                registration,
                response.getBody()
        );

        verify(service).find(registrationId);
    }

    @Test
    void shouldApproveRegistration() {

        var registration = mock(Registration.class);

        when(service.approve(registrationId))
                .thenReturn(registration);

        var response = controller.approve(registrationId);

        assertNoStore(response);

        assertSame(
                registration,
                response.getBody()
        );

        verify(service).approve(registrationId);
    }

    @Test
    void shouldRejectRegistrationWithReason() {

        String reason = "Dados comerciais inconsistentes.";

        var registration = mock(Registration.class);

        when(service.reject(registrationId, reason))
                .thenReturn(registration);

        var response = controller.reject(
                registrationId,
                new TenantRegistrationManagementController.RejectRequest(
                        reason
                )
        );

        assertNoStore(response);

        assertSame(
                registration,
                response.getBody()
        );

        verify(service).reject(registrationId, reason);
    }

    @Test
    void shouldAcceptInvitationResend() {

        var response =
                controller.resendInvitation(registrationId);

        assertEquals(
                202,
                response.getStatusCode().value()
        );

        assertNull(response.getBody());

        verify(service).resendInvitation(registrationId);
    }

    @Test
    void shouldEnforceAllRateLimitsBeforeOwnerActivation() {

        var request = mock(HttpServletRequest.class);

        String token = "a".repeat(43);
        String password = "Test-Only-Password-2026!";

        when(clientIp.resolve(request))
                .thenReturn("192.0.2.10");

        var payload =
                new TenantRegistrationManagementController.ActivateOwnerRequest(
                        registrationId,
                        token,
                        password
                );

        var response = controller.activateOwner(
                payload,
                request
        );

        assertEquals(
                204,
                response.getStatusCode().value()
        );

        assertNull(response.getBody());

        var ordered = inOrder(rateLimit, service);

        ordered.verify(rateLimit).enforce(
                "ONBOARDING_ACTIVATE_IP",
                "192.0.2.10"
        );

        ordered.verify(rateLimit).enforce(
                "ONBOARDING_ACTIVATE_REGISTRATION",
                registrationId.toString()
        );

        ordered.verify(rateLimit).enforce(
                "ONBOARDING_ACTIVATE_GLOBAL",
                "GLOBAL"
        );

        ordered.verify(service).activateOwner(
                registrationId,
                token,
                password
        );
    }

    @Test
    void shouldNotActivateOwnerWhenRateLimitingFails() {

        var request = mock(HttpServletRequest.class);

        when(clientIp.resolve(request))
                .thenReturn("192.0.2.10");

        doThrow(new IllegalStateException("Rate limit unavailable"))
                .when(rateLimit)
                .enforce(
                        "ONBOARDING_ACTIVATE_IP",
                        "192.0.2.10"
                );

        var payload =
                new TenantRegistrationManagementController.ActivateOwnerRequest(
                        registrationId,
                        "a".repeat(43),
                        "Test-Only-Password-2026!"
                );

        assertThrows(
                IllegalStateException.class,
                () -> controller.activateOwner(payload, request)
        );

        verifyNoInteractions(service);
    }

    @ParameterizedTest
    @CsvSource({
            "NOT_FOUND,404",
            "INVALID_STATE,409",
            "INVITATION_UNAVAILABLE,409",
            "INVALID_ACTIVATION,400"
    })
    void shouldMapManagementExceptions(
            FailureReason reason,
            int expectedStatus
    ) {

        var exception = new ManagementException(
                reason,
                "Operacao indisponivel."
        );

        var response =
                controller.handleManagementException(exception);

        assertEquals(
                expectedStatus,
                response.getStatusCode().value()
        );

        assertEquals(
                "no-store",
                response.getHeaders().getCacheControl()
        );

        var problem = response.getBody();

        assertNotNull(problem);

        assertEquals(expectedStatus, problem.getStatus());

        assertEquals(
                "Operacao indisponivel.",
                problem.getDetail()
        );
    }

    @Test
    void shouldRedactActivationCredentials() {

        String token = "a".repeat(43);
        String password = "Test-Only-Password-2026!";

        var payload =
                new TenantRegistrationManagementController.ActivateOwnerRequest(
                        registrationId,
                        token,
                        password
                );

        assertEquals(
                "ActivateOwnerRequest[credentials=REDACTED]",
                payload.toString()
        );

        assertFalse(payload.toString().contains(token));
        assertFalse(payload.toString().contains(password));
    }

    private void assertNoStore(ResponseEntity<?> response) {

        assertEquals(
                200,
                response.getStatusCode().value()
        );

        assertEquals(
                "no-store",
                response.getHeaders().getCacheControl()
        );
    }
}
