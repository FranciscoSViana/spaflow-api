package com.spaflow.tenant.application.port.in;

public interface RegistrationLookupUseCase {

    Address findAddress(String cep);

    Company findCompany(String cnpj);

    record Address(
            String postalCode,
            String addressLine,
            String addressNumber,
            String addressComplement,
            String neighborhood,
            String city,
            String state
    ) {
    }

    record Company(
            String cnpj,
            String legalName,
            String tradeName,
            String cnaeCode,
            String cadastralStatus,
            Address registeredAddress
    ) {
    }

    enum FailureReason {

        INVALID_INPUT,
        NOT_FOUND,
        UNAVAILABLE
    }

    final class LookupException extends RuntimeException {

        private static final long serialVersionUID = 1L;

        private final FailureReason reason;

        public LookupException(FailureReason reason) {

            super(switch (reason) {

                case INVALID_INPUT -> "Documento ou código postal inválido.";

                case NOT_FOUND -> "Informações cadastrais não encontradas.";

                case UNAVAILABLE -> "Serviço de consulta temporariamente indisponível.";
            });

            this.reason = reason;
        }

        public FailureReason reason() {

            return reason;
        }
    }
}
