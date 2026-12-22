package com.spaflow.tenant.adapter.out.http;

import com.spaflow.tenant.application.port.in.RegistrationLookupUseCase.Address;
import com.spaflow.tenant.application.port.in.RegistrationLookupUseCase.Company;
import com.spaflow.tenant.application.port.in.RegistrationLookupUseCase.FailureReason;
import com.spaflow.tenant.application.port.in.RegistrationLookupUseCase.LookupException;
import com.spaflow.tenant.application.port.out.RegistrationLookupProviderPort;
import com.spaflow.tenant.domain.model.RegistrationDocumentValidator;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.util.Optional;

@Component
public class BrazilRegistrationLookupHttpAdapter
        implements RegistrationLookupProviderPort {

    private static final String CEP_URL =
            "https://viacep.com.br/ws/";

    private static final String CNPJ_URL =
            "https://brasilapi.com.br/api/cnpj/v1/";

    private static final int MAX_RESPONSE_BYTES =
            256 * 1024;

    private final ObjectMapper mapper;

    private final RestClient client;

    @Autowired
    public BrazilRegistrationLookupHttpAdapter(
            ObjectMapper mapper
    ) {

        this(mapper, createClient());
    }

    BrazilRegistrationLookupHttpAdapter(
            ObjectMapper mapper,
            RestClient client
    ) {

        this.mapper = mapper;
        this.client = client;
    }

    private static RestClient createClient() {

        SimpleClientHttpRequestFactory factory =
                new SimpleClientHttpRequestFactory() {

                    @Override
                    protected void prepareConnection(
                            HttpURLConnection connection,
                            String httpMethod
                    ) throws IOException {

                        super.prepareConnection(
                                connection,
                                httpMethod
                        );

                        connection.setInstanceFollowRedirects(false);
                    }
                };

        factory.setConnectTimeout(2000);
        factory.setReadTimeout(4000);

        return RestClient.builder()
                .requestFactory(factory)
                .build();
    }

    @Override
    public Optional<Address> findAddress(
            String normalizedCep
    ) {

        String cep = RegistrationDocumentValidator
                .normalizeCep(normalizedCep);

        return fetch(CEP_URL + cep + "/json/")
                .flatMap(json -> {

                    JsonNode error = json.get("erro");

                    if (error != null && (
                            error.asBoolean()
                                    || "true".equalsIgnoreCase(
                                    error.stringValue()
                            )
                    )) {

                        return Optional.empty();
                    }

                    String returnedCep = text(json, "cep", 9);

                    if (!cep.equals(safeCep(returnedCep))) {

                        throw unavailable();
                    }

                    return Optional.of(new Address(
                            cep,
                            text(json, "logradouro", 250),
                            null,
                            null,
                            text(json, "bairro", 100),
                            requiredText(json, "localidade", 100),
                            requiredText(json, "uf", 2)
                    ));
                });
    }

    @Override
    public Optional<Company> findCompany(
            String normalizedCnpj
    ) {

        String cnpj = RegistrationDocumentValidator
                .normalizeCnpj(normalizedCnpj);

        return fetch(CNPJ_URL + cnpj)
                .map(json -> {

                    String returnedCnpj = text(
                            json,
                            "cnpj",
                            18
                    );

                    if (!cnpj.equals(safeCnpj(returnedCnpj))) {

                        throw unavailable();
                    }

                    Address address = new Address(
                            safeCep(text(json, "cep", 9)),
                            text(json, "logradouro", 250),
                            text(json, "numero", 30),
                            text(json, "complemento", 150),
                            text(json, "bairro", 100),
                            text(json, "municipio", 100),
                            text(json, "uf", 2)
                    );

                    return new Company(
                            cnpj,
                            requiredText(json, "razao_social", 250),
                            text(json, "nome_fantasia", 250),
                            cnaeCode(json),
                            text(
                                    json,
                                    "descricao_situacao_cadastral",
                                    100
                            ),
                            address
                    );
                });
    }

    private Optional<JsonNode> fetch(String url) {

        try {

            return client.get()
                    .uri(URI.create(url))
                    .accept(MediaType.APPLICATION_JSON)
                    .exchange((request, response) -> {

                        int status =
                                response.getStatusCode().value();

                        if (status == 404) {
                            return Optional.empty();
                        }

                        if (status != 200) {
                            throw unavailable();
                        }

                        try (InputStream body = response.getBody()) {

                            byte[] content = body.readNBytes(
                                    MAX_RESPONSE_BYTES + 1
                            );

                            if (content.length == 0
                                    || content.length > MAX_RESPONSE_BYTES) {

                                throw unavailable();
                            }

                            JsonNode json = mapper.readTree(content);

                            if (json == null || !json.isObject()) {

                                throw unavailable();
                            }

                            return Optional.of(json);
                        }
                    });

        } catch (LookupException exception) {

            throw exception;

        } catch (RuntimeException exception) {

            // Não expor informações ou respostas do provedor externo.
            throw unavailable();
        }
    }

    private static String text(
            JsonNode json,
            String field,
            int maximumLength
    ) {

        JsonNode node = json.get(field);

        if (node == null || !node.isString()) {
            return null;
        }

        String value = node.stringValue().trim();

        if (value.isEmpty()
                || value.length() > maximumLength
                || value.chars().anyMatch(Character::isISOControl)) {

            return null;
        }

        return value;
    }

    private static String requiredText(
            JsonNode json,
            String field,
            int maximumLength
    ) {

        String value = text(json, field, maximumLength);

        if (value == null) {
            throw unavailable();
        }

        return value;
    }

    private static String safeCep(String value) {

        try {

            return RegistrationDocumentValidator.normalizeCep(value);

        } catch (IllegalArgumentException exception) {

            return null;
        }
    }

    private static String safeCnpj(String value) {

        try {

            return RegistrationDocumentValidator.normalizeCnpj(value);

        } catch (IllegalArgumentException exception) {

            return null;
        }
    }

    private static String cnaeCode(JsonNode json) {

        JsonNode node = json.get("cnae_fiscal");

        if (node == null) {
            return null;
        }

        String value;

        if (node.isIntegralNumber()) {

            value = String.valueOf(node.longValue());

        } else if (node.isString()) {

            value = node.stringValue();

        } else {

            return null;
        }

        return value.matches("[0-9]{7}") ? value : null;
    }

    private static LookupException unavailable() {

        return new LookupException(
                FailureReason.UNAVAILABLE
        );
    }
}
