package com.spaflow.website.adapter.in.web;

import com.spaflow.tenant.domain.model.EstablishmentSegment;
import com.spaflow.website.application.port.in.WebsiteUseCase;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/website/public")
public class PublicWebsiteController {

    private final WebsiteUseCase website;

    public PublicWebsiteController(
            WebsiteUseCase website
    ) {
        this.website = website;
    }

    @GetMapping("/platform")
    public ResponseEntity<WebsiteUseCase.PublicPage> platform() {

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(website.publicPlatform());
    }

    @GetMapping("/establishments/{slug}")
    public ResponseEntity<WebsiteUseCase.PublicPage> establishment(
            @PathVariable String slug
    ) {

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(website.publicTenant(slug));
    }

    @GetMapping("/establishments")
    public ResponseEntity<WebsiteUseCase.DirectoryPage> directory(

            @RequestParam(defaultValue = "")
            String search,

            @RequestParam(required = false)
            EstablishmentSegment segment,

            @RequestParam(defaultValue = "0")
            int page,

            @RequestParam(defaultValue = "20")
            int size
    ) {

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(
                        website.directory(
                                search,
                                segment,
                                page,
                                size
                        )
                );
    }
}
