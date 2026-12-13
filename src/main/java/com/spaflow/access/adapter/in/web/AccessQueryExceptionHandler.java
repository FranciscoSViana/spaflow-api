package com.spaflow.access.adapter.in.web;

import com.spaflow.access.application.exception.AccessResourceNotFoundException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice(
        assignableTypes = {
                AccessQueryController.class,
                AccessAssignmentQueryController.class
        }
)
public class AccessQueryExceptionHandler {

    @ExceptionHandler(
            AccessResourceNotFoundException.class
    )
    public ResponseEntity<ProblemDetail> handleResourceNotFound(
            AccessResourceNotFoundException exception
    ) {

        ProblemDetail problem =
                ProblemDetail.forStatusAndDetail(
                        HttpStatus.NOT_FOUND,
                        exception.getMessage()
                );

        return ResponseEntity
                .status(HttpStatus.NOT_FOUND)
                .cacheControl(CacheControl.noStore())
                .body(problem);
    }
}
