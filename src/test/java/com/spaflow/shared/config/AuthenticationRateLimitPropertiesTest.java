package com.spaflow.shared.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class AuthenticationRateLimitPropertiesTest {

    @ParameterizedTest
    @CsvSource({
            "TENANT_LOGIN_IP,10,60",
            "TENANT_REFRESH_IP,60,60",
            "TENANT_LOGOUT_IP,30,60",
            "PLATFORM_LOGIN_IP,10,60",
            "PLATFORM_REFRESH_IP,60,60",
            "PLATFORM_LOGOUT_IP,30,60",
            "TENANT_LOGIN_IDENTITY,10,900",
            "PLATFORM_LOGIN_IDENTITY,10,900"
    })
    void shouldProvideAuthenticationDefaults(
            String name,
            int limit,
            long windowSeconds
    ) {

        var properties = new RateLimitProperties(
                "test-secret",
                existingPolicies()
        );

        var policy = properties.policy(name);

        assertEquals(name, policy.name());
        assertEquals(limit, policy.limit());

        assertEquals(
                Duration.ofSeconds(windowSeconds),
                policy.window()
        );
    }

    @Test
    void shouldAllowAuthenticationPolicyOverride() {

        var policies = existingPolicies();

        policies.put(
                "PLATFORM_LOGIN_IP",
                new RateLimitProperties.Rule(
                        5,
                        Duration.ofMinutes(2)
                )
        );

        var properties = new RateLimitProperties(
                "test-secret",
                policies
        );

        var policy = properties.policy(
                "PLATFORM_LOGIN_IP"
        );

        assertEquals(5, policy.limit());

        assertEquals(
                Duration.ofMinutes(2),
                policy.window()
        );
    }

    @Test
    void shouldRejectInvalidAuthenticationPolicy() {

        var policies = existingPolicies();

        policies.put(
                "PLATFORM_LOGIN_IP",
                new RateLimitProperties.Rule(
                        0,
                        Duration.ofMinutes(1)
                )
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> new RateLimitProperties(
                        "test-secret",
                        policies
                )
        );
    }

    @Test
    void shouldPreserveExistingRequiredPolicies() {

        var policies = existingPolicies();

        policies.remove("OTP_START_IP");

        assertThrows(
                IllegalArgumentException.class,
                () -> new RateLimitProperties(
                        "test-secret",
                        policies
                )
        );
    }

    @Test
    void shouldPreserveExistingPolicyValues() {

        var properties = new RateLimitProperties(
                "test-secret",
                existingPolicies()
        );

        var policy = properties.policy(
                "OTP_START_IP"
        );

        assertEquals(100, policy.limit());

        assertEquals(
                Duration.ofMinutes(1),
                policy.window()
        );
    }

    @Test
    void shouldProtectEffectivePoliciesFromMutation() {

        var policies = existingPolicies();

        var properties = new RateLimitProperties(
                "test-secret",
                policies
        );

        policies.clear();

        assertNotNull(
                properties.policy("OTP_START_IP")
        );

        assertThrows(
                UnsupportedOperationException.class,
                () -> properties.policies().clear()
        );
    }

    private Map<String, RateLimitProperties.Rule>
    existingPolicies() {

        String[] names = {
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
        };

        var policies =
                new HashMap<String, RateLimitProperties.Rule>();

        for (String name : names) {

            policies.put(
                    name,
                    new RateLimitProperties.Rule(
                            100,
                            Duration.ofMinutes(1)
                    )
            );
        }

        return policies;
    }
}
