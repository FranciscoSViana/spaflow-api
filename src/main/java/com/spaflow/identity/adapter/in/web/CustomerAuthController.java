package com.spaflow.identity.adapter.in.web;

import com.spaflow.identity.adapter.in.web.dto.*;
import com.spaflow.identity.application.port.in.*;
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
@RequestMapping("/api/v1/customer/auth")
@Tag(
        name = "Autenticação do cliente",
        description = "Conta global e sessões de clientes."
)
public class CustomerAuthController {

    private static final String REFRESH_COOKIE_NAME =
            "spaflow_customer_refresh";

    private static final String REFRESH_COOKIE_PATH =
            "/api/v1/customer/auth";

    private final RegisterCustomerAccountUseCase registerUseCase;

    private final VerifyCustomerEmailUseCase verifyUseCase;

    private final RequestCustomerAccountTokenUseCase requestTokenUseCase;

    private final ResetCustomerPasswordUseCase resetPasswordUseCase;

    private final IssueCustomerLoginSessionUseCase loginUseCase;

    private final CustomerRefreshSessionUseCase refreshUseCase;

    private final Clock clock;

    private final ClientIpResolver clientIpResolver;

    public CustomerAuthController(
            RegisterCustomerAccountUseCase registerUseCase,
            VerifyCustomerEmailUseCase verifyUseCase,
            RequestCustomerAccountTokenUseCase requestTokenUseCase,
            ResetCustomerPasswordUseCase resetPasswordUseCase,
            IssueCustomerLoginSessionUseCase loginUseCase,
            CustomerRefreshSessionUseCase refreshUseCase,
            Clock clock,
            ClientIpResolver clientIpResolver
    ) {

        this.registerUseCase = registerUseCase;
        this.verifyUseCase = verifyUseCase;
        this.requestTokenUseCase = requestTokenUseCase;
        this.resetPasswordUseCase = resetPasswordUseCase;
        this.loginUseCase = loginUseCase;
        this.refreshUseCase = refreshUseCase;
        this.clock = clock;
        this.clientIpResolver = clientIpResolver;
    }

    @PostMapping("/register")
    @Operation(summary = "Cadastrar cliente global")
    public ResponseEntity<Void> register(
            @Valid @RequestBody CustomerRegisterRequest request
    ) {

        registerUseCase.register(
                request.fullName(),
                request.email(),
                request.password()
        );

        return accepted();
    }

    @PostMapping("/verify-email")
    @Operation(summary = "Confirmar e-mail e definir senha")
    public ResponseEntity<Void> verifyEmail(
            @Valid @RequestBody CustomerVerifyEmailRequest request
    ) {

        verifyUseCase.verify(
                request.token(),
                request.password()
        );

        return noContent();
    }

    @PostMapping("/resend-verification")
    @Operation(summary = "Reenviar confirmação de e-mail")
    public ResponseEntity<Void> resendVerification(
            @Valid @RequestBody CustomerEmailRequest request
    ) {

        requestTokenUseCase.resendVerification(
                request.email()
        );

        return accepted();
    }

    @PostMapping("/forgot-password")
    @Operation(summary = "Solicitar recuperação de senha")
    public ResponseEntity<Void> forgotPassword(
            @Valid @RequestBody CustomerEmailRequest request
    ) {

        requestTokenUseCase.requestPasswordReset(
                request.email()
        );

        return accepted();
    }

    @PostMapping("/reset-password")
    @Operation(summary = "Redefinir senha")
    public ResponseEntity<Void> resetPassword(
            @Valid @RequestBody CustomerResetPasswordRequest request
    ) {

        resetPasswordUseCase.reset(
                request.token(),
                request.newPassword()
        );

        return clearSession();
    }

    @PostMapping("/login")
    @Operation(summary = "Autenticar cliente global")
    public ResponseEntity<CustomerAuthResponse> login(
            @Valid @RequestBody CustomerLoginRequest request,
            HttpServletRequest servletRequest
    ) {

        IssuedScopedSession session =
                loginUseCase.issue(
                        request.email(),
                        request.password(),
                        securityContext(servletRequest)
                );

        return sessionResponse(session);
    }

    @PostMapping("/refresh")
    @Operation(summary = "Renovar sessão do cliente")
    public ResponseEntity<CustomerAuthResponse> refresh(
            @CookieValue(
                    name = REFRESH_COOKIE_NAME,
                    required = false
            ) String rawRefreshToken,
            HttpServletRequest servletRequest
    ) {

        IssuedScopedSession session =
                refreshUseCase.rotate(
                        rawRefreshToken,
                        securityContext(servletRequest)
                );

        return sessionResponse(session);
    }

    @PostMapping("/logout")
    @Operation(summary = "Encerrar sessão do cliente")
    public ResponseEntity<Void> logout(
            @CookieValue(
                    name = REFRESH_COOKIE_NAME,
                    required = false
            ) String rawRefreshToken,
            HttpServletRequest servletRequest
    ) {

        refreshUseCase.revoke(
                rawRefreshToken,
                securityContext(servletRequest)
        );

        return clearSession();
    }

    private ResponseEntity<CustomerAuthResponse> sessionResponse(
            IssuedScopedSession session
    ) {

        Duration remaining = Duration.between(
                clock.instant(),
                session.refreshExpiresAt()
        );

        Duration maxAge = remaining.isNegative()
                ? Duration.ZERO
                : Duration.ofSeconds(
                remaining.getSeconds()
        );

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(
                        HttpHeaders.SET_COOKIE,
                        cookie(
                                session.refreshToken(),
                                maxAge
                        ).toString()
                )
                .body(CustomerAuthResponse.from(session));
    }

    private ResponseEntity<Void> clearSession() {

        return ResponseEntity.noContent()
                .cacheControl(CacheControl.noStore())
                .header(
                        HttpHeaders.SET_COOKIE,
                        cookie("", Duration.ZERO).toString()
                )
                .build();
    }

    private ResponseCookie cookie(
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

    private SecurityRequestContext securityContext(
            HttpServletRequest request
    ) {

        return new SecurityRequestContext(
                clientIpResolver.resolve(request),
                request.getHeader(HttpHeaders.USER_AGENT)
        );
    }

    private ResponseEntity<Void> accepted() {

        return ResponseEntity.accepted()
                .cacheControl(CacheControl.noStore())
                .build();
    }

    private ResponseEntity<Void> noContent() {

        return ResponseEntity.noContent()
                .cacheControl(CacheControl.noStore())
                .build();
    }
}
