package com.spaflow.customer.integration;

import com.spaflow.shared.application.port.out.RateLimitRepositoryPort;
import com.spaflow.shared.support.TestJwtKeys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.Base64;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.matchesPattern;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "spaflow.security.rate-limit.cleanup.enabled=false",
        "spaflow.public-booking.verification.outbox.enabled=false",
        "spaflow.public-booking.verification.outbox.scheduler-enabled=false"
})
@AutoConfigureMockMvc
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class PublicOtpRateLimitHttpIntegrationTest {

    private static final String PREFIX = "spaflow.security.rate-limit.";

    private static final String BASE_URL = "/api/v1/public/rate-limit-test/customer-verifications";

    private static final String TEST_KEY = Base64.getEncoder().encodeToString(new byte[32]);

    @Container
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:17-alpine");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {

        registry.add(
                "spring.datasource.url",
                postgres::getJdbcUrl
        );

        registry.add(
                "spring.datasource.username",
                postgres::getUsername
        );

        registry.add(
                "spring.datasource.password",
                postgres::getPassword
        );

        registry.add(
                PREFIX + "hmac-secret-base64",
                () -> TEST_KEY
        );

        registry.add(
                PREFIX + "policies[OTP_START_IP].limit",
                () -> 2
        );

        registry.add(
                PREFIX + "policies[OTP_START_IP].window",
                () -> "PT1H"
        );

        registry.add(
                PREFIX + "policies[OTP_VERIFY_IP].limit",
                () -> 2
        );

        registry.add(
                PREFIX + "policies[OTP_VERIFY_IP].window",
                () -> "PT1H"
        );

        registry.add(
                PREFIX + "policies[OTP_RESEND_IP].limit",
                () -> 2
        );

        registry.add(
                PREFIX + "policies[OTP_RESEND_IP].window",
                () -> "PT1H"
        );

        TestJwtKeys.register(registry);
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    @MockitoSpyBean
    private RateLimitRepositoryPort rateLimitRepository;

    @BeforeEach
    void setUp() {

        jdbc.execute("DELETE FROM rate_limit_counters");
    }

    @Test
    void shouldAllowRequestsWithinIpLimit() throws Exception {

        startMalformed("192.0.2.10", null)
                .andExpect(status().isBadRequest());

        startMalformed("192.0.2.10", null)
                .andExpect(status().isBadRequest());

        assertEquals(2, counter("OTP_START_IP"));
    }

    @Test
    void shouldReturn429WhenStartIpLimitIsExceeded()
            throws Exception {

        exhaustStartLimit();

        assertRateLimited(
                startMalformed("192.0.2.10", null)
        );

        assertEquals(2, counter("OTP_START_IP"));
    }

    @Test
    void shouldNotAllowForwardedHeaderToBypassLimit()
            throws Exception {

        exhaustStartLimit();

        assertRateLimited(
                startMalformed(
                        "192.0.2.10",
                        "198.51.100.99"
                )
        );
    }

    @Test
    void shouldIsolateDifferentIpAddresses()
            throws Exception {

        exhaustStartLimit();

        startMalformed("192.0.2.20", null)
                .andExpect(status().isBadRequest());
    }

    @Test
    void shouldApplyIndependentVerifyIpLimit()
            throws Exception {

        String url = BASE_URL
                + "/00000000-0000-0000-0000-000000000001/verify";

        malformedRequest(url)
                .andExpect(status().isBadRequest());

        malformedRequest(url)
                .andExpect(status().isBadRequest());

        assertRateLimited(malformedRequest(url));

        assertEquals(2, counter("OTP_VERIFY_IP"));
    }

    @Test
    void shouldApplyIndependentResendIpLimit()
            throws Exception {

        String url = BASE_URL + "/invalid-uuid/resend";

        resendRequest(url)
                .andExpect(status().isBadRequest());

        resendRequest(url)
                .andExpect(status().isBadRequest());

        assertRateLimited(resendRequest(url));

        assertEquals(2, counter("OTP_RESEND_IP"));
    }

    @Test
    void shouldReturn503WhenRateLimitRepositoryIsUnavailable()
            throws Exception {

        doThrow(new DataAccessResourceFailureException(
                "Simulated database failure"
        )).when(rateLimitRepository)
                .consume(any(), anyString());

        startMalformed("192.0.2.10", null)
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code")
                        .value("RATE_LIMIT_UNAVAILABLE"))
                .andExpect(header().string(
                        "Retry-After", "30"
                ))
                .andExpect(header().string(
                        "Cache-Control",
                        containsString("no-store")
                ));
    }

    @Test
    void shouldNotCreateOutboxWhenRequestIsBlocked()
            throws Exception {

        exhaustStartLimit();

        Long before = outboxCount();

        assertRateLimited(
                startMalformed("192.0.2.10", null)
        );

        assertEquals(before, outboxCount());
    }

    private void exhaustStartLimit() throws Exception {

        startMalformed("192.0.2.10", null)
                .andExpect(status().isBadRequest());

        startMalformed("192.0.2.10", null)
                .andExpect(status().isBadRequest());
    }

    private ResultActions startMalformed(
            String ip,
            String forwardedFor
    ) throws Exception {

        var request = post(BASE_URL)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{")
                .with(req -> {
                    req.setRemoteAddr(ip);
                    return req;
                });

        if (forwardedFor != null) {
            request.header(
                    "X-Forwarded-For",
                    forwardedFor
            );
        }

        return mockMvc.perform(request);
    }

    private ResultActions malformedRequest(String url)
            throws Exception {

        return mockMvc.perform(
                post(url)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{")
                        .with(req -> {
                            req.setRemoteAddr("192.0.2.10");
                            return req;
                        })
        );
    }

    private ResultActions resendRequest(String url)
            throws Exception {

        return mockMvc.perform(
                post(url)
                        .with(req -> {
                            req.setRemoteAddr("192.0.2.10");
                            return req;
                        })
        );
    }

    private void assertRateLimited(ResultActions result)
            throws Exception {

        result.andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code")
                        .value("RATE_LIMIT_EXCEEDED"))
                .andExpect(header().string(
                        "Retry-After",
                        matchesPattern("[1-9][0-9]*")
                ))
                .andExpect(header().string(
                        "Cache-Control",
                        containsString("no-store")
                ));
    }

    private int counter(String policy) {

        Integer count = jdbc.queryForObject(
                """
                        SELECT COALESCE(SUM(request_count), 0)
                        FROM rate_limit_counters
                        WHERE policy = ?
                        """,
                Integer.class,
                policy
        );

        return count == null ? 0 : count;
    }

    private Long outboxCount() {

        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM otp_notification_outbox",
                Long.class
        );
    }
}
