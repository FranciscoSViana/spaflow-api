package com.spaflow.website.adapter.in.web;

import com.spaflow.website.application.port.in.WebsiteUseCase.WebsiteException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(
        assignableTypes = {
                WebsiteAdminController.class,
                PublicWebsiteController.class
        }
)
public class WebsiteExceptionHandler {

    @ExceptionHandler(WebsiteException.class)
    public ResponseEntity<ProblemDetail> handle(
            WebsiteException exception
    ) {

        HttpStatus status = switch (exception.reason()) {

            case NOT_FOUND -> HttpStatus.NOT_FOUND;

            case REVISION_CONFLICT,
                 INVALID_STATE -> HttpStatus.CONFLICT;
        };

        return ResponseEntity.status(status)
                .cacheControl(CacheControl.noStore())
                .body(
                        ProblemDetail.forStatusAndDetail(
                                status,
                                exception.getMessage()
                        )
                );
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ProblemDetail> invalidRequest(
            IllegalArgumentException exception
    ) {

        return ResponseEntity.badRequest()
                .cacheControl(CacheControl.noStore())
                .body(
                        ProblemDetail.forStatusAndDetail(
                                HttpStatus.BAD_REQUEST,
                                "Configuração da página inválida."
                        )
                );
    }
}
