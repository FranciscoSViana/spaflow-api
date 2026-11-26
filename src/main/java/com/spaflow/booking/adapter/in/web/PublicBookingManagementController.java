package com.spaflow.booking.adapter.in.web;

import com.spaflow.booking.adapter.in.web.dto.CancelPublicBookingRequest;
import com.spaflow.booking.adapter.in.web.dto.PublicBookingManagementResponse;
import com.spaflow.booking.application.usecase.CancelPublicBookingUseCase;
import com.spaflow.booking.application.usecase.GetPublicBookingUseCase;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/public/{slug}/bookings/{bookingId}")
public class PublicBookingManagementController {

    private final GetPublicBookingUseCase getBooking;

    private final CancelPublicBookingUseCase cancelBooking;

    private final PublicBookingBearerTokenResolver tokenResolver;

    public PublicBookingManagementController(
            GetPublicBookingUseCase getBooking,
            CancelPublicBookingUseCase cancelBooking,
            PublicBookingBearerTokenResolver tokenResolver
    ) {

        this.getBooking = getBooking;
        this.cancelBooking = cancelBooking;
        this.tokenResolver = tokenResolver;
    }

    @GetMapping
    public ResponseEntity<PublicBookingManagementResponse> find(
            @PathVariable String slug,
            @PathVariable UUID bookingId,
            HttpServletRequest request
    ) {

        String rawToken = tokenResolver.resolve(request);

        var result = getBooking.execute(
                slug,
                bookingId,
                rawToken
        );

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(
                        PublicBookingManagementResponse.from(result)
                );
    }

    @PostMapping("/cancel")
    public ResponseEntity<CancelPublicBookingUseCase.Result> cancel(
            @PathVariable String slug,
            @PathVariable UUID bookingId,
            @Valid @RequestBody(required = false)
            CancelPublicBookingRequest body,
            HttpServletRequest request
    ) {

        String rawToken = tokenResolver.resolve(request);

        var result = cancelBooking.execute(
                slug,
                bookingId,
                rawToken,
                body == null ? null : body.reason()
        );

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(result);
    }
}
