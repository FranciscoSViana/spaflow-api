package com.spaflow.identity.adapter.in.web;

import com.spaflow.identity.application.exception.InvalidCredentialsException;
import com.spaflow.identity.application.exception.InvalidRefreshSessionException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class AuthExceptionHandler {

    @ExceptionHandler({
            InvalidCredentialsException.class,
            InvalidRefreshSessionException.class
    })
    public ResponseEntity<ProblemDetail> handleUnauthorized(
            RuntimeException exception
    ) {

        ProblemDetail problem =
                ProblemDetail.forStatusAndDetail(
                        HttpStatus.UNAUTHORIZED,
                        "Credenciais inválidas ou sessão expirada."
                );

        problem.setTitle("Não autorizado");

        return ResponseEntity
                .status(HttpStatus.UNAUTHORIZED)
                .cacheControl(CacheControl.noStore())
                .body(problem);
    }
}
