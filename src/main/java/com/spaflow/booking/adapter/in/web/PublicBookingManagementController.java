package com.spaflow.booking.adapter.in.web;

import com.spaflow.booking.adapter.in.web.dto.*;
import com.spaflow.booking.application.usecase.CancelPublicBookingUseCase;
import com.spaflow.booking.application.usecase.FindPublicBookingRescheduleAvailabilityUseCase;
import com.spaflow.booking.application.usecase.GetPublicBookingUseCase;
import com.spaflow.booking.application.usecase.ReschedulePublicBookingUseCase;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/public/{slug}/bookings/{bookingId}")
public class PublicBookingManagementController {

    private final GetPublicBookingUseCase getBooking;

    private final CancelPublicBookingUseCase cancelBooking;

    private final PublicBookingBearerTokenResolver tokenResolver;

    private final ReschedulePublicBookingUseCase rescheduleBooking;

    private final FindPublicBookingRescheduleAvailabilityUseCase rescheduleAvailability;

    public PublicBookingManagementController(
            GetPublicBookingUseCase getBooking,
            CancelPublicBookingUseCase cancelBooking,
            PublicBookingBearerTokenResolver tokenResolver,
            ReschedulePublicBookingUseCase rescheduleBooking, FindPublicBookingRescheduleAvailabilityUseCase rescheduleAvailability
    ) {

        this.getBooking = getBooking;
        this.cancelBooking = cancelBooking;
        this.tokenResolver = tokenResolver;
        this.rescheduleBooking = rescheduleBooking;
        this.rescheduleAvailability = rescheduleAvailability;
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

    @GetMapping("/availability")
    public ResponseEntity<PublicBookingRescheduleAvailabilityResponse>
    findRescheduleAvailability(

            @PathVariable String slug,

            @PathVariable UUID bookingId,

            @RequestParam
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
            LocalDate from,

            @RequestParam
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
            LocalDate to,

            HttpServletRequest request
    ) {

        String rawToken = tokenResolver.resolve(request);

        var result = rescheduleAvailability.execute(
                slug,
                bookingId,
                rawToken,
                from,
                to
        );

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(
                        PublicBookingRescheduleAvailabilityResponse
                                .from(result)
                );
    }

    @PostMapping("/reschedule")
    public ResponseEntity<ReschedulePublicBookingResponse> reschedule(

            @PathVariable String slug,

            @PathVariable UUID bookingId,

            @RequestHeader("Idempotency-Key")
            UUID idempotencyKey,

            @Valid
            @RequestBody
            ReschedulePublicBookingRequest body,

            HttpServletRequest request

    ) {

        String rawToken = tokenResolver.resolve(request);

        var result = rescheduleBooking.execute(
                slug,
                bookingId,
                rawToken,
                idempotencyKey,
                body.expectedStart(),
                body.expectedScheduleRevision(),
                body.start(),
                body.reason()
        );

        return ResponseEntity
                .ok()
                .cacheControl(CacheControl.noStore())
                .body(
                        ReschedulePublicBookingResponse.from(result)
                );
    }
}
