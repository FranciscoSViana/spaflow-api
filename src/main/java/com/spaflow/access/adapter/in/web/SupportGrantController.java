package com.spaflow.access.adapter.in.web;

import com.spaflow.access.application.port.in.SupportGrantUseCase;
import com.spaflow.access.domain.model.SupportGrant;
import com.spaflow.access.domain.model.SupportGrantPermission;
import com.spaflow.access.domain.model.SupportGrantStatus;
import com.spaflow.shared.application.port.out.BusinessRecordNumberQueryPort;
import com.spaflow.shared.application.port.out.BusinessRecordNumberQueryPort.TenantRecordType;
import com.spaflow.shared.application.port.out.RecordIdentityQueryPort;
import com.spaflow.shared.application.port.out.RecordIdentityQueryPort.Identity;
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
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/access/platform/support-grants")
public class SupportGrantController {

    private final SupportGrantUseCase useCase;
    private final BusinessRecordNumberQueryPort numbers;
    private final RecordIdentityQueryPort identities;

    public SupportGrantController(
            SupportGrantUseCase useCase,
            BusinessRecordNumberQueryPort numbers,
            RecordIdentityQueryPort identities
    ) {
        this.useCase = useCase;
        this.numbers = numbers;
        this.identities = identities;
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

            List<String> permissionCodes,
            String recordNumber,
            Identity userIdentity,
            Identity tenantIdentity,
            Identity grantedByIdentity
    ) {

        static SupportGrantResponse from(
                SupportGrant grant,
                Instant now,
                String recordNumber,
                Identity userIdentity,
                Identity tenantIdentity,
                Identity grantedByIdentity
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
                    grant.permissionCodes(),
                    recordNumber,
                    userIdentity,
                    tenantIdentity,
                    grantedByIdentity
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
                        responses(List.of(grant), Instant.now()).getFirst()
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
                        responses(List.of(grant), Instant.now()).getFirst()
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

        List<SupportGrantResponse> content = responses(result.content(), now);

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

    private List<SupportGrantResponse> responses(List<SupportGrant> grants, Instant now) {
        if (grants.isEmpty()) return List.of();

        Map<UUID, Identity> users = identities.platformUsers(grants.stream()
                .flatMap(grant -> Stream.of(grant.userId(), grant.grantedBy()))
                .distinct().toList());
        Map<UUID, Identity> tenants = identities.platformTenants(grants.stream()
                .map(SupportGrant::tenantId).distinct().toList());

        // Grant numbers are scoped by tenant, even for platform administrators.
        Map<UUID, Map<UUID, String>> numbersByTenant = grants.stream()
                .collect(Collectors.groupingBy(SupportGrant::tenantId))
                .entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, entry ->
                        numbers.tenantNumbers(TenantRecordType.SUPPORT_GRANT, entry.getKey(),
                                entry.getValue().stream().map(SupportGrant::id).toList())));

        return grants.stream().map(grant -> SupportGrantResponse.from(
                grant, now, BusinessRecordNumberQueryPort.requireNumber(
                        numbersByTenant.get(grant.tenantId()), grant.id()),
                users.get(grant.userId()), tenants.get(grant.tenantId()),
                users.get(grant.grantedBy()))).toList();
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
