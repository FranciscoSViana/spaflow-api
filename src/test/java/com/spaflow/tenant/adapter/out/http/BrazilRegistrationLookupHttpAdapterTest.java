package com.spaflow.tenant.adapter.out.http;

import com.spaflow.tenant.application.port.in.RegistrationLookupUseCase.FailureReason;
import com.spaflow.tenant.application.port.in.RegistrationLookupUseCase.LookupException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class BrazilRegistrationLookupHttpAdapterTest {

    private static final String CEP_URL =
            "https://viacep.com.br/ws/01001000/json/";

    private static final String CNPJ_URL =
            "https://brasilapi.com.br/api/cnpj/v1/11222333000181";

    private MockRestServiceServer server;

    private BrazilRegistrationLookupHttpAdapter adapter;

    @BeforeEach
    void setUp() {

        RestClient.Builder builder = RestClient.builder();

        server = MockRestServiceServer.bindTo(builder)
                .build();

        adapter = new BrazilRegistrationLookupHttpAdapter(
                new JsonMapper(),
                builder.build()
        );
    }

    @Test
    void shouldMapViaCepResponse() {

        server.expect(requestTo(CEP_URL))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("""
                        {
                          "cep": "01001-000",
                          "logradouro": "Praça da Sé",
                          "complemento": "lado ímpar",
                          "bairro": "Sé",
                          "localidade": "São Paulo",
                          "uf": "SP"
                        }
                        """, MediaType.APPLICATION_JSON));

        var address = adapter.findAddress("01001000")
                .orElseThrow();

        assertThat(address.postalCode()).isEqualTo("01001000");
        assertThat(address.city()).isEqualTo("São Paulo");
        assertThat(address.state()).isEqualTo("SP");
        assertThat(address.addressLine()).isEqualTo("Praça da Sé");
        assertThat(address.addressNumber()).isNull();
        assertThat(address.addressComplement()).isNull();

        server.verify();
    }

    @Test
    void shouldHandleUnknownCep() {

        server.expect(requestTo(CEP_URL))
                .andRespond(withSuccess("""
                        {"erro": true}
                        """, MediaType.APPLICATION_JSON));

        assertThat(adapter.findAddress("01001000"))
                .isEmpty();

        server.verify();
    }

    @Test
    void shouldHandleStringBasedCepError() {

        server.expect(requestTo(CEP_URL))
                .andRespond(withSuccess("""
                        {"erro": "true"}
                        """, MediaType.APPLICATION_JSON));

        assertThat(adapter.findAddress("01001000"))
                .isEmpty();

        server.verify();
    }

    @Test
    void shouldMapCompanyResponse() {

        server.expect(requestTo(CNPJ_URL))
                .andRespond(withSuccess("""
                        {
                          "cnpj": "11222333000181",
                          "razao_social": "Empresa de Teste LTDA",
                          "nome_fantasia": "Spa de Teste",
                          "cnae_fiscal": 9602502,
                          "descricao_situacao_cadastral": "ATIVA",
                          "cep": "01001000",
                          "logradouro": "Rua de teste",
                          "numero": "100",
                          "bairro": "Centro",
                          "municipio": "São Paulo",
                          "uf": "SP"
                        }
                        """, MediaType.APPLICATION_JSON));

        var company = adapter.findCompany("11222333000181")
                .orElseThrow();

        assertThat(company.cnpj()).isEqualTo("11222333000181");
        assertThat(company.legalName()).isEqualTo("Empresa de Teste LTDA");
        assertThat(company.tradeName()).isEqualTo("Spa de Teste");
        assertThat(company.cnaeCode()).isEqualTo("9602502");
        assertThat(company.cadastralStatus()).isEqualTo("ATIVA");
        assertThat(company.registeredAddress().addressNumber())
                .isEqualTo("100");

        server.verify();
    }

    @Test
    void shouldHandleUnknownCompany() {

        server.expect(requestTo(CNPJ_URL))
                .andRespond(withResourceNotFound());

        assertThat(adapter.findCompany("11222333000181"))
                .isEmpty();

        server.verify();
    }

    @Test
    void shouldHandleProviderRateLimit() {

        server.expect(requestTo(CNPJ_URL))
                .andRespond(withStatus(
                        HttpStatus.TOO_MANY_REQUESTS
                ));

        assertUnavailable(() ->
                adapter.findCompany("11222333000181")
        );

        server.verify();
    }

    @Test
    void shouldHandleProviderFailure() {

        server.expect(requestTo(CEP_URL))
                .andRespond(withStatus(
                        HttpStatus.INTERNAL_SERVER_ERROR
                ));

        assertUnavailable(() ->
                adapter.findAddress("01001000")
        );

        server.verify();
    }

    @Test
    void shouldRejectUnexpectedCep() {

        server.expect(requestTo(CEP_URL))
                .andRespond(withSuccess("""
                        {
                          "cep": "01310-100",
                          "localidade": "São Paulo",
                          "uf": "SP"
                        }
                        """, MediaType.APPLICATION_JSON));

        assertUnavailable(() ->
                adapter.findAddress("01001000")
        );

        server.verify();
    }

    @Test
    void shouldRejectMalformedResponse() {

        server.expect(requestTo(CEP_URL))
                .andRespond(withSuccess(
                        "{invalid",
                        MediaType.APPLICATION_JSON
                ));

        assertUnavailable(() ->
                adapter.findAddress("01001000")
        );

        server.verify();
    }

    @Test
    void shouldRejectNonObjectResponse() {

        server.expect(requestTo(CEP_URL))
                .andRespond(withSuccess(
                        "[]",
                        MediaType.APPLICATION_JSON
                ));

        assertUnavailable(() ->
                adapter.findAddress("01001000")
        );

        server.verify();
    }

    @Test
    void shouldRejectOversizedResponse() {

        server.expect(requestTo(CEP_URL))
                .andRespond(withSuccess(
                        "x".repeat(256 * 1024 + 1),
                        MediaType.APPLICATION_JSON
                ));

        assertUnavailable(() ->
                adapter.findAddress("01001000")
        );

        server.verify();
    }

    private static void assertUnavailable(Runnable operation) {

        assertThatThrownBy(operation::run)
                .isInstanceOfSatisfying(
                        LookupException.class,
                        exception -> assertThat(exception.reason())
                                .isEqualTo(FailureReason.UNAVAILABLE)
                );
    }
}
