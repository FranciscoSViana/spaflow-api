package com.spaflow.access.adapter.in.web;

import com.spaflow.access.application.port.in.SupportGrantUseCase;
import com.spaflow.access.domain.model.SupportGrant;
import com.spaflow.access.domain.model.SupportGrantPermission;
import com.spaflow.access.domain.model.SupportGrantStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/access/platform/support-grants")
public class SupportGrantController {

    private final SupportGrantUseCase useCase;

    public SupportGrantController(
            SupportGrantUseCase useCase
    ) {

        this.useCase = useCase;
    }

    public record CreateSupportGrantRequest(

            @NotNull
            UUID userId,

            @NotNull
            UUID tenantId,

            @NotBlank
            @Size(max = 500)
            String reason,

            @NotNull
            Instant expiresAt,

            @NotNull
            @Size(min = 1, max = 50)
            List<
                    @NotBlank
                    @Size(max = 150)
                            String
                    > permissionCodes
    ) {
    }

    public record SupportGrantPermissionResponse(

            String code,

            String description
    ) {

        static SupportGrantPermissionResponse from(
                SupportGrantPermission permission
        ) {

            return new SupportGrantPermissionResponse(
                    permission.code(),
                    permission.description()
            );
        }
    }

    public record SupportGrantResponse(

            UUID id,

            UUID userId,

            UUID tenantId,

            UUID grantedBy,

            String reason,

            Instant expiresAt,

            Instant revokedAt,

            Instant createdAt,

            SupportGrantStatus status,

            List<String> permissionCodes
    ) {

        static SupportGrantResponse from(
                SupportGrant grant,
                Instant now
        ) {

            return new SupportGrantResponse(
                    grant.id(),
                    grant.userId(),
                    grant.tenantId(),
                    grant.grantedBy(),
                    grant.reason(),
                    grant.expiresAt(),
                    grant.revokedAt(),
                    grant.createdAt(),
                    grant.statusAt(now),
                    grant.permissionCodes()
            );
        }
    }

    public record SupportGrantPageResponse(

            List<SupportGrantResponse> content,

            int page,

            int size,

            long totalElements,

            long totalPages
    ) {
    }

    @GetMapping("/permissions")
    public ResponseEntity<List<SupportGrantPermissionResponse>>
    findAllowedPermissions(
            Authentication authentication
    ) {

        List<SupportGrantPermissionResponse> response =
                useCase.findAllowedPermissions(authentication)
                        .stream()
                        .map(
                                SupportGrantPermissionResponse::from
                        )
                        .toList();

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(response);
    }

    @PostMapping
    public ResponseEntity<SupportGrantResponse> create(
            Authentication authentication,

            @Valid @RequestBody
            CreateSupportGrantRequest request
    ) {

        SupportGrant grant = useCase.create(
                authentication,
                new SupportGrantUseCase.GrantCommand(
                        request.userId(),
                        request.tenantId(),
                        request.reason(),
                        request.expiresAt(),
                        request.permissionCodes()
                )
        );

        return ResponseEntity
                .status(HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .body(
                        SupportGrantResponse.from(
                                grant,
                                Instant.now()
                        )
                );
    }

    @GetMapping("/{grantId}")
    public ResponseEntity<SupportGrantResponse> findById(
            Authentication authentication,
            @PathVariable UUID grantId
    ) {

        SupportGrant grant = useCase.findById(
                authentication,
                grantId
        );

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(
                        SupportGrantResponse.from(
                                grant,
                                Instant.now()
                        )
                );
    }

    @GetMapping
    public ResponseEntity<SupportGrantPageResponse> findAll(

            Authentication authentication,

            @RequestParam(required = false)
            UUID userId,

            @RequestParam(required = false)
            UUID tenantId,

            @RequestParam(required = false)
            SupportGrantStatus status,

            @RequestParam(defaultValue = "0")
            int page,

            @RequestParam(defaultValue = "20")
            int size
    ) {

        SupportGrantUseCase.GrantPage result =
                useCase.findAll(
                        authentication,
                        userId,
                        tenantId,
                        status,
                        page,
                        size
                );

        Instant now = Instant.now();

        List<SupportGrantResponse> content =
                result.content()
                        .stream()
                        .map(grant ->
                                SupportGrantResponse.from(
                                        grant,
                                        now
                                )
                        )
                        .toList();

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(
                        new SupportGrantPageResponse(
                                content,
                                result.page(),
                                result.size(),
                                result.totalElements(),
                                result.totalPages()
                        )
                );
    }

    @PatchMapping("/{grantId}/revoke")
    public ResponseEntity<Void> revoke(
            Authentication authentication,
            @PathVariable UUID grantId
    ) {

        useCase.revoke(
                authentication,
                grantId
        );

        return ResponseEntity.noContent()
                .cacheControl(CacheControl.noStore())
                .build();
    }
}
