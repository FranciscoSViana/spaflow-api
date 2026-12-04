package com.spaflow.identity.adapter.in.web;

import com.spaflow.identity.adapter.in.web.dto.LoginRequest;
import com.spaflow.identity.adapter.in.web.dto.LoginResponse;
import com.spaflow.identity.adapter.in.web.dto.RefreshResponse;
import com.spaflow.identity.application.port.in.*;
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
        description = "Login, renovação e encerramento de sessões."
)
public class AuthController {

    private static final String REFRESH_COOKIE_NAME = "spaflow_refresh";

    private static final String REFRESH_COOKIE_PATH = "/api/v1/auth";

    private final IssueLoginSessionUseCase issueLoginSessionUseCase;
    private final RotateRefreshTokenUseCase rotateRefreshTokenUseCase;
    private final RevokeRefreshSessionUseCase revokeRefreshSessionUseCase;
    private final Clock clock;

    public AuthController(
            IssueLoginSessionUseCase issueLoginSessionUseCase,
            RotateRefreshTokenUseCase rotateRefreshTokenUseCase,
            RevokeRefreshSessionUseCase revokeRefreshSessionUseCase,
            Clock clock
    ) {
        this.issueLoginSessionUseCase = issueLoginSessionUseCase;
        this.rotateRefreshTokenUseCase = rotateRefreshTokenUseCase;
        this.revokeRefreshSessionUseCase = revokeRefreshSessionUseCase;
        this.clock = clock;
    }

    @PostMapping("/login")
    @Operation(summary = "Autenticar usuário")
    public ResponseEntity<LoginResponse> login(
            @Valid @RequestBody LoginRequest request,
            HttpServletRequest servletRequest
    ) {

        LoginCommand command = new LoginCommand(
                request.email(),
                request.password(),
                request.tenantId()
        );

        SecurityRequestContext context =
                createSecurityContext(servletRequest);

        IssuedLoginSession session =
                issueLoginSessionUseCase.issue(
                        command,
                        context
                );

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

    @PostMapping("/refresh")
    @Operation(summary = "Renovar access token")
    public ResponseEntity<RefreshResponse> refresh(
            @CookieValue(
                    name = REFRESH_COOKIE_NAME,
                    required = false
            ) String rawRefreshToken
    ) {

        RotatedRefreshToken rotated =
                rotateRefreshTokenUseCase.rotate(
                        rawRefreshToken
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
            ) String rawRefreshToken
    ) {

        revokeRefreshSessionUseCase.revoke(
                rawRefreshToken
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
                : Duration.ofSeconds(remaining.getSeconds());

        return buildCookie(refreshToken, maxAge);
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
                request.getRemoteAddr(),
                request.getHeader(HttpHeaders.USER_AGENT)
        );
    }
}
