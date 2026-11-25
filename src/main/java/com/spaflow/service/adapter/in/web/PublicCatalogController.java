package com.spaflow.service.adapter.in.web;

import com.spaflow.service.application.port.out.PublicCatalogQueryPort.PublicProfessional;
import com.spaflow.service.application.port.out.PublicCatalogQueryPort.PublicService;
import com.spaflow.service.application.usecase.PublicCatalogApplicationService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/public/{slug}")
public class PublicCatalogController {

    private final PublicCatalogApplicationService catalog;

    public PublicCatalogController(
            PublicCatalogApplicationService catalog
    ) {
        this.catalog = catalog;
    }

    @GetMapping("/services")
    public ResponseEntity<List<PublicService>> services(
            @PathVariable String slug
    ) {
        return ResponseEntity.ok(
                catalog.listServices(slug)
        );
    }

    @GetMapping("/professionals")
    public ResponseEntity<List<PublicProfessional>> professionals(
            @PathVariable String slug,
            @RequestParam UUID serviceId
    ) {
        return ResponseEntity.ok(
                catalog.listProfessionals(slug, serviceId)
        );
    }
}
