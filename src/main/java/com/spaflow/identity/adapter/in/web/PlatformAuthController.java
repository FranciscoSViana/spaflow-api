package com.spaflow.identity.adapter.in.web;

import com.spaflow.identity.adapter.in.web.dto.PlatformAuthResponse;
import com.spaflow.identity.adapter.in.web.dto.PlatformLoginRequest;
import com.spaflow.identity.application.port.in.IssuePlatformLoginSessionUseCase;
import com.spaflow.identity.application.port.in.IssuedScopedSession;
import com.spaflow.identity.application.port.in.PlatformRefreshSessionUseCase;
import com.spaflow.identity.application.port.in.SecurityRequestContext;
import com.spaflow.shared.adapter.in.web.ClientIpResolver;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Clock;
import java.time.Duration;

@RestController
@RequestMapping("/api/v1/platform/auth")
@Tag(
        name = "Autenticação da plataforma",
        description = "Sessões administrativas globais."
)
public class PlatformAuthController {

    private static final String REFRESH_COOKIE_NAME =
            "spaflow_platform_refresh";

    private static final String REFRESH_COOKIE_PATH =
            "/api/v1/platform/auth";

    private final IssuePlatformLoginSessionUseCase loginUseCase;
    private final PlatformRefreshSessionUseCase refreshUseCase;
    private final Clock clock;
    private final ClientIpResolver clientIpResolver;

    public PlatformAuthController(
            IssuePlatformLoginSessionUseCase loginUseCase,
            PlatformRefreshSessionUseCase refreshUseCase,
            Clock clock,
            ClientIpResolver clientIpResolver
    ) {
        this.loginUseCase = loginUseCase;
        this.refreshUseCase = refreshUseCase;
        this.clock = clock;
        this.clientIpResolver = clientIpResolver;
    }

    @PostMapping("/login")
    @Operation(summary = "Autenticar administrador global")
    public ResponseEntity<PlatformAuthResponse> login(
            @Valid @RequestBody PlatformLoginRequest request,
            HttpServletRequest servletRequest
    ) {

        IssuedScopedSession session = loginUseCase.issue(
                request.email(),
                request.password(),
                createSecurityContext(servletRequest)
        );

        return createSessionResponse(session);
    }

    @PostMapping("/refresh")
    @Operation(summary = "Renovar sessão global")
    public ResponseEntity<PlatformAuthResponse> refresh(
            @CookieValue(
                    name = REFRESH_COOKIE_NAME,
                    required = false
            ) String rawRefreshToken,
            HttpServletRequest servletRequest
    ) {

        IssuedScopedSession session = refreshUseCase.rotate(
                rawRefreshToken,
                createSecurityContext(servletRequest)
        );

        return createSessionResponse(session);
    }

    @PostMapping("/logout")
    @Operation(summary = "Encerrar sessão global")
    public ResponseEntity<Void> logout(
            @CookieValue(
                    name = REFRESH_COOKIE_NAME,
                    required = false
            ) String rawRefreshToken,
            HttpServletRequest servletRequest
    ) {

        refreshUseCase.revoke(
                rawRefreshToken,
                createSecurityContext(servletRequest)
        );

        return ResponseEntity.noContent()
                .cacheControl(CacheControl.noStore())
                .header(
                        HttpHeaders.SET_COOKIE,
                        buildCookie(
                                "",
                                Duration.ZERO
                        ).toString()
                )
                .build();
    }

    private ResponseEntity<PlatformAuthResponse>
    createSessionResponse(IssuedScopedSession session) {

        Duration remaining = Duration.between(
                clock.instant(),
                session.refreshExpiresAt()
        );

        Duration maxAge = remaining.isNegative()
                ? Duration.ZERO
                : Duration.ofSeconds(
                remaining.getSeconds()
        );

        ResponseCookie cookie = buildCookie(
                session.refreshToken(),
                maxAge
        );

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(
                        HttpHeaders.SET_COOKIE,
                        cookie.toString()
                )
                .body(
                        PlatformAuthResponse.from(session)
                );
    }

    private ResponseCookie buildCookie(
            String value,
            Duration maxAge
    ) {

        return ResponseCookie
                .from(REFRESH_COOKIE_NAME, value)
                .httpOnly(true)
                .secure(true)
                .sameSite("Strict")
                .path(REFRESH_COOKIE_PATH)
                .maxAge(maxAge)
                .build();
    }

    private SecurityRequestContext createSecurityContext(
            HttpServletRequest request
    ) {

        return new SecurityRequestContext(
                clientIpResolver.resolve(request),
                request.getHeader(HttpHeaders.USER_AGENT)
        );
    }
}
