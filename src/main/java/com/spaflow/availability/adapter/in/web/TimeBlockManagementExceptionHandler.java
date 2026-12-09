package com.spaflow.availability.adapter.in.web;

import com.spaflow.availability.domain.exception.TimeBlockMutationConflictException;
import com.spaflow.availability.domain.exception.TimeBlockNotFoundException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(
        assignableTypes = TimeBlockManagementController.class
)
public class TimeBlockManagementExceptionHandler {

    @ExceptionHandler(TimeBlockNotFoundException.class)
    public ResponseEntity<ProblemDetail> handleNotFound(
            TimeBlockNotFoundException exception
    ) {

        return problem(
                HttpStatus.NOT_FOUND,
                "TIME_BLOCK_NOT_FOUND",
                "Bloqueio não encontrado."
        );
    }

    @ExceptionHandler(TimeBlockMutationConflictException.class)
    public ResponseEntity<ProblemDetail> handleConflict(
            TimeBlockMutationConflictException exception
    ) {

        return problem(
                HttpStatus.CONFLICT,
                "TIME_BLOCK_" + exception.reason().name(),
                exception.reason().publicMessage()
        );
    }

    private ResponseEntity<ProblemDetail> problem(
            HttpStatus status,
            String code,
            String detail
    ) {

        ProblemDetail problem =
                ProblemDetail.forStatusAndDetail(
                        status,
                        detail
                );

        problem.setProperty("code", code);

        return ResponseEntity
                .status(status)
                .cacheControl(CacheControl.noStore())
                .body(problem);
    }
}
