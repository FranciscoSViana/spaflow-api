package com.spaflow.booking.adapter.in.web;

import com.spaflow.booking.adapter.in.web.dto.CreatePublicBookingRequest;
import com.spaflow.booking.adapter.in.web.dto.PublicBookingResponse;
import com.spaflow.booking.application.usecase.CreatePublicBookingUseCase;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping(
        value = "/api/v1/public/{slug}/bookings",
        produces = MediaType.APPLICATION_JSON_VALUE
)
@Tag(
        name = "Public Booking",
        description = "Agendamento público de clientes verificados"
)
public class PublicBookingController {

    private final CreatePublicBookingUseCase createBooking;

    public PublicBookingController(
            CreatePublicBookingUseCase createBooking
    ) {
        this.createBooking = createBooking;
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(
            summary = "Criar agendamento público"
    )
    @ApiResponse(
            responseCode = "201",
            description = "Agendamento criado"
    )
    @ApiResponse(
            responseCode = "200",
            description = "Repetição idempotente"
    )
    @ApiResponse(
            responseCode = "400",
            description = "Solicitação ou verificação inválida"
    )
    @ApiResponse(
            responseCode = "404",
            description = "Estabelecimento indisponível"
    )
    @ApiResponse(
            responseCode = "409",
            description = "Conflito de agendamento ou identidade"
    )
    public ResponseEntity<PublicBookingResponse> create(
            @PathVariable String slug,
            @RequestHeader("Idempotency-Key") UUID key,
            @Valid @RequestBody CreatePublicBookingRequest request
    ) {

        var command = new CreatePublicBookingUseCase.Command(
                request.verificationToken(),
                request.serviceId(),
                request.professionalId(),
                request.start(),
                request.customerMessage()
        );

        var result = createBooking.execute(
                slug,
                key,
                command
        );

        return ResponseEntity
                .status(
                        result.replayed()
                                ? HttpStatus.OK
                                : HttpStatus.CREATED
                )
                .cacheControl(CacheControl.noStore())
                .body(
                        PublicBookingResponse.from(
                                result.booking()
                        )
                );
    }
}
