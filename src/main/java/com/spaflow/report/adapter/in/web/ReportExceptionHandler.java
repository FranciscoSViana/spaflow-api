package com.spaflow.report.adapter.in.web;

import com.spaflow.report.application.service.ReportExportLimitExceededException;
import com.spaflow.report.application.service.ReportTenantUnavailableException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(
        basePackageClasses = BookingReportController.class
)
public class ReportExceptionHandler {

    @ExceptionHandler(IllegalArgumentException.class)
    public ProblemDetail invalidRequest(
            IllegalArgumentException exception
    ) {

        return ProblemDetail.forStatusAndDetail(
                HttpStatus.BAD_REQUEST,
                "Parâmetros do relatório inválidos."
        );
    }

    @ExceptionHandler(ReportTenantUnavailableException.class)
    public ProblemDetail tenantUnavailable(
            ReportTenantUnavailableException exception
    ) {

        return ProblemDetail.forStatusAndDetail(
                HttpStatus.NOT_FOUND,
                "Estabelecimento indisponível."
        );
    }

    @ExceptionHandler(ReportExportLimitExceededException.class)
    public ProblemDetail exportLimitExceeded(
            ReportExportLimitExceededException exception
    ) {

        var problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.UNPROCESSABLE_CONTENT,
                "O relatório excede o limite de exportação. "
                        + "Reduza o período ou aplique filtros."
        );

        problem.setProperty(
                "code",
                "REPORT_EXPORT_LIMIT_EXCEEDED"
        );

        problem.setProperty(
                "maxRows",
                exception.limit()
        );

        return problem;
    }
}
