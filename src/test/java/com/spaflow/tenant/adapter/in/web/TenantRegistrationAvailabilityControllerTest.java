package com.spaflow.tenant.adapter.in.web;

import com.spaflow.shared.adapter.in.web.ClientIpResolver;
import com.spaflow.shared.application.usecase.RateLimitService;
import com.spaflow.tenant.application.port.in.TenantRegistrationUseCase;
import com.spaflow.tenant.domain.model.TenantRegistrationData;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class TenantRegistrationAvailabilityControllerTest {

    private static final String BASE_URL =
            "/api/v1/onboarding/establishments";

    private final TenantRegistrationUseCase useCase =
            mock(TenantRegistrationUseCase.class);

    private final RateLimitService rateLimit =
            mock(RateLimitService.class);

    private final ClientIpResolver clientIpResolver =
            mock(ClientIpResolver.class);

    private MockMvc mvc;

    @BeforeEach
    void setUp() {

        when(clientIpResolver.resolve(any()))
                .thenReturn("127.0.0.1");

        mvc = MockMvcBuilders
                .standaloneSetup(
                        new TenantRegistrationController(
                                useCase,
                                rateLimit,
                                clientIpResolver
                        )
                )
                .build();
    }

    @Test
    void shouldReturnOpenRegistrationAvailability()
            throws Exception {

        when(useCase.availability())
                .thenReturn(
                        new TenantRegistrationUseCase
                                .RegistrationAvailability(
                                true,
                                "v1"
                        )
                );

        mvc.perform(
                        get(BASE_URL + "/availability")
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.open").value(true))
                .andExpect(jsonPath("$.termsVersion").value("v1"))
                .andExpect(
                        header().string(
                                HttpHeaders.CACHE_CONTROL,
                                "no-store"
                        )
                );
    }

    @Test
    void shouldReturnClosedRegistrationAvailability()
            throws Exception {

        when(useCase.availability())
                .thenReturn(
                        new TenantRegistrationUseCase
                                .RegistrationAvailability(
                                false,
                                "v2"
                        )
                );

        mvc.perform(
                        get(BASE_URL + "/availability")
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.open").value(false))
                .andExpect(jsonPath("$.termsVersion").value("v2"));
    }

    @Test
    void shouldReturnServiceUnavailableForClosedRegistration()
            throws Exception {

        when(useCase.register(
                any(UUID.class),
                any(TenantRegistrationData.class),
                eq(true)
        )).thenThrow(
                new TenantRegistrationUseCase
                        .RegistrationClosedException()
        );

        mvc.perform(
                        post(BASE_URL)
                                .header(
                                        "Idempotency-Key",
                                        UUID.randomUUID().toString()
                                )
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                                {
                                                  "establishmentName": "Spa Teste",
                                                  "requestedSlug": "spa-teste",
                                                  "segment": "SPA",
                                                  "ownerFullName": "Proprietario Teste",
                                                  "ownerEmail": "owner@example.com",
                                                  "phone": "+5511999999999",
                                                  "city": "Sao Paulo",
                                                  "state": "SP",
                                                  "timezone": "America/Sao_Paulo",
                                                  "termsVersion": "v1",
                                                  "termsAccepted": true,
                                                  "applicant": {
                                                    "type": "INDIVIDUAL"
                                                  }
                                                }
                                                """
                                )
                )
                .andExpect(status().isServiceUnavailable())
                .andExpect(
                        header().string(
                                HttpHeaders.CACHE_CONTROL,
                                "no-store"
                        )
                );
    }
}
