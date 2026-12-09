package com.spaflow.shared.config;

import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.HeadersConfigurer;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.security.web.header.writers.StaticHeadersWriter;

public final class SecurityHeadersPolicy {

    public static final long HSTS_MAX_AGE_SECONDS =
            31_536_000L;

    public static final String
            API_CONTENT_SECURITY_POLICY =
            "default-src 'none'; "
                    + "base-uri 'none'; "
                    + "frame-ancestors 'none'; "
                    + "form-action 'none'; "
                    + "object-src 'none'";

    public static final String
            PERMISSIONS_POLICY =
            "camera=(), "
                    + "microphone=(), "
                    + "geolocation=(), "
                    + "payment=(), "
                    + "usb=()";

    private SecurityHeadersPolicy() {
    }

    public static void configure(
            HeadersConfigurer<HttpSecurity> headers,
            boolean production
    ) {

        headers
                .frameOptions(
                        frame -> frame.deny()
                )
                .contentTypeOptions(
                        Customizer.withDefaults()
                )
                .referrerPolicy(
                        referrer -> referrer.policy(
                                ReferrerPolicyHeaderWriter
                                        .ReferrerPolicy
                                        .NO_REFERRER
                        )
                )
                .cacheControl(
                        Customizer.withDefaults()
                )
                .httpStrictTransportSecurity(
                        hsts -> hsts
                                .maxAgeInSeconds(
                                        HSTS_MAX_AGE_SECONDS
                                )
                                .includeSubDomains(false)
                                .preload(false)
                )
                .addHeaderWriter(
                        new StaticHeadersWriter(
                                "Permissions-Policy",
                                PERMISSIONS_POLICY
                        )
                );

        if (production) {

            headers.contentSecurityPolicy(
                    csp -> csp.policyDirectives(
                            API_CONTENT_SECURITY_POLICY
                    )
            );
        }
    }
}
