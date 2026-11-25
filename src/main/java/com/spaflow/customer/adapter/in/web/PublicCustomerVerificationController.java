package com.spaflow.customer.adapter.in.web;

import com.spaflow.customer.adapter.in.web.dto.StartPublicVerificationRequest;
import com.spaflow.customer.adapter.in.web.dto.StartPublicVerificationResponse;
import com.spaflow.customer.adapter.in.web.dto.VerifyPublicCustomerRequest;
import com.spaflow.customer.adapter.in.web.dto.VerifyPublicCustomerResponse;
import com.spaflow.customer.application.usecase.PublicCustomerVerificationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

@RestController
@RequestMapping(
        value = "/api/v1/public/{slug}/customer-verifications",
        produces = MediaType.APPLICATION_JSON_VALUE
)
@Tag(
        name = "Verificação pública de clientes",
        description = "Verificação de contato para agendamentos públicos."
)
public class PublicCustomerVerificationController {

    private final PublicCustomerVerificationService service;

    public PublicCustomerVerificationController(
            PublicCustomerVerificationService service
    ) {
        this.service = service;
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(
            summary = "Iniciar verificação",
            description = "Registra um código OTP para envio assíncrono."
    )
    @ApiResponse(responseCode = "202", description = "Envio solicitado.")
    @ApiResponse(responseCode = "400", description = "Dados inválidos.")
    @ApiResponse(responseCode = "404", description = "Estabelecimento indisponível.")
    public ResponseEntity<StartPublicVerificationResponse> start(
            @PathVariable String slug,
            @Valid @RequestBody StartPublicVerificationRequest request
    ) {

        var command =
                new PublicCustomerVerificationService.StartCommand(
                        request.fullName(),
                        request.email(),
                        request.phone(),
                        request.channel()
                );

        var result = service.start(slug, command);

        return ResponseEntity
                .accepted()
                .cacheControl(CacheControl.noStore())
                .body(StartPublicVerificationResponse.from(result));
    }

    @PostMapping(
            value = "/{id}/verify",
            consumes = MediaType.APPLICATION_JSON_VALUE
    )
    @Operation(summary = "Validar código de verificação")
    @ApiResponse(responseCode = "200", description = "Contato verificado.")
    @ApiResponse(responseCode = "400", description = "Verificação inválida.")
    @ApiResponse(responseCode = "404", description = "Estabelecimento indisponível.")
    public ResponseEntity<VerifyPublicCustomerResponse> verify(
            @PathVariable String slug,
            @PathVariable UUID id,
            @Valid @RequestBody VerifyPublicCustomerRequest request
    ) {

        var result = service.verify(
                slug,
                id,
                request.code()
        );

        if (!result.verified()) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Código de verificação inválido ou expirado."
            );
        }

        return ResponseEntity
                .ok()
                .cacheControl(CacheControl.noStore())
                .body(VerifyPublicCustomerResponse.from(result));
    }

    @PostMapping("/{id}/resend")
    @Operation(summary = "Solicitar reenvio do código OTP")
    @ApiResponse(responseCode = "202", description = "Reenvio solicitado.")
    @ApiResponse(responseCode = "400", description = "Reenvio não permitido.")
    @ApiResponse(responseCode = "404", description = "Estabelecimento indisponível.")
    public ResponseEntity<Void> resend(
            @PathVariable String slug,
            @PathVariable UUID id
    ) {

        boolean accepted = service.resend(slug, id);

        if (!accepted) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Não foi possível solicitar um novo código."
            );
        }

        return ResponseEntity
                .accepted()
                .cacheControl(CacheControl.noStore())
                .build();
    }
}
