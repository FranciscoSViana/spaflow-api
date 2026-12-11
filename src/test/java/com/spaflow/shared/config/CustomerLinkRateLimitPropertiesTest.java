package com.spaflow.shared.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class CustomerLinkRateLimitPropertiesTest {

    private static final Set<String> REQUIRED_POLICIES =
            Set.of(
                    "OTP_START_IP",
                    "OTP_VERIFY_IP",
                    "OTP_RESEND_IP",
                    "OTP_SEND_TENANT_DESTINATION",
                    "OTP_SEND_GLOBAL_DESTINATION",
                    "OTP_VERIFY_CHALLENGE",
                    "OTP_RESEND_CHALLENGE",
                    "PUBLIC_BOOKING_CREATE_IP",
                    "BOOKING_ACCESS_CANCEL_IP",
                    "BOOKING_ACCESS_CANCEL_BOOKING",
                    "BOOKING_ACCESS_READ_IP",
                    "BOOKING_ACCESS_READ_BOOKING",
                    "BOOKING_ACCESS_START_IP",
                    "BOOKING_ACCESS_VERIFY_IP",
                    "BOOKING_ACCESS_RESEND_IP",
                    "BOOKING_ACCESS_START_BOOKING",
                    "BOOKING_ACCESS_VERIFY_CHALLENGE",
                    "BOOKING_ACCESS_RESEND_CHALLENGE",
                    "BOOKING_ACCESS_SEND_TENANT_DESTINATION",
                    "BOOKING_ACCESS_RESCHEDULE_IP",
                    "BOOKING_ACCESS_RESCHEDULE_BOOKING"
            );

    @ParameterizedTest
    @CsvSource({
            "CUSTOMER_LINK_REQUEST, 5, 15",
            "CUSTOMER_LINK_CONFIRM, 10, 15",
            "CUSTOMER_LINK_CANCEL, 10, 15",
            "CUSTOMER_LINK_REVIEW, 60, 1"
    })
    void shouldConfigureCustomerLinkDefaults(
            String name,
            int limit,
            long minutes
    ) {

        var properties = new RateLimitProperties(
                "test-secret",
                requiredPolicies()
        );

        var rule = properties.policies().get(name);

        assertNotNull(rule);

        assertEquals(
                limit,
                rule.limit()
        );

        assertEquals(
                Duration.ofMinutes(minutes),
                rule.window()
        );

        assertDoesNotThrow(
                () -> properties.policy(name)
        );
    }

    @Test
    void shouldAllowExplicitPolicyOverride() {

        var policies = requiredPolicies();

        policies.put(
                "CUSTOMER_LINK_REQUEST",
                new RateLimitProperties.Rule(
                        3,
                        Duration.ofMinutes(30)
                )
        );

        var properties = new RateLimitProperties(
                "test-secret",
                policies
        );

        var rule = properties.policies()
                .get("CUSTOMER_LINK_REQUEST");

        assertEquals(3, rule.limit());

        assertEquals(
                Duration.ofMinutes(30),
                rule.window()
        );
    }

    @Test
    void shouldPreserveAuthenticationPolicies() {

        var properties = new RateLimitProperties(
                "test-secret",
                requiredPolicies()
        );

        assertNotNull(
                properties.policy("TENANT_LOGIN_IP")
        );

        assertNotNull(
                properties.policy("PLATFORM_LOGIN_IP")
        );

        assertNotNull(
                properties.policy("CUSTOMER_LOGIN_IP")
        );
    }

    @Test
    void shouldExposeImmutablePolicies() {

        var properties = new RateLimitProperties(
                "test-secret",
                requiredPolicies()
        );

        assertThrows(
                UnsupportedOperationException.class,
                () -> properties.policies().clear()
        );
    }

    @Test
    void shouldNotExposeHmacSecret() {

        var properties = new RateLimitProperties(
                "sensitive-test-secret",
                requiredPolicies()
        );

        assertFalse(
                properties.toString()
                        .contains("sensitive-test-secret")
        );

        assertTrue(
                properties.toString()
                        .contains("REDACTED")
        );
    }

    private Map<String, RateLimitProperties.Rule>
    requiredPolicies() {

        Map<String, RateLimitProperties.Rule> policies =
                new HashMap<>();

        REQUIRED_POLICIES.forEach(name ->
                policies.put(
                        name,
                        new RateLimitProperties.Rule(
                                10,
                                Duration.ofMinutes(1)
                        )
                )
        );

        return policies;
    }
}
