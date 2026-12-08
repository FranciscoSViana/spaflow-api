package com.spaflow.notification.adapter.in.web;

import com.spaflow.notification.domain.exception.NotificationDomainException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(
        assignableTypes = {
                NotificationController.class,
                NotificationPreferenceController.class,
                NotificationTemplateController.class
        }
)
@Order(Ordered.HIGHEST_PRECEDENCE)
public class NotificationExceptionHandler {

    @ExceptionHandler(NotificationDomainException.class)
    public ResponseEntity<ProblemDetail> handleDomain(
            NotificationDomainException exception
    ) {

        String message = exception.getMessage();

        ErrorMapping mapping = switch (
                message == null ? "" : message
                ) {

            case "Notification not found",
                 "Notification preference not found",
                 "Notification template not found" -> new ErrorMapping(
                    HttpStatus.NOT_FOUND,
                    "NOTIFICATION_RESOURCE_NOT_FOUND",
                    "Recurso de notificação não encontrado."
            );

            case "Notification preference does not exist",
                 "Notification preference version conflict",
                 "Concurrent notification preference modification",
                 "Concurrent notification template modification" -> new ErrorMapping(
                    HttpStatus.CONFLICT,
                    "NOTIFICATION_CONFLICT",
                    "O recurso foi alterado ou não possui a versão esperada."
            );

            default -> new ErrorMapping(
                    HttpStatus.BAD_REQUEST,
                    "INVALID_NOTIFICATION_OPERATION",
                    "Operação de notificação inválida."
            );
        };

        return problem(mapping);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ProblemDetail> handleInvalidArgument(
            IllegalArgumentException exception
    ) {

        return problem(
                new ErrorMapping(
                        HttpStatus.BAD_REQUEST,
                        "INVALID_NOTIFICATION_ARGUMENT",
                        "Parâmetros da notificação inválidos."
                )
        );
    }

    private ResponseEntity<ProblemDetail> problem(
            ErrorMapping mapping
    ) {

        ProblemDetail detail =
                ProblemDetail.forStatusAndDetail(
                        mapping.status(),
                        mapping.detail()
                );

        detail.setProperty(
                "code",
                mapping.code()
        );

        return ResponseEntity
                .status(mapping.status())
                .cacheControl(CacheControl.noStore())
                .body(detail);
    }

    private record ErrorMapping(

            HttpStatus status,

            String code,

            String detail

    ) {
    }
}
