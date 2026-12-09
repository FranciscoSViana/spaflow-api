package com.spaflow.financial.adapter.in.web;

import com.spaflow.financial.application.exception.FinancialApplicationException;
import com.spaflow.financial.application.exception.FinancialExpenseApplicationException;
import com.spaflow.financial.domain.exception.FinancialDomainException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice(
        assignableTypes = {
                FinancialController.class,
                FinancialExpenseController.class,
                CashFlowController.class
        }
)
public class FinancialExceptionHandler {

    private static final Logger LOGGER =
            LoggerFactory.getLogger(
                    FinancialExceptionHandler.class
            );

    @ExceptionHandler(FinancialApplicationException.class)
    public ResponseEntity<ProblemDetail> handleApplication(
            FinancialApplicationException exception
    ) {

        HttpStatus status = switch (exception.getCode()) {

            case RECEIVABLE_NOT_FOUND,
                 BOOKING_NOT_FOUND,
                 PAYMENT_NOT_FOUND -> HttpStatus.NOT_FOUND;

            case BOOKING_NOT_ELIGIBLE,
                 IDEMPOTENCY_CONFLICT,
                 CONCURRENT_MODIFICATION -> HttpStatus.CONFLICT;

            case INVALID_OPERATION -> HttpStatus.BAD_REQUEST;

            case INCONSISTENT_BALANCE -> HttpStatus.INTERNAL_SERVER_ERROR;
        };

        return applicationProblem(
                status,
                exception.getCode().name(),
                exception
        );
    }

    @ExceptionHandler(FinancialExpenseApplicationException.class)
    public ResponseEntity<ProblemDetail> handleExpenseApplication(
            FinancialExpenseApplicationException exception
    ) {

        HttpStatus status = switch (exception.getCode()) {

            case EXPENSE_NOT_FOUND,
                 CATEGORY_NOT_FOUND,
                 EXPENSE_PAYMENT_NOT_FOUND -> HttpStatus.NOT_FOUND;

            case CATEGORY_ALREADY_EXISTS,
                 CATEGORY_INACTIVE,
                 CONCURRENT_MODIFICATION -> HttpStatus.CONFLICT;

            case INVALID_OPERATION -> HttpStatus.BAD_REQUEST;

            case INCONSISTENT_BALANCE -> HttpStatus.INTERNAL_SERVER_ERROR;
        };

        return applicationProblem(
                status,
                exception.getCode().name(),
                exception
        );
    }

    @ExceptionHandler(FinancialDomainException.class)
    public ResponseEntity<ProblemDetail> handleDomain(
            FinancialDomainException exception
    ) {

        return problem(
                HttpStatus.BAD_REQUEST,
                "FINANCIAL_DOMAIN_ERROR",
                exception.getMessage()
        );
    }

    @ExceptionHandler(MissingRequestHeaderException.class)
    public ResponseEntity<ProblemDetail> handleMissingHeader(
            MissingRequestHeaderException exception
    ) {

        return problem(
                HttpStatus.BAD_REQUEST,
                "MISSING_REQUIRED_HEADER",
                "Cabeçalho obrigatório não informado."
        );
    }

    private ResponseEntity<ProblemDetail> applicationProblem(
            HttpStatus status,
            String code,
            RuntimeException exception
    ) {

        String detail;

        if (status.is5xxServerError()) {

            LOGGER.error(
                    "Inconsistência financeira detected. code={}, exceptionType={}",
                    code,
                    exception.getClass().getSimpleName()
            );

            detail =
                    "Não foi possível processar a operação financeira.";

        } else {

            detail = exception.getMessage();
        }

        return problem(
                status,
                code,
                detail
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

        problem.setTitle(
                status.getReasonPhrase()
        );

        problem.setProperty(
                "code",
                code
        );

        return ResponseEntity.status(status)
                .cacheControl(CacheControl.noStore())
                .body(problem);
    }
}
