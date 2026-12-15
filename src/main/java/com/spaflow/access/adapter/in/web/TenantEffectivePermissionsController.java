package com.spaflow.access.adapter.in.web;

import com.spaflow.access.application.port.in.GetTenantEffectivePermissionsUseCase;
import com.spaflow.access.domain.model.TenantEffectivePermissions;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/access/me")
public class TenantEffectivePermissionsController {

    private final GetTenantEffectivePermissionsUseCase useCase;

    public TenantEffectivePermissionsController(
            GetTenantEffectivePermissionsUseCase useCase
    ) {

        this.useCase = useCase;
    }

    @GetMapping("/permissions")
    public ResponseEntity<TenantEffectivePermissions> findPermissions(
            Authentication authentication
    ) {

        TenantEffectivePermissions response =
                useCase.execute(authentication);

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(response);
    }
}
