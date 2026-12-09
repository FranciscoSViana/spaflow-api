package com.spaflow.availability.adapter.in.web;

import com.spaflow.availability.domain.exception.WeeklyHoursBookingConflictException;
import com.spaflow.availability.domain.exception.WeeklyHoursConflictException;
import com.spaflow.availability.domain.exception.WeeklyHoursNotFoundException;
import com.spaflow.availability.domain.exception.WeeklyHoursOverlapException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AvailabilityExceptionHandlerTest {

    private final AvailabilityExceptionHandler handler =
            new AvailabilityExceptionHandler();

    @Test
    void shouldReturnNotFound() {

        var response = handler.handleWeeklyHoursNotFound(
                new WeeklyHoursNotFoundException()
        );

        assertProblem(
                response,
                HttpStatus.NOT_FOUND,
                "WEEKLY_HOURS_NOT_FOUND",
                "Expediente não encontrado."
        );
    }

    @Test
    void shouldReturnBookingConflictWithoutExposingBookingIds() {

        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();

        var response = handler.handleWeeklyHoursBookingConflict(
                new WeeklyHoursBookingConflictException(
                        List.of(first, second)
                )
        );

        assertProblem(
                response,
                HttpStatus.CONFLICT,
                "WEEKLY_HOURS_BOOKING_CONFLICT",
                "A alteração do expediente afeta agendamentos existentes."
        );

        assertThat(response.getBody().getProperties())
                .containsEntry("affectedBookingCount", 2)
                .doesNotContainKey("affectedBookingIds");

        assertThat(response.getBody().toString())
                .doesNotContain(
                        first.toString(),
                        second.toString()
                );
    }

    @Test
    void shouldReturnMutationConflict() {

        var response = handler.handleWeeklyHoursConflict(
                new WeeklyHoursConflictException()
        );

        assertProblem(
                response,
                HttpStatus.CONFLICT,
                "WEEKLY_HOURS_CONFLICT",
                "Não foi possível concluir a alteração do expediente."
        );
    }

    @Test
    void shouldReturnOverlapConflict() {

        var response = handler.handleWeeklyHoursOverlap(
                new WeeklyHoursOverlapException()
        );

        assertProblem(
                response,
                HttpStatus.CONFLICT,
                "WEEKLY_HOURS_OVERLAP",
                "Já existe expediente sobreposto."
        );
    }

    @Test
    void shouldNotExposeInternalCause() {

        String sensitiveValue =
                "synthetic-sensitive-database-information";

        var exception = new WeeklyHoursOverlapException(
                new IllegalStateException(sensitiveValue)
        );

        var response =
                handler.handleWeeklyHoursOverlap(exception);

        assertProblem(
                response,
                HttpStatus.CONFLICT,
                "WEEKLY_HOURS_OVERLAP",
                "Já existe expediente sobreposto."
        );

        assertThat(response.getBody().toString())
                .doesNotContain(sensitiveValue);
    }

    private void assertProblem(
            ResponseEntity<ProblemDetail> response,
            HttpStatus status,
            String code,
            String detail
    ) {

        assertThat(response.getStatusCode())
                .isEqualTo(status);

        assertThat(response.getHeaders().getCacheControl())
                .contains("no-store");

        assertThat(response.getBody())
                .isNotNull();

        ProblemDetail problem = response.getBody();

        assertThat(problem.getStatus())
                .isEqualTo(status.value());

        assertThat(problem.getDetail())
                .isEqualTo(detail);

        assertThat(problem.getProperties())
                .containsEntry("code", code);
    }
}
