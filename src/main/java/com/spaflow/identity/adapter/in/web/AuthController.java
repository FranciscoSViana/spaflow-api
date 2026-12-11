package com.spaflow.identity.adapter.in.web;

import com.spaflow.identity.adapter.in.web.dto.*;
import com.spaflow.identity.application.port.in.*;
import com.spaflow.shared.adapter.in.web.ClientIpResolver;
import com.spaflow.shared.application.usecase.RateLimitService;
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
import java.time.Instant;

@RestController
@RequestMapping("/api/v1/auth")
@Tag(
        name = "Autenticação",
        description = "Login, seleção de spa, renovação e encerramento de sessões."
)
public class AuthController {

    private static final String REFRESH_COOKIE_NAME =
            "spaflow_refresh";

    private static final String REFRESH_COOKIE_PATH =
            "/api/v1/auth";

    private final TenantLoginUseCase tenantLoginUseCase;

    private final RotateRefreshTokenUseCase rotateRefreshTokenUseCase;

    private final RevokeRefreshSessionUseCase revokeRefreshSessionUseCase;

    private final Clock clock;

    private final ClientIpResolver clientIpResolver;

    private final RateLimitService rateLimitService;

    public AuthController(
            TenantLoginUseCase tenantLoginUseCase,
            RotateRefreshTokenUseCase rotateRefreshTokenUseCase,
            RevokeRefreshSessionUseCase revokeRefreshSessionUseCase,
            Clock clock,
            ClientIpResolver clientIpResolver,
            RateLimitService rateLimitService
    ) {

        this.tenantLoginUseCase = tenantLoginUseCase;
        this.rotateRefreshTokenUseCase = rotateRefreshTokenUseCase;
        this.revokeRefreshSessionUseCase = revokeRefreshSessionUseCase;
        this.clock = clock;
        this.clientIpResolver = clientIpResolver;
        this.rateLimitService = rateLimitService;
    }

    @PostMapping("/login")
    @Operation(summary = "Autenticar administrador de spa")
    public ResponseEntity<?> login(
            @Valid @RequestBody LoginRequest request,
            HttpServletRequest servletRequest
    ) {

        TenantLoginResult result =
                tenantLoginUseCase.login(
                        request.email(),
                        request.password(),
                        request.tenantId(),
                        createSecurityContext(servletRequest)
                );

        return switch (result) {

            case TenantLoginResult.Authenticated authenticated -> authenticatedResponse(
                    authenticated.session()
            );

            case TenantLoginResult.SelectionRequired selection -> ResponseEntity.ok()
                    .cacheControl(CacheControl.noStore())
                    .body(
                            TenantSelectionResponse.from(
                                    selection
                            )
                    );
        };
    }

    @PostMapping("/select-tenant")
    @Operation(summary = "Selecionar estabelecimento autorizado")
    public ResponseEntity<LoginResponse> selectTenant(
            @Valid @RequestBody SelectTenantRequest request,
            HttpServletRequest servletRequest
    ) {

        rateLimitService.enforce(
                "TENANT_LOGIN_IP",
                clientIpResolver.resolve(servletRequest)
        );

        IssuedLoginSession session =
                tenantLoginUseCase.selectTenant(
                        request.selectionToken(),
                        request.tenantId(),
                        createSecurityContext(servletRequest)
                );

        return authenticatedResponse(session);
    }

    @PostMapping("/refresh")
    @Operation(summary = "Renovar access token")
    public ResponseEntity<RefreshResponse> refresh(
            @CookieValue(
                    name = REFRESH_COOKIE_NAME,
                    required = false
            ) String rawRefreshToken,
            HttpServletRequest servletRequest
    ) {

        RotatedRefreshToken rotated =
                rotateRefreshTokenUseCase.rotate(
                        rawRefreshToken,
                        createSecurityContext(servletRequest)
                );

        ResponseCookie refreshCookie =
                createRefreshCookie(
                        rotated.refreshToken(),
                        rotated.refreshExpiresAt()
                );

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(
                        HttpHeaders.SET_COOKIE,
                        refreshCookie.toString()
                )
                .body(
                        RefreshResponse.from(
                                rotated.accessToken(),
                                rotated.identity()
                        )
                );
    }

    @PostMapping("/logout")
    @Operation(summary = "Encerrar sessão")
    public ResponseEntity<Void> logout(
            @CookieValue(
                    name = REFRESH_COOKIE_NAME,
                    required = false
            ) String rawRefreshToken,
            HttpServletRequest servletRequest
    ) {

        revokeRefreshSessionUseCase.revoke(
                rawRefreshToken,
                createSecurityContext(servletRequest)
        );

        ResponseCookie expiredCookie =
                buildCookie("", Duration.ZERO);

        return ResponseEntity.noContent()
                .cacheControl(CacheControl.noStore())
                .header(
                        HttpHeaders.SET_COOKIE,
                        expiredCookie.toString()
                )
                .build();
    }

    private ResponseEntity<LoginResponse> authenticatedResponse(
            IssuedLoginSession session
    ) {

        ResponseCookie refreshCookie =
                createRefreshCookie(
                        session.refreshToken(),
                        session.refreshExpiresAt()
                );

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(
                        HttpHeaders.SET_COOKIE,
                        refreshCookie.toString()
                )
                .body(LoginResponse.from(session));
    }

    private ResponseCookie createRefreshCookie(
            String refreshToken,
            Instant expiresAt
    ) {

        Duration remaining = Duration.between(
                clock.instant(),
                expiresAt
        );

        Duration maxAge = remaining.isNegative()
                ? Duration.ZERO
                : Duration.ofSeconds(
                remaining.getSeconds()
        );

        return buildCookie(
                refreshToken,
                maxAge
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
