package com.spaflow.tenant.application.port.out;

import com.spaflow.tenant.application.port.in.RegistrationLookupUseCase.Address;
import com.spaflow.tenant.application.port.in.RegistrationLookupUseCase.Company;

import java.util.Optional;

public interface RegistrationLookupProviderPort {

    Optional<Address> findAddress(String normalizedCep);

    Optional<Company> findCompany(String normalizedCnpj);
}
