package com.spaflow.shared.adapter.in.web;

import com.spaflow.booking.adapter.in.web.PublicBookingAccessVerificationController;
import com.spaflow.booking.adapter.in.web.dto.StartPublicBookingAccessVerificationRequest;
import com.spaflow.booking.adapter.in.web.dto.VerifyPublicBookingAccessRequest;
import com.spaflow.shared.application.usecase.RateLimitService;
import jakarta.servlet.DispatcherType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.method.HandlerMethod;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PublicBookingAccessRateLimitInterceptorTest {

    @Mock
    private RateLimitService rateLimit;

    @Mock
    private ClientIpResolver ipResolver;

    @Mock
    private PublicBookingAccessVerificationController controller;

    private PublicBookingAccessRateLimitInterceptor interceptor;

    private MockHttpServletRequest request;

    private MockHttpServletResponse response;

    private static final String IP = "192.0.2.10";

    @BeforeEach
    void setUp() {

        interceptor =
                new PublicBookingAccessRateLimitInterceptor(
                        rateLimit,
                        ipResolver
                );

        request = new MockHttpServletRequest();

        request.setMethod("POST");

        request.setDispatcherType(
                DispatcherType.REQUEST
        );

        response = new MockHttpServletResponse();
    }

    @Test
    void shouldApplyStartPolicy() throws Exception {

        assertPolicy(
                startHandler(),
                "BOOKING_ACCESS_START_IP"
        );
    }

    @Test
    void shouldApplyVerifyPolicy() throws Exception {

        var handler = new HandlerMethod(
                controller,
                PublicBookingAccessVerificationController.class
                        .getMethod(
                                "verify",
                                String.class,
                                UUID.class,
                                UUID.class,
                                VerifyPublicBookingAccessRequest.class
                        )
        );

        assertPolicy(
                handler,
                "BOOKING_ACCESS_VERIFY_IP"
        );
    }

    @Test
    void shouldApplyResendPolicy() throws Exception {

        var handler = new HandlerMethod(
                controller,
                PublicBookingAccessVerificationController.class
                        .getMethod(
                                "resend",
                                String.class,
                                UUID.class,
                                UUID.class,
                                StartPublicBookingAccessVerificationRequest.class
                        )
        );

        assertPolicy(
                handler,
                "BOOKING_ACCESS_RESEND_IP"
        );
    }

    @Test
    void shouldIgnoreGetRequests() throws Exception {

        request.setMethod("GET");

        assertThat(interceptor.preHandle(
                request,
                response,
                startHandler()
        )).isTrue();

        verifyNoInteractions(rateLimit, ipResolver);
    }

    @Test
    void shouldIgnoreErrorDispatch() throws Exception {

        request.setDispatcherType(
                DispatcherType.ERROR
        );

        assertThat(interceptor.preHandle(
                request,
                response,
                startHandler()
        )).isTrue();

        verifyNoInteractions(rateLimit, ipResolver);
    }

    @Test
    void shouldIgnoreNonHandlerMethod() {

        assertThat(interceptor.preHandle(
                request,
                response,
                new Object()
        )).isTrue();

        verifyNoInteractions(rateLimit, ipResolver);
    }

    @Test
    void shouldIgnoreOtherControllers() throws Exception {

        var handler = new HandlerMethod(
                new OtherController(),
                OtherController.class.getMethod("start")
        );

        assertThat(interceptor.preHandle(
                request,
                response,
                handler
        )).isTrue();

        verifyNoInteractions(rateLimit, ipResolver);
    }

    private HandlerMethod startHandler() throws Exception {

        return new HandlerMethod(
                controller,
                PublicBookingAccessVerificationController.class
                        .getMethod(
                                "start",
                                String.class,
                                UUID.class,
                                StartPublicBookingAccessVerificationRequest.class
                        )
        );
    }

    private void assertPolicy(
            HandlerMethod handler,
            String policy
    ) {

        when(ipResolver.resolve(request))
                .thenReturn(IP);

        assertThat(interceptor.preHandle(
                request,
                response,
                handler
        )).isTrue();

        verify(rateLimit).enforce(policy, IP);

        assertThat(response.getHeader("Cache-Control"))
                .isEqualTo("no-store");
    }

    public static class OtherController {

        public void start() {
        }
    }
}
