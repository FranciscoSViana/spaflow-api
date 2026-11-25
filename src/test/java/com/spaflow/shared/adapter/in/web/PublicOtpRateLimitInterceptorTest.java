package com.spaflow.shared.adapter.in.web;

import com.spaflow.customer.adapter.in.web.PublicCustomerVerificationController;
import com.spaflow.customer.adapter.in.web.dto.StartPublicVerificationRequest;
import com.spaflow.customer.adapter.in.web.dto.VerifyPublicCustomerRequest;
import com.spaflow.customer.application.usecase.PublicCustomerVerificationService;
import com.spaflow.shared.application.exception.RateLimitExceededException;
import com.spaflow.shared.application.exception.RateLimitUnavailableException;
import com.spaflow.shared.application.usecase.RateLimitService;
import jakarta.servlet.DispatcherType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.method.HandlerMethod;

import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class PublicOtpRateLimitInterceptorTest {

    private RateLimitService rateLimitService;

    private PublicOtpRateLimitInterceptor interceptor;

    private PublicCustomerVerificationController controller;

    private MockHttpServletRequest request;

    private MockHttpServletResponse response;

    @BeforeEach
    void setUp() {

        rateLimitService = mock(RateLimitService.class);

        interceptor = new PublicOtpRateLimitInterceptor(
                rateLimitService,
                new ClientIpResolver()
        );

        controller = new PublicCustomerVerificationController(
                mock(PublicCustomerVerificationService.class)
        );

        request = new MockHttpServletRequest();

        request.setMethod("POST");
        request.setRemoteAddr("192.0.2.10");

        response = new MockHttpServletResponse();
    }

    @Test
    void shouldEnforceStartPolicy() throws Exception {

        assertThat(
                interceptor.preHandle(
                        request,
                        response,
                        startHandler()
                )
        ).isTrue();

        verify(rateLimitService).enforce(
                "OTP_START_IP",
                "192.0.2.10"
        );
    }

    @Test
    void shouldEnforceVerifyPolicy() throws Exception {

        var handler = new HandlerMethod(
                controller,
                "verify",
                String.class,
                UUID.class,
                VerifyPublicCustomerRequest.class
        );

        assertThat(
                interceptor.preHandle(
                        request,
                        response,
                        handler
                )
        ).isTrue();

        verify(rateLimitService).enforce(
                "OTP_VERIFY_IP",
                "192.0.2.10"
        );
    }

    @Test
    void shouldEnforceResendPolicy() throws Exception {

        var handler = new HandlerMethod(
                controller,
                "resend",
                String.class,
                UUID.class
        );

        assertThat(
                interceptor.preHandle(
                        request,
                        response,
                        handler
                )
        ).isTrue();

        verify(rateLimitService).enforce(
                "OTP_RESEND_IP",
                "192.0.2.10"
        );
    }

    @Test
    void shouldIgnoreOptionsRequest() throws Exception {

        request.setMethod("OPTIONS");

        assertThat(
                interceptor.preHandle(
                        request,
                        response,
                        startHandler()
                )
        ).isTrue();

        verifyNoInteractions(rateLimitService);
    }

    @Test
    void shouldIgnoreOtherHandlers() {

        assertThat(
                interceptor.preHandle(
                        request,
                        response,
                        new Object()
                )
        ).isTrue();

        verifyNoInteractions(rateLimitService);
    }

    @Test
    void shouldIgnoreErrorDispatch() throws Exception {

        request.setDispatcherType(DispatcherType.ERROR);

        assertThat(
                interceptor.preHandle(
                        request,
                        response,
                        startHandler()
                )
        ).isTrue();

        verifyNoInteractions(rateLimitService);
    }

    @Test
    void shouldPropagateRateLimitException()
            throws Exception {

        var handler = startHandler();

        doThrow(
                new RateLimitExceededException(
                        Duration.ofSeconds(120)
                )
        ).when(rateLimitService).enforce(
                "OTP_START_IP",
                "192.0.2.10"
        );

        assertThatThrownBy(() ->
                interceptor.preHandle(
                        request,
                        response,
                        handler
                )
        ).isInstanceOf(
                RateLimitExceededException.class
        );
    }

    @Test
    void shouldFailClosedWhenRateLimitIsUnavailable()
            throws Exception {

        var handler = startHandler();

        doThrow(
                new RateLimitUnavailableException()
        ).when(rateLimitService).enforce(
                "OTP_START_IP",
                "192.0.2.10"
        );

        assertThatThrownBy(() ->
                interceptor.preHandle(
                        request,
                        response,
                        handler
                )
        ).isInstanceOf(
                RateLimitUnavailableException.class
        );
    }

    private HandlerMethod startHandler()
            throws NoSuchMethodException {

        return new HandlerMethod(
                controller,
                "start",
                String.class,
                StartPublicVerificationRequest.class
        );
    }
}
