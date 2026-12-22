package com.spaflow.tenant.adapter.in.web;

import com.spaflow.shared.adapter.in.web.ClientIpResolver;
import com.spaflow.shared.application.usecase.RateLimitService;
import com.spaflow.tenant.application.port.in.RegistrationLookupUseCase;
import com.spaflow.tenant.application.port.in.RegistrationLookupUseCase.Address;
import com.spaflow.tenant.application.port.in.RegistrationLookupUseCase.Company;
import com.spaflow.tenant.application.port.in.RegistrationLookupUseCase.FailureReason;
import com.spaflow.tenant.application.port.in.RegistrationLookupUseCase.LookupException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class RegistrationLookupControllerTest {

    private RegistrationLookupUseCase service;

    private RateLimitService rateLimit;

    private ClientIpResolver clientIp;

    private RegistrationLookupController controller;

    private MockHttpServletRequest request;

    @BeforeEach
    void setUp() {

        service = mock(RegistrationLookupUseCase.class);
        rateLimit = mock(RateLimitService.class);
        clientIp = mock(ClientIpResolver.class);

        controller = new RegistrationLookupController(
                service,
                rateLimit,
                clientIp
        );

        request = new MockHttpServletRequest();

        when(clientIp.resolve(request))
                .thenReturn("127.0.0.1");
    }

    @Test
    void shouldReturnAddressWithoutCaching() {

        Address address = new Address(
                "01001000",
                "Praça da Sé",
                null,
                null,
                "Sé",
                "São Paulo",
                "SP"
        );

        when(service.findAddress("01001000"))
                .thenReturn(address);

        var response = controller.findAddress(
                "01001000",
                request
        );

        assertThat(response.getStatusCode().value())
                .isEqualTo(200);

        assertThat(response.getBody())
                .isEqualTo(address);

        assertThat(response.getHeaders().getCacheControl())
                .isEqualTo("no-store");

        verify(rateLimit).enforce(
                "ONBOARDING_LOOKUP_IP",
                "127.0.0.1"
        );

        verify(rateLimit).enforce(
                "ONBOARDING_LOOKUP_GLOBAL",
                "GLOBAL"
        );
    }

    @Test
    void shouldReturnCompanyWithoutCaching() {

        Company company = new Company(
                "11222333000181",
                "Empresa de teste LTDA",
                "Spa de teste",
                "9602502",
                "ATIVA",
                null
        );

        when(service.findCompany("11222333000181"))
                .thenReturn(company);

        var response = controller.findCompany(
                "11222333000181",
                request
        );

        assertThat(response.getStatusCode().value())
                .isEqualTo(200);

        assertThat(response.getBody()).isEqualTo(company);

        assertThat(response.getHeaders().getCacheControl())
                .isEqualTo("no-store");

        verify(rateLimit).enforce(
                "ONBOARDING_LOOKUP_IP",
                "127.0.0.1"
        );

        verify(rateLimit).enforce(
                "ONBOARDING_LOOKUP_GLOBAL",
                "GLOBAL"
        );
    }

    @ParameterizedTest
    @CsvSource({
            "INVALID_INPUT,400",
            "NOT_FOUND,404",
            "UNAVAILABLE,503"
    })
    void shouldMapLookupException(
            FailureReason reason,
            int expectedStatus
    ) {

        var response = controller.handleLookupException(
                new LookupException(reason)
        );

        assertThat(response.getStatusCode().value())
                .isEqualTo(expectedStatus);

        assertThat(response.getBody()).isNotNull();

        assertThat(response.getBody().getStatus())
                .isEqualTo(expectedStatus);

        assertThat(response.getHeaders().getCacheControl())
                .isEqualTo("no-store");
    }
}
