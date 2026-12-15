package com.spaflow.availability.adapter.in.web;

import com.spaflow.availability.adapter.in.web.dto.AvailabilityContextResponse;
import com.spaflow.shared.security.CurrentTenantProvider;
import com.spaflow.tenant.application.port.in.GetTenantUseCase;
import com.spaflow.tenant.domain.model.Tenant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;

import java.time.DateTimeException;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AvailabilityContextControllerTest {

    private static final UUID TENANT_A =
            UUID.fromString(
                    "11111111-1111-4111-8111-111111111111"
            );

    private static final UUID TENANT_B =
            UUID.fromString(
                    "22222222-2222-4222-8222-222222222222"
            );

    private CurrentTenantProvider currentTenant;

    private GetTenantUseCase getTenantUseCase;

    private AvailabilityContextController controller;

    @BeforeEach
    void setUp() {

        currentTenant = mock(CurrentTenantProvider.class);

        getTenantUseCase = mock(GetTenantUseCase.class);

        controller = new AvailabilityContextController(
                currentTenant,
                getTenantUseCase
        );
    }

    @Test
    void shouldReturnAuthenticatedTenantContext() {

        configureTenant(
                TENANT_A,
                "America/Sao_Paulo"
        );

        ResponseEntity<AvailabilityContextResponse> response =
                controller.get();

        assertEquals(
                HttpStatus.OK,
                response.getStatusCode()
        );

        assertNotNull(response.getBody());

        assertEquals(
                TENANT_A,
                response.getBody().tenantId()
        );

        assertEquals(
                "America/Sao_Paulo",
                response.getBody().timezone()
        );

        verify(getTenantUseCase).execute(TENANT_A);

        verifyNoMoreInteractions(getTenantUseCase);
    }

    @Test
    void shouldReturnNoStoreCacheControl() {

        configureTenant(
                TENANT_A,
                "America/Sao_Paulo"
        );

        var response = controller.get();

        assertEquals(
                "no-store",
                response.getHeaders().getCacheControl()
        );
    }

    @Test
    void shouldReturnContextFromSecondTenant() {

        configureTenant(
                TENANT_B,
                "America/Manaus"
        );

        var response = controller.get();

        assertNotNull(response.getBody());

        assertEquals(
                TENANT_B,
                response.getBody().tenantId()
        );

        assertEquals(
                "America/Manaus",
                response.getBody().timezone()
        );

        verify(getTenantUseCase).execute(TENANT_B);

        verify(getTenantUseCase, never()).execute(TENANT_A);
    }

    @Test
    void shouldRejectMissingAuthentication() {

        when(currentTenant.requireTenantId())
                .thenThrow(
                        new AuthenticationCredentialsNotFoundException(
                                "Authentication required"
                        )
                );

        assertThrows(
                AuthenticationCredentialsNotFoundException.class,
                controller::get
        );

        verifyNoInteractions(getTenantUseCase);
    }

    @Test
    void shouldRejectInconsistentTenant() {

        Tenant tenant = mock(Tenant.class);

        when(currentTenant.requireTenantId())
                .thenReturn(TENANT_A);

        when(getTenantUseCase.execute(TENANT_A))
                .thenReturn(tenant);

        when(tenant.getId())
                .thenReturn(TENANT_B);

        assertThrows(
                IllegalStateException.class,
                controller::get
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "America/Sao_Paulo",
            "America/Manaus",
            "America/Rio_Branco",
            "America/New_York",
            "Europe/Lisbon",
            "Asia/Kathmandu",
            "UTC"
    })
    void shouldAcceptValidTimezones(String timezone) {

        configureTenant(TENANT_A, timezone);

        var response = controller.get();

        assertNotNull(response.getBody());

        assertEquals(
                timezone,
                response.getBody().timezone()
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Invalid/Timezone",
            "America/Unknown",
            "GMT+99:00"
    })
    void shouldRejectInvalidTimezones(String timezone) {

        configureTenant(TENANT_A, timezone);

        assertThrows(
                DateTimeException.class,
                controller::get
        );
    }

    @Test
    void shouldRejectBlankTimezone() {

        configureTenant(TENANT_A, " ");

        assertThrows(
                IllegalArgumentException.class,
                controller::get
        );
    }

    @Test
    void shouldRejectNullTimezone() {

        configureTenant(TENANT_A, null);

        assertThrows(
                NullPointerException.class,
                controller::get
        );
    }

    @Test
    void shouldRejectNullTenantIdentifier() {

        assertThrows(
                NullPointerException.class,
                () -> new AvailabilityContextResponse(
                        null,
                        "America/Sao_Paulo"
                )
        );
    }

    private void configureTenant(
            UUID tenantId,
            String timezone
    ) {

        Tenant tenant = mock(Tenant.class);

        when(currentTenant.requireTenantId())
                .thenReturn(tenantId);

        when(getTenantUseCase.execute(tenantId))
                .thenReturn(tenant);

        when(tenant.getId())
                .thenReturn(tenantId);

        when(tenant.getTimezone())
                .thenReturn(timezone);
    }
}
