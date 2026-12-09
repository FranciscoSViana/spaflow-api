package com.spaflow.shared.adapter.in.web;

import com.spaflow.shared.domain.exception.PublicCatalogUnavailableException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;

import static org.assertj.core.api.Assertions.assertThat;

class PublicCatalogExceptionSecurityTest {

    private final GlobalExceptionHandler handler =
            new GlobalExceptionHandler();

    @ParameterizedTest
    @CsvSource({
            "SERVICE_OR_PROFESSIONAL_UNAVAILABLE, Serviço ou profissional indisponível.",
            "SERVICE_UNAVAILABLE, Serviço indisponível.",
            "SERVICE_NOT_PUBLICLY_AVAILABLE, Serviço indisponível para agendamento público.",
            "PROFESSIONAL_NOT_PUBLICLY_AVAILABLE, Profissional indisponível para agendamento público."
    })
    void shouldPreserveApprovedBusinessMessage(
            PublicCatalogUnavailableException.Reason reason,
            String expectedMessage
    ) {

        PublicCatalogUnavailableException exception =
                new PublicCatalogUnavailableException(reason);

        ResponseEntity<ProblemDetail> response =
                handler.handlePublicCatalogUnavailable(exception);

        assertThat(response.getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);

        assertThat(response.getBody())
                .isNotNull();

        assertThat(response.getBody().getDetail())
                .isEqualTo(expectedMessage);

        assertThat(response.getHeaders().getCacheControl())
                .contains("no-store");
    }

    @Test
    void shouldNotExposeArbitraryExceptionMessage() {

        IllegalArgumentException exception =
                new IllegalArgumentException(
                        "internal-password=synthetic-secret"
                );

        ResponseEntity<ProblemDetail> response =
                handler.handleInvalidArgument(exception);

        assertThat(response.getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);

        assertThat(response.getBody())
                .isNotNull();

        assertThat(response.getBody().getDetail())
                .isEqualTo("Argumentos da requisição inválidos.")
                .doesNotContain("synthetic-secret");
    }

    @Test
    void shouldNotTrustGenericExceptionWithBusinessMessage() {

        IllegalArgumentException exception =
                new IllegalArgumentException(
                        "Serviço ou profissional indisponível."
                );

        ResponseEntity<ProblemDetail> response =
                handler.handleInvalidArgument(exception);

        assertThat(response.getBody())
                .isNotNull();

        assertThat(response.getBody().getDetail())
                .isEqualTo("Argumentos da requisição inválidos.");
    }
}
