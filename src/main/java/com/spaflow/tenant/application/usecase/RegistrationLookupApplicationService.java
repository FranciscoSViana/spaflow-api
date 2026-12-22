package com.spaflow.tenant.application.usecase;

import com.spaflow.tenant.application.port.in.RegistrationLookupUseCase;
import com.spaflow.tenant.application.port.out.RegistrationLookupProviderPort;
import com.spaflow.tenant.domain.model.RegistrationDocumentValidator;
import org.springframework.stereotype.Service;

@Service
public class RegistrationLookupApplicationService
        implements RegistrationLookupUseCase {

    private final RegistrationLookupProviderPort provider;

    public RegistrationLookupApplicationService(
            RegistrationLookupProviderPort provider
    ) {

        this.provider = provider;
    }

    @Override
    public Address findAddress(String cep) {

        String normalizedCep;

        try {

            normalizedCep =
                    RegistrationDocumentValidator.normalizeCep(cep);

        } catch (IllegalArgumentException exception) {

            throw new LookupException(
                    FailureReason.INVALID_INPUT
            );
        }

        return provider.findAddress(normalizedCep)
                .orElseThrow(() -> new LookupException(
                        FailureReason.NOT_FOUND
                ));
    }

    @Override
    public Company findCompany(String cnpj) {

        String normalizedCnpj;

        try {

            normalizedCnpj =
                    RegistrationDocumentValidator.normalizeCnpj(cnpj);

        } catch (IllegalArgumentException exception) {

            throw new LookupException(
                    FailureReason.INVALID_INPUT
            );
        }

        return provider.findCompany(normalizedCnpj)
                .orElseThrow(() -> new LookupException(
                        FailureReason.NOT_FOUND
                ));
    }
}
