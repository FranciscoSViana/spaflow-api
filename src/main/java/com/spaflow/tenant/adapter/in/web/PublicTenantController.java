package com.spaflow.tenant.adapter.in.web;

import com.spaflow.tenant.application.usecase.FindPublicTenantUseCase;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/public")
public class PublicTenantController {

    private final FindPublicTenantUseCase useCase;

    public PublicTenantController(
            FindPublicTenantUseCase useCase
    ) {
        this.useCase = useCase;
    }

    @GetMapping("/{slug}")
    public ResponseEntity<PublicTenantResponse> find(
            @PathVariable String slug
    ) {
        var tenant = useCase.execute(slug);

        return ResponseEntity.ok(
                new PublicTenantResponse(
                        tenant.slug(),
                        tenant.publicName(),
                        tenant.logoUrl(),
                        tenant.primaryColor(),
                        tenant.secondaryColor(),
                        tenant.timezone()
                )
        );
    }

    public record PublicTenantResponse(
            String slug,
            String publicName,
            String logoUrl,
            String primaryColor,
            String secondaryColor,
            String timezone
    ) {
    }
}
