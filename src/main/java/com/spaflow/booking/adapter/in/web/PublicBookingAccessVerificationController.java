package com.spaflow.booking.adapter.in.web;

import com.spaflow.booking.adapter.in.web.dto.StartPublicBookingAccessVerificationRequest;
import com.spaflow.booking.adapter.in.web.dto.StartPublicBookingAccessVerificationResponse;
import com.spaflow.booking.adapter.in.web.dto.VerifyPublicBookingAccessRequest;
import com.spaflow.booking.adapter.in.web.dto.VerifyPublicBookingAccessResponse;
import com.spaflow.booking.application.usecase.PublicBookingAccessVerificationService;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

import static org.springframework.http.HttpStatus.BAD_REQUEST;

@RestController
@RequestMapping(
        "/api/v1/public/{slug}/bookings/{bookingId}/access-verifications"
)
public class PublicBookingAccessVerificationController {

    private final PublicBookingAccessVerificationService service;

    public PublicBookingAccessVerificationController(
            PublicBookingAccessVerificationService service
    ) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<
            StartPublicBookingAccessVerificationResponse
            > start(

            @PathVariable String slug,

            @PathVariable UUID bookingId,

            @Valid @RequestBody
            StartPublicBookingAccessVerificationRequest request
    ) {

        var result = service.start(
                slug,
                bookingId,
                request.contact()
        );

        return ResponseEntity.accepted()
                .cacheControl(CacheControl.noStore())
                .body(
                        new StartPublicBookingAccessVerificationResponse(
                                result.verificationId(),
                                result.expiresAt()
                        )
                );
    }

    @PostMapping("/{verificationId}/verify")
    public ResponseEntity<
            VerifyPublicBookingAccessResponse
            > verify(

            @PathVariable String slug,

            @PathVariable UUID bookingId,

            @PathVariable UUID verificationId,

            @Valid @RequestBody
            VerifyPublicBookingAccessRequest request
    ) {

        var result = service.verify(
                slug,
                bookingId,
                verificationId,
                request.code()
        );

        if (!result.verified()) {

            throw new ResponseStatusException(
                    BAD_REQUEST,
                    "Código inválido ou expirado."
            );
        }

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(
                        new VerifyPublicBookingAccessResponse(
                                true,
                                result.accessToken(),
                                result.expiresAt()
                        )
                );
    }

    @PostMapping("/{verificationId}/resend")
    public ResponseEntity<Void> resend(

            @PathVariable String slug,

            @PathVariable UUID bookingId,

            @PathVariable UUID verificationId,

            @Valid @RequestBody
            StartPublicBookingAccessVerificationRequest request
    ) {

        service.resend(
                slug,
                bookingId,
                verificationId,
                request.contact()
        );

        return ResponseEntity.accepted()
                .cacheControl(CacheControl.noStore())
                .build();
    }
}
