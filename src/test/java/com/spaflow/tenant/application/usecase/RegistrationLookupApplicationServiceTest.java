package com.spaflow.tenant.application.usecase;

import com.spaflow.tenant.application.port.in.RegistrationLookupUseCase.Address;
import com.spaflow.tenant.application.port.in.RegistrationLookupUseCase.Company;
import com.spaflow.tenant.application.port.in.RegistrationLookupUseCase.FailureReason;
import com.spaflow.tenant.application.port.in.RegistrationLookupUseCase.LookupException;
import com.spaflow.tenant.application.port.out.RegistrationLookupProviderPort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class RegistrationLookupApplicationServiceTest {

    private RegistrationLookupProviderPort provider;

    private RegistrationLookupApplicationService service;

    @BeforeEach
    void setUp() {

        provider = mock(RegistrationLookupProviderPort.class);

        service = new RegistrationLookupApplicationService(provider);
    }

    @Test
    void shouldFindAddressUsingNormalizedCep() {

        Address address = new Address(
                "01001000",
                "Praça da Sé",
                null,
                null,
                "Sé",
                "São Paulo",
                "SP"
        );

        when(provider.findAddress("01001000"))
                .thenReturn(Optional.of(address));

        assertThat(service.findAddress("01001-000"))
                .isEqualTo(address);

        verify(provider).findAddress("01001000");
    }

    @Test
    void shouldRejectInvalidCepWithoutCallingProvider() {

        assertThatThrownBy(() -> service.findAddress("123"))
                .isInstanceOfSatisfying(
                        LookupException.class,
                        exception -> assertThat(exception.reason())
                                .isEqualTo(FailureReason.INVALID_INPUT)
                );

        verifyNoInteractions(provider);
    }

    @Test
    void shouldRejectUnknownCep() {

        when(provider.findAddress("99999999"))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.findAddress("99999999"))
                .isInstanceOfSatisfying(
                        LookupException.class,
                        exception -> assertThat(exception.reason())
                                .isEqualTo(FailureReason.NOT_FOUND)
                );
    }

    @Test
    void shouldFindCompanyUsingNormalizedCnpj() {

        Company company = new Company(
                "11222333000181",
                "Empresa de teste LTDA",
                "Spa de teste",
                "9602502",
                "ATIVA",
                null
        );

        when(provider.findCompany("11222333000181"))
                .thenReturn(Optional.of(company));

        assertThat(service.findCompany("11.222.333/0001-81"))
                .isEqualTo(company);
    }

    @Test
    void shouldSupportAlphanumericCnpj() {

        when(provider.findCompany("12ABC34501DE35"))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() ->
                service.findCompany("12.abc.345/01de-35")
        ).isInstanceOfSatisfying(
                LookupException.class,
                exception -> assertThat(exception.reason())
                        .isEqualTo(FailureReason.NOT_FOUND)
        );

        verify(provider).findCompany("12ABC34501DE35");
    }

    @Test
    void shouldRejectInvalidCnpjWithoutCallingProvider() {

        assertThatThrownBy(() -> service.findCompany("123"))
                .isInstanceOfSatisfying(
                        LookupException.class,
                        exception -> assertThat(exception.reason())
                                .isEqualTo(FailureReason.INVALID_INPUT)
                );

        verifyNoInteractions(provider);
    }

    @Test
    void shouldPropagateProviderUnavailability() {

        when(provider.findAddress("01001000"))
                .thenThrow(new LookupException(
                        FailureReason.UNAVAILABLE
                ));

        assertThatThrownBy(() -> service.findAddress("01001000"))
                .isInstanceOfSatisfying(
                        LookupException.class,
                        exception -> assertThat(exception.reason())
                                .isEqualTo(FailureReason.UNAVAILABLE)
                );
    }
}
