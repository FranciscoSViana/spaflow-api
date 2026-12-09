package com.spaflow.availability.adapter.in.web;

import com.spaflow.availability.domain.exception.WeeklyHoursBookingConflictException;
import com.spaflow.availability.domain.exception.WeeklyHoursConflictException;
import com.spaflow.availability.domain.exception.WeeklyHoursNotFoundException;
import com.spaflow.availability.domain.exception.WeeklyHoursOverlapException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(
        assignableTypes = AvailabilityController.class
)
public class AvailabilityExceptionHandler {

    @ExceptionHandler(WeeklyHoursNotFoundException.class)
    public ResponseEntity<ProblemDetail> handleWeeklyHoursNotFound(
            WeeklyHoursNotFoundException exception
    ) {

        ProblemDetail problem = createProblem(
                HttpStatus.NOT_FOUND,
                "Expediente não encontrado.",
                "WEEKLY_HOURS_NOT_FOUND"
        );

        return response(problem);
    }

    @ExceptionHandler(WeeklyHoursBookingConflictException.class)
    public ResponseEntity<ProblemDetail> handleWeeklyHoursBookingConflict(
            WeeklyHoursBookingConflictException exception
    ) {

        ProblemDetail problem = createProblem(
                HttpStatus.CONFLICT,
                "A alteração do expediente afeta agendamentos existentes.",
                "WEEKLY_HOURS_BOOKING_CONFLICT"
        );

        problem.setProperty(
                "affectedBookingCount",
                exception.getAffectedBookingCount()
        );

        return response(problem);
    }

    @ExceptionHandler(WeeklyHoursConflictException.class)
    public ResponseEntity<ProblemDetail> handleWeeklyHoursConflict(
            WeeklyHoursConflictException exception
    ) {

        ProblemDetail problem = createProblem(
                HttpStatus.CONFLICT,
                "Não foi possível concluir a alteração do expediente.",
                "WEEKLY_HOURS_CONFLICT"
        );

        return response(problem);
    }

    @ExceptionHandler(WeeklyHoursOverlapException.class)
    public ResponseEntity<ProblemDetail> handleWeeklyHoursOverlap(
            WeeklyHoursOverlapException exception
    ) {

        ProblemDetail problem = createProblem(
                HttpStatus.CONFLICT,
                "Já existe expediente sobreposto.",
                "WEEKLY_HOURS_OVERLAP"
        );

        return response(problem);
    }

    private ProblemDetail createProblem(
            HttpStatus status,
            String detail,
            String code
    ) {

        ProblemDetail problem =
                ProblemDetail.forStatusAndDetail(
                        status,
                        detail
                );

        problem.setProperty("code", code);

        return problem;
    }

    private ResponseEntity<ProblemDetail> response(
            ProblemDetail problem
    ) {

        return ResponseEntity
                .status(problem.getStatus())
                .cacheControl(CacheControl.noStore())
                .body(problem);
    }
}
