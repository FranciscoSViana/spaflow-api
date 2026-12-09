package com.spaflow.shared.adapter.in.web;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.*;

class GlobalExceptionHandlerSecurityTest {

    private static final String SENSITIVE_MESSAGE =
            "internal-sensitive-information";

    private final GlobalExceptionHandler handler =
            new GlobalExceptionHandler();

    @ParameterizedTest
    @ValueSource(strings = {
            "password=internal-test-password",
            "jdbc:postgresql://internal-host:5432/database",
            "SELECT * FROM customers",
            "Authorization: Bearer test-token",
            "customer@example.invalid",
            "internal-sensitive-information"
    })
    void shouldNotExposeIllegalArgumentDetails(
            String internalMessage
    ) {

        ResponseEntity<ProblemDetail> response =
                handler.handleInvalidArgument(
                        new IllegalArgumentException(internalMessage)
                );

        assertEquals(
                HttpStatus.BAD_REQUEST,
                response.getStatusCode()
        );

        ProblemDetail body = requireBody(response);

        assertEquals(
                "Argumentos da requisição inválidos.",
                body.getDetail()
        );

        assertFalse(
                body.getDetail().contains(internalMessage)
        );

        assertNoStore(response);
    }

    @ParameterizedTest
    @ValueSource(ints = {
            500,
            501,
            502,
            503,
            504
    })
    void shouldNotExposeServerErrorDetails(
            int statusCode
    ) {

        HttpStatus status = HttpStatus.valueOf(statusCode);

        ResponseStatusException exception =
                new ResponseStatusException(
                        status,
                        SENSITIVE_MESSAGE
                );

        exception.getBody().setProperty(
                "internalInformation",
                SENSITIVE_MESSAGE
        );

        ResponseEntity<ProblemDetail> response =
                handler.handleResponseStatus(exception);

        assertEquals(
                status,
                response.getStatusCode()
        );

        ProblemDetail body = requireBody(response);

        assertEquals(
                "Não foi possível concluir a operação.",
                body.getDetail()
        );

        assertFalse(
                body.getDetail().contains(SENSITIVE_MESSAGE)
        );

        assertTrue(
                body.getProperties() == null
                        || !body.getProperties()
                        .containsKey("internalInformation")
        );

        assertNoStore(response);
    }

    @ParameterizedTest
    @ValueSource(ints = {
            400,
            404,
            409,
            422
    })
    void shouldPreserveClientErrorContract(
            int statusCode
    ) {

        HttpStatus status = HttpStatus.valueOf(statusCode);

        String businessMessage =
                "Operação não permitida.";

        ResponseStatusException exception =
                new ResponseStatusException(
                        status,
                        businessMessage
                );

        exception.getBody().setProperty(
                "code",
                "BUSINESS_ERROR"
        );

        ResponseEntity<ProblemDetail> response =
                handler.handleResponseStatus(exception);

        assertEquals(
                status,
                response.getStatusCode()
        );

        ProblemDetail body = requireBody(response);

        assertEquals(
                businessMessage,
                body.getDetail()
        );

        assertNotNull(body.getProperties());

        assertEquals(
                "BUSINESS_ERROR",
                body.getProperties().get("code")
        );

        assertNoStore(response);
    }

    @Test
    void shouldNotExposeDatabaseIntegrityDetails() {

        ResponseEntity<ProblemDetail> response =
                handler.handleIntegrity(
                        new DataIntegrityViolationException(
                                SENSITIVE_MESSAGE
                        )
                );

        assertEquals(
                HttpStatus.CONFLICT,
                response.getStatusCode()
        );

        ProblemDetail body = requireBody(response);

        assertFalse(
                body.getDetail().contains(SENSITIVE_MESSAGE)
        );

        assertNoStore(response);
    }

    @Test
    void shouldNotExposeAccessDeniedDetails() {

        ResponseEntity<ProblemDetail> response =
                handler.handleAccessDenied(
                        new AccessDeniedException(
                                SENSITIVE_MESSAGE
                        )
                );

        assertEquals(
                HttpStatus.FORBIDDEN,
                response.getStatusCode()
        );

        ProblemDetail body = requireBody(response);

        assertFalse(
                body.getDetail().contains(SENSITIVE_MESSAGE)
        );

        assertNoStore(response);
    }

    private ProblemDetail requireBody(
            ResponseEntity<ProblemDetail> response
    ) {

        ProblemDetail body = response.getBody();

        assertNotNull(body);
        assertNotNull(body.getDetail());

        return body;
    }

    private void assertNoStore(
            ResponseEntity<ProblemDetail> response
    ) {

        String cacheControl =
                response.getHeaders().getCacheControl();

        assertNotNull(cacheControl);

        assertTrue(
                cacheControl.contains("no-store")
        );
    }
}
