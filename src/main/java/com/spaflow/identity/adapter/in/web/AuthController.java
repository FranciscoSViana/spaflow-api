package com.spaflow.identity.adapter.in.web;

import com.spaflow.identity.adapter.in.web.dto.LoginRequest;
import com.spaflow.identity.adapter.in.web.dto.LoginResponse;
import com.spaflow.identity.adapter.in.web.dto.RefreshResponse;
import com.spaflow.identity.application.port.in.*;
import com.spaflow.identity.application.port.out.AccessTokenPort;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;

@RestController
@RequestMapping("/api/v1/auth")
@Tag(
        name = "Autenticação",
        description = "Login, renovação e encerramento de sessões."
)
public class AuthController {

    private static final String REFRESH_COOKIE_NAME =
            "spaflow_refresh";

    private static final Duration REFRESH_TTL =
            Duration.ofDays(7);

    private final IssueLoginSessionUseCase issueLoginSessionUseCase;
    private final RotateRefreshTokenUseCase rotateRefreshTokenUseCase;
    private final RevokeRefreshSessionUseCase revokeRefreshSessionUseCase;
    private final AccessTokenPort accessTokenPort;

    public AuthController(
            IssueLoginSessionUseCase issueLoginSessionUseCase, RotateRefreshTokenUseCase rotateRefreshTokenUseCase, RevokeRefreshSessionUseCase revokeRefreshSessionUseCase, AccessTokenPort accessTokenPort
    ) {
        this.issueLoginSessionUseCase = issueLoginSessionUseCase;
        this.rotateRefreshTokenUseCase = rotateRefreshTokenUseCase;
        this.revokeRefreshSessionUseCase = revokeRefreshSessionUseCase;
        this.accessTokenPort = accessTokenPort;
    }

    @PostMapping("/login")
    @Operation(summary = "Autenticar usuário")
    public ResponseEntity<LoginResponse> login(
            @Valid @RequestBody LoginRequest request
    ) {

        LoginCommand command = new LoginCommand(
                request.email(),
                request.password(),
                request.tenantId()
        );

        IssuedLoginSession session =
                issueLoginSessionUseCase.issue(command);

        ResponseCookie refreshCookie = ResponseCookie
                .from(
                        REFRESH_COOKIE_NAME,
                        session.refreshToken()
                )
                .httpOnly(true)
                .secure(true)
                .sameSite("Strict")
                .path("/api/v1/auth")
                .maxAge(REFRESH_TTL)
                .build();

        return ResponseEntity.ok()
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

        String accessToken =
                accessTokenPort.issue(
                        rotated.identity()
                );

        ResponseCookie refreshCookie = ResponseCookie
                .from(
                        REFRESH_COOKIE_NAME,
                        rotated.refreshToken()
                )
                .httpOnly(true)
                .secure(true)
                .sameSite("Strict")
                .path("/api/v1/auth")
                .maxAge(REFRESH_TTL)
                .build();

        return ResponseEntity.ok()
                .header(
                        HttpHeaders.SET_COOKIE,
                        refreshCookie.toString()
                )
                .body(
                        RefreshResponse.from(
                                accessToken,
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

        ResponseCookie expiredCookie = ResponseCookie
                .from(REFRESH_COOKIE_NAME, "")
                .httpOnly(true)
                .secure(true)
                .sameSite("Strict")
                .path("/api/v1/auth")
                .maxAge(Duration.ZERO)
                .build();

        return ResponseEntity.noContent()
                .header(
                        HttpHeaders.SET_COOKIE,
                        expiredCookie.toString()
                )
                .build();
    }
}
