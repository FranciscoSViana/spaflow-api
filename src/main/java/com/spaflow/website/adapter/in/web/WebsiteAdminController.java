package com.spaflow.website.adapter.in.web;

import com.spaflow.website.application.port.in.WebsiteUseCase;
import com.spaflow.website.domain.model.WebsiteContent;
import com.spaflow.website.domain.model.WebsiteKey;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/website/admin/{siteKey}")
public class WebsiteAdminController {

    private static final String READ =
            "@websiteAuthorization.canRead(authentication, #siteKey)";

    private static final String MANAGE =
            "@websiteAuthorization.canManage(authentication, #siteKey)";

    private final WebsiteUseCase website;

    public WebsiteAdminController(
            WebsiteUseCase website
    ) {
        this.website = website;
    }

    @GetMapping
    @PreAuthorize(READ)
    public ResponseEntity<WebsiteUseCase.EditorState> getEditor(
            @PathVariable String siteKey
    ) {

        return noStore(
                website.getEditor(
                        WebsiteKey.parse(siteKey)
                )
        );
    }

    @PutMapping("/draft")
    @PreAuthorize(MANAGE)
    public ResponseEntity<WebsiteUseCase.EditorState> save(
            @PathVariable String siteKey,
            @Valid @RequestBody SaveDraftRequest request,
            Authentication authentication
    ) {

        return noStore(
                website.save(
                        WebsiteKey.parse(siteKey),
                        request.expectedRevision(),
                        request.content(),
                        actor(authentication)
                )
        );
    }

    @PostMapping("/publish")
    @PreAuthorize(MANAGE)
    public ResponseEntity<WebsiteUseCase.EditorState> publish(
            @PathVariable String siteKey,
            @Valid @RequestBody RevisionRequest request,
            Authentication authentication
    ) {

        return noStore(
                website.publish(
                        WebsiteKey.parse(siteKey),
                        request.expectedRevision(),
                        actor(authentication)
                )
        );
    }

    @PostMapping("/unpublish")
    @PreAuthorize(MANAGE)
    public ResponseEntity<WebsiteUseCase.EditorState> unpublish(
            @PathVariable String siteKey,
            @Valid @RequestBody RevisionRequest request,
            Authentication authentication
    ) {

        return noStore(
                website.unpublish(
                        WebsiteKey.parse(siteKey),
                        request.expectedRevision(),
                        actor(authentication)
                )
        );
    }

    @GetMapping("/versions")
    @PreAuthorize(READ)
    public ResponseEntity<List<WebsiteUseCase.VersionSummary>> history(
            @PathVariable String siteKey,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {

        return noStore(
                website.history(
                        WebsiteKey.parse(siteKey),
                        page,
                        size
                )
        );
    }

    @GetMapping("/versions/{version}")
    @PreAuthorize(READ)
    public ResponseEntity<WebsiteUseCase.VersionDetails> version(
            @PathVariable String siteKey,
            @PathVariable int version
    ) {

        return noStore(
                website.getVersion(
                        WebsiteKey.parse(siteKey),
                        version
                )
        );
    }

    @PostMapping("/restore")
    @PreAuthorize(MANAGE)
    public ResponseEntity<WebsiteUseCase.EditorState> restore(
            @PathVariable String siteKey,
            @Valid @RequestBody RestoreRequest request,
            Authentication authentication
    ) {

        return noStore(
                website.restore(
                        WebsiteKey.parse(siteKey),
                        request.expectedRevision(),
                        request.sourceVersion(),
                        actor(authentication)
                )
        );
    }

    private UUID actor(Authentication authentication) {

        if (!(authentication instanceof JwtAuthenticationToken token)
                || !authentication.isAuthenticated()) {

            throw new org.springframework.security.access.AccessDeniedException(
                    "Identidade inválida."
            );
        }

        try {

            return UUID.fromString(
                    token.getToken().getSubject()
            );

        } catch (IllegalArgumentException
                 | NullPointerException exception) {

            throw new org.springframework.security.access.AccessDeniedException(
                    "Identidade inválida."
            );
        }
    }

    private <T> ResponseEntity<T> noStore(T body) {

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(body);
    }

    public record SaveDraftRequest(

            @NotNull
            @PositiveOrZero
            Long expectedRevision,

            @NotNull
            WebsiteContent content

    ) {
    }

    public record RevisionRequest(

            @NotNull
            @PositiveOrZero
            Long expectedRevision

    ) {
    }

    public record RestoreRequest(

            @NotNull
            @PositiveOrZero
            Long expectedRevision,

            @NotNull
            @Positive
            Integer sourceVersion

    ) {
    }
}
