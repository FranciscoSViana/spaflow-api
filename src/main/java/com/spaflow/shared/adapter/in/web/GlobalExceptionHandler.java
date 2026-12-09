package com.spaflow.shared.adapter.in.web;

import com.spaflow.shared.domain.exception.PublicCatalogUnavailableException;

import com.spaflow.availability.domain.exception.TimeBlockBookingConflictException;
import com.spaflow.booking.domain.exception.BookingConflictException;
import com.spaflow.booking.domain.exception.BookingNotFoundException;
import com.spaflow.customer.application.exception.CustomerAlreadyExistsException;
import com.spaflow.customer.application.exception.CustomerNotFoundException;
import com.spaflow.customer.domain.exception.CustomerDomainException;
import com.spaflow.identity.application.exception.SecurityAuditPersistenceException;
import com.spaflow.professional.application.exception.ProfessionalNotFoundException;
import com.spaflow.professional.domain.exception.ProfessionalDomainException;
import com.spaflow.service.application.exception.ServiceAlreadyExistsException;
import com.spaflow.service.application.exception.ServiceCategoryNotFoundException;
import com.spaflow.service.application.exception.ServiceNotFoundException;
import com.spaflow.service.domain.exception.ServiceDomainException;
import com.spaflow.shared.application.exception.RateLimitExceededException;
import com.spaflow.shared.application.exception.RateLimitUnavailableException;
import com.spaflow.tenant.application.exception.TenantAlreadyExistsException;
import com.spaflow.tenant.application.exception.TenantDomainAlreadyExistsException;
import com.spaflow.tenant.application.exception.TenantNotFoundException;
import com.spaflow.tenant.application.exception.TenantSettingsNotFoundException;
import com.spaflow.tenant.domain.exception.TenantDomainException;
import org.springframework.context.support.DefaultMessageSourceResolvable;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;

@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(TenantDomainException.class)
    public ResponseEntity<ProblemDetail> handleDomain(
            TenantDomainException exception
    ) {
        return problem(
                HttpStatus.BAD_REQUEST,
                exception.getMessage()
        );
    }

    @ExceptionHandler(TenantAlreadyExistsException.class)
    public ResponseEntity<ProblemDetail> handleDuplicate(
            TenantAlreadyExistsException exception
    ) {
        return problem(
                HttpStatus.CONFLICT,
                exception.getMessage()
        );
    }

    @ExceptionHandler(TenantNotFoundException.class)
    public ResponseEntity<ProblemDetail> handleNotFound(
            TenantNotFoundException exception
    ) {
        return problem(
                HttpStatus.NOT_FOUND,
                exception.getMessage()
        );
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ProblemDetail> handleValidation(
            MethodArgumentNotValidException exception
    ) {
        String message = exception.getBindingResult()
                .getFieldErrors()
                .stream()
                .findFirst()
                .map(DefaultMessageSourceResolvable::getDefaultMessage)
                .orElse("Dados da requisição inválidos.");

        return problem(HttpStatus.BAD_REQUEST, message);
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ProblemDetail> handleIntegrity(
            DataIntegrityViolationException exception
    ) {
        return problem(
                HttpStatus.CONFLICT,
                "A operação viola uma restrição de integridade."
        );
    }

    @ExceptionHandler(TenantSettingsNotFoundException.class)
    public ResponseEntity<ProblemDetail> handleSettingsNotFound(
            TenantSettingsNotFoundException exception
    ) {
        return problem(
                HttpStatus.NOT_FOUND,
                exception.getMessage()
        );
    }

    @ExceptionHandler(TenantDomainAlreadyExistsException.class)
    public ResponseEntity<ProblemDetail> handleDomainDuplicate(
            TenantDomainAlreadyExistsException exception
    ) {
        return problem(
                HttpStatus.CONFLICT,
                exception.getMessage()
        );
    }

    @ExceptionHandler(CustomerNotFoundException.class)
    public ResponseEntity<ProblemDetail> handleCustomerNotFound(
            CustomerNotFoundException exception
    ) {
        return problem(
                HttpStatus.NOT_FOUND,
                exception.getMessage()
        );
    }

    @ExceptionHandler(CustomerAlreadyExistsException.class)
    public ResponseEntity<ProblemDetail> handleCustomerDuplicate(
            CustomerAlreadyExistsException exception
    ) {
        return problem(
                HttpStatus.CONFLICT,
                exception.getMessage()
        );
    }

    @ExceptionHandler(CustomerDomainException.class)
    public ResponseEntity<ProblemDetail> handleCustomerDomain(
            CustomerDomainException exception
    ) {
        return problem(
                HttpStatus.BAD_REQUEST,
                exception.getMessage()
        );
    }

    @ExceptionHandler({
            ServiceNotFoundException.class,
            ServiceCategoryNotFoundException.class
    })
    public ResponseEntity<ProblemDetail> handleCatalogNotFound(
            RuntimeException exception
    ) {
        return problem(
                HttpStatus.NOT_FOUND,
                exception.getMessage()
        );
    }

    @ExceptionHandler(ServiceAlreadyExistsException.class)
    public ResponseEntity<ProblemDetail> handleCatalogConflict(
            ServiceAlreadyExistsException exception
    ) {
        return problem(
                HttpStatus.CONFLICT,
                exception.getMessage()
        );
    }

    @ExceptionHandler(ServiceDomainException.class)
    public ResponseEntity<ProblemDetail> handleCatalogDomain(
            ServiceDomainException exception
    ) {
        return problem(
                HttpStatus.BAD_REQUEST,
                exception.getMessage()
        );
    }

    @ExceptionHandler(PublicCatalogUnavailableException.class)
    public ResponseEntity<ProblemDetail> handlePublicCatalogUnavailable(
            PublicCatalogUnavailableException exception
    ) {
        return problem(
                HttpStatus.BAD_REQUEST,
                exception.reason().publicMessage()
        );
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ProblemDetail> handleInvalidArgument(
            IllegalArgumentException exception
    ) {
        return problem(
                HttpStatus.BAD_REQUEST,
                "Argumentos da requisição inválidos."
        );
    }

    @ExceptionHandler(ProfessionalNotFoundException.class)
    public ResponseEntity<ProblemDetail> handleProfessionalNotFound(
            ProfessionalNotFoundException exception
    ) {
        return problem(
                HttpStatus.NOT_FOUND,
                exception.getMessage()
        );
    }

    @ExceptionHandler(ProfessionalDomainException.class)
    public ResponseEntity<ProblemDetail> handleProfessionalDomain(
            ProfessionalDomainException exception
    ) {
        return problem(
                HttpStatus.BAD_REQUEST,
                exception.getMessage()
        );
    }

    @ExceptionHandler(BookingConflictException.class)
    public ProblemDetail handleConflict(
            BookingConflictException exception
    ) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.CONFLICT,
                exception.getMessage()
        );

        problem.setTitle("Conflito de agendamento");

        return problem;
    }

    @ExceptionHandler(BookingNotFoundException.class)
    public ProblemDetail handleNotFound(
            BookingNotFoundException exception
    ) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.NOT_FOUND,
                exception.getMessage()
        );

        problem.setTitle("Agendamento não encontrado");

        return problem;
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ProblemDetail> handleAccessDenied(
            AccessDeniedException exception
    ) {
        return problem(
                HttpStatus.FORBIDDEN,
                "Você não possui permissão para executar esta operação."
        );
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ProblemDetail> handleResponseStatus(
            ResponseStatusException exception
    ) {

        ProblemDetail body;

        if (exception.getStatusCode().is5xxServerError()) {

            body = ProblemDetail.forStatusAndDetail(
                    exception.getStatusCode(),
                    "Não foi possível concluir a operação."
            );

        } else {

            body = exception.getBody();
        }

        return ResponseEntity
                .status(exception.getStatusCode())
                .headers(exception.getHeaders())
                .cacheControl(CacheControl.noStore())
                .body(body);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ProblemDetail> handleUnreadableMessage(
            HttpMessageNotReadableException exception
    ) {
        return problem(
                HttpStatus.BAD_REQUEST,
                "Corpo da requisição inválido."
        );
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ProblemDetail> handleTypeMismatch(
            MethodArgumentTypeMismatchException exception
    ) {
        return problem(
                HttpStatus.BAD_REQUEST,
                "Parâmetro da requisição inválido."
        );
    }

    @ExceptionHandler(RateLimitExceededException.class)
    public ResponseEntity<ProblemDetail> handleRateLimitExceeded(
            RateLimitExceededException exception
    ) {

        ProblemDetail body =
                ProblemDetail.forStatusAndDetail(
                        HttpStatus.TOO_MANY_REQUESTS,
                        "Limite de requisições atingido. Tente novamente mais tarde."
                );

        body.setTitle("Too Many Requests");

        body.setProperty(
                "code",
                "RATE_LIMIT_EXCEEDED"
        );

        long retryAfter = Math.max(
                1,
                exception.getRetryAfter().toSeconds()
                        + (exception.getRetryAfter().getNano() > 0 ? 1 : 0)
        );

        return ResponseEntity
                .status(HttpStatus.TOO_MANY_REQUESTS)
                .header(
                        HttpHeaders.RETRY_AFTER,
                        Long.toString(retryAfter)
                )
                .cacheControl(CacheControl.noStore())
                .body(body);
    }

    @ExceptionHandler(RateLimitUnavailableException.class)
    public ResponseEntity<ProblemDetail> handleRateLimitUnavailable(
            RateLimitUnavailableException exception
    ) {

        ProblemDetail body =
                ProblemDetail.forStatusAndDetail(
                        HttpStatus.SERVICE_UNAVAILABLE,
                        "Serviço temporariamente indisponível."
                );

        body.setTitle("Service Unavailable");

        body.setProperty(
                "code",
                "RATE_LIMIT_UNAVAILABLE"
        );

        return ResponseEntity
                .status(HttpStatus.SERVICE_UNAVAILABLE)
                .header(HttpHeaders.RETRY_AFTER, "30")
                .cacheControl(CacheControl.noStore())
                .body(body);
    }

    @ExceptionHandler(TimeBlockBookingConflictException.class)
    public ResponseEntity<ProblemDetail> handleTimeBlockBookingConflict(
            TimeBlockBookingConflictException exception
    ) {

        ProblemDetail problem =
                ProblemDetail.forStatusAndDetail(
                        HttpStatus.CONFLICT,
                        exception.getMessage()
                );

        problem.setTitle(
                "Conflito de bloqueio de agenda"
        );

        problem.setProperty(
                "code",
                "TIME_BLOCK_BOOKING_CONFLICT"
        );

        problem.setProperty(
                "affectedBookingCount",
                exception.getAffectedBookingCount()
        );

        problem.setProperty(
                "affectedBookingIds",
                exception.getAffectedBookingIds()
        );

        return ResponseEntity
                .status(HttpStatus.CONFLICT)
                .cacheControl(CacheControl.noStore())
                .body(problem);
    }

    @ExceptionHandler(SecurityAuditPersistenceException.class)
    public ResponseEntity<ProblemDetail> handleSecurityAuditPersistence(
            SecurityAuditPersistenceException exception
    ) {

        ProblemDetail problem =
                ProblemDetail.forStatusAndDetail(
                        HttpStatus.INTERNAL_SERVER_ERROR,
                        "Não foi possível concluir a operação."
                );

        return ResponseEntity
                .status(HttpStatus.INTERNAL_SERVER_ERROR)
                .cacheControl(CacheControl.noStore())
                .body(problem);
    }

    private ResponseEntity<ProblemDetail> problem(
            HttpStatus status,
            String detail
    ) {

        ProblemDetail body = ProblemDetail.forStatusAndDetail(
                status,
                detail
        );

        body.setTitle(status.getReasonPhrase());

        return ResponseEntity
                .status(status)
                .cacheControl(CacheControl.noStore())
                .body(body);
    }
}
