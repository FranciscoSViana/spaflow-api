package com.spaflow.dashboard.adapter.in.web;

import com.spaflow.dashboard.application.service.DashboardTenantUnavailableException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(
        basePackageClasses =
                OperationalDashboardController.class
)
public class DashboardExceptionHandler {

    @ExceptionHandler(
            IllegalArgumentException.class
    )
    public ProblemDetail handleInvalidArgument(
            IllegalArgumentException exception
    ) {

        return ProblemDetail.forStatusAndDetail(

                HttpStatus.BAD_REQUEST,

                "Parâmetros de consulta inválidos."
        );
    }

    @ExceptionHandler(
            DashboardTenantUnavailableException.class
    )
    public ProblemDetail handleUnavailableTenant(
            DashboardTenantUnavailableException exception
    ) {

        return ProblemDetail.forStatusAndDetail(

                HttpStatus.NOT_FOUND,

                "Estabelecimento indisponível para consulta."
        );
    }
}
