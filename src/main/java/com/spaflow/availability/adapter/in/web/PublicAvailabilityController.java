package com.spaflow.availability.adapter.in.web;

import com.spaflow.availability.application.usecase.PublicAvailabilityApplicationService;
import com.spaflow.availability.domain.model.AvailableSlot;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/public/{slug}/availability")
public class PublicAvailabilityController {

    private final PublicAvailabilityApplicationService service;

    public PublicAvailabilityController(
            PublicAvailabilityApplicationService service
    ) {
        this.service = service;
    }

    @GetMapping
    public ResponseEntity<List<AvailableSlot>> find(
            @PathVariable String slug,
            @RequestParam UUID serviceId,
            @RequestParam UUID professionalId,
            @RequestParam
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
            LocalDate date
    ) {
        return ResponseEntity.ok(
                service.execute(
                        slug,
                        serviceId,
                        professionalId,
                        date
                )
        );
    }
}
