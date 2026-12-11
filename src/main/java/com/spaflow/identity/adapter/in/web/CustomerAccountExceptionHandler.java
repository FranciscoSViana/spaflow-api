package com.spaflow.identity.adapter.in.web;

import com.spaflow.identity.application.exception.InvalidCustomerAccountTokenException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(
        assignableTypes = CustomerAuthController.class
)
public class CustomerAccountExceptionHandler {

    @ExceptionHandler(
            InvalidCustomerAccountTokenException.class
    )
    public ResponseEntity<ProblemDetail> handleInvalidToken(
            InvalidCustomerAccountTokenException exception
    ) {

        ProblemDetail problem =
                ProblemDetail.forStatusAndDetail(
                        HttpStatus.BAD_REQUEST,
                        "Token inválido ou expirado."
                );

        problem.setTitle("Operação não autorizada");

        problem.setProperty(
                "code",
                "INVALID_CUSTOMER_ACCOUNT_TOKEN"
        );

        return ResponseEntity.badRequest()
                .cacheControl(CacheControl.noStore())
                .body(problem);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ProblemDetail> handleInvalidInput(
            IllegalArgumentException exception
    ) {

        ProblemDetail problem =
                ProblemDetail.forStatusAndDetail(
                        HttpStatus.BAD_REQUEST,
                        "Os dados informados são inválidos."
                );

        problem.setTitle("Dados inválidos");

        problem.setProperty(
                "code",
                "INVALID_CUSTOMER_ACCOUNT_INPUT"
        );

        return ResponseEntity.badRequest()
                .cacheControl(CacheControl.noStore())
                .body(problem);
    }
}
