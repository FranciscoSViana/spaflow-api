package com.spaflow.shared.support;

import org.springframework.test.context.DynamicPropertyRegistry;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;

public final class RateLimitTestSupport {

    private static final String PREFIX =
            "spaflow.security.rate-limit.";

    private static final String HMAC_KEY =
            generateKey();

    private static final List<String> POLICIES = List.of(
            "OTP_START_IP",
            "OTP_VERIFY_IP",
            "OTP_RESEND_IP",
            "OTP_SEND_TENANT_DESTINATION",
            "OTP_SEND_GLOBAL_DESTINATION",
            "OTP_VERIFY_CHALLENGE",
            "OTP_RESEND_CHALLENGE"
    );

    private RateLimitTestSupport() {
    }

    public static void registerKey(
            DynamicPropertyRegistry registry
    ) {

        registry.add(
                PREFIX + "hmac-secret-base64",
                () -> HMAC_KEY
        );
    }

    public static void registerOtpTestProperties(
            DynamicPropertyRegistry registry
    ) {

        registerKey(registry);

        registry.add(
                PREFIX + "cleanup.enabled",
                () -> false
        );

        for (String policy : POLICIES) {

            registry.add(
                    PREFIX + "policies[" + policy + "].limit",
                    () -> 1000
            );
        }
    }

    private static String generateKey() {

        byte[] bytes = new byte[32];

        new SecureRandom().nextBytes(bytes);

        return Base64.getEncoder()
                .encodeToString(bytes);
    }
}
