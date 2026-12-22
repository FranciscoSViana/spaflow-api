package com.spaflow.shared.config;

import com.spaflow.shared.domain.ratelimit.RateLimitPolicy;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.*;

@ConfigurationProperties(prefix = "spaflow.security.rate-limit")
public record RateLimitProperties(
        String hmacSecretBase64,
        Map<String, Rule> policies
) {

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

    private static final Map<String, Rule> DEFAULT_POLICIES =
            Map.ofEntries(

                    // Autenticação TENANT.

                    // Cadastro publico de estabelecimentos.

                    Map.entry(
                            "ONBOARDING_REGISTER_IP",
                            minutes(120, 15)
                    ),

                    Map.entry(
                            "ONBOARDING_VERIFY_IP",
                            minutes(180, 15)
                    ),

                    Map.entry(
                            "ONBOARDING_RESEND_IP",
                            minutes(120, 15)
                    ),

                    Map.entry(
                            "ONBOARDING_SEND_EMAIL",
                            minutes(3, 30)
                    ),

                    Map.entry(
                            "ONBOARDING_SEND_GLOBAL",
                            minutes(100, 1440)
                    ),

                    Map.entry(
                            "ONBOARDING_ACTIVATE_IP",
                            minutes(120, 15)
                    ),
                    Map.entry(
                            "ONBOARDING_ACTIVATE_REGISTRATION",
                            minutes(10, 15)
                    ),
                    Map.entry(
                            "ONBOARDING_ACTIVATE_GLOBAL",
                            minutes(300, 15)
                    ),

                    Map.entry(
                            "ONBOARDING_LOOKUP_IP",
                            minutes(30, 1)
                    ),

                    Map.entry(
                            "ONBOARDING_LOOKUP_GLOBAL",
                            minutes(60, 1)
                    ),

                    Map.entry(
                            "TENANT_LOGIN_IP",
                            minutes(10, 1)
                    ),
                    Map.entry(
                            "TENANT_REFRESH_IP",
                            minutes(60, 1)
                    ),
                    Map.entry(
                            "TENANT_LOGOUT_IP",
                            minutes(30, 1)
                    ),
                    Map.entry(
                            "TENANT_LOGIN_IDENTITY",
                            minutes(10, 15)
                    ),

                    // Autenticação PLATFORM.

                    Map.entry(
                            "PLATFORM_LOGIN_IP",
                            minutes(10, 1)
                    ),
                    Map.entry(
                            "PLATFORM_REFRESH_IP",
                            minutes(60, 1)
                    ),
                    Map.entry(
                            "PLATFORM_LOGOUT_IP",
                            minutes(30, 1)
                    ),
                    Map.entry(
                            "PLATFORM_LOGIN_IDENTITY",
                            minutes(10, 15)
                    ),

                    // Autenticação CUSTOMER por IP.

                    Map.entry(
                            "CUSTOMER_REGISTER_IP",
                            minutes(5, 15)
                    ),
                    Map.entry(
                            "CUSTOMER_LOGIN_IP",
                            minutes(10, 1)
                    ),
                    Map.entry(
                            "CUSTOMER_VERIFY_EMAIL_IP",
                            minutes(10, 1)
                    ),
                    Map.entry(
                            "CUSTOMER_RESEND_VERIFICATION_IP",
                            minutes(5, 15)
                    ),
                    Map.entry(
                            "CUSTOMER_FORGOT_PASSWORD_IP",
                            minutes(5, 15)
                    ),
                    Map.entry(
                            "CUSTOMER_RESET_PASSWORD_IP",
                            minutes(10, 15)
                    ),
                    Map.entry(
                            "CUSTOMER_REFRESH_IP",
                            minutes(60, 1)
                    ),
                    Map.entry(
                            "CUSTOMER_LOGOUT_IP",
                            minutes(30, 1)
                    ),

                    // Autenticação CUSTOMER por identidade.

                    Map.entry(
                            "CUSTOMER_REGISTER_IDENTITY",
                            minutes(3, 30)
                    ),
                    Map.entry(
                            "CUSTOMER_LOGIN_IDENTITY",
                            minutes(10, 15)
                    ),
                    Map.entry(
                            "CUSTOMER_RESEND_VERIFICATION_IDENTITY",
                            minutes(3, 30)
                    ),
                    Map.entry(
                            "CUSTOMER_FORGOT_PASSWORD_IDENTITY",
                            minutes(3, 30)
                    ),

                    // Relacionamentos CUSTOMER.

                    Map.entry(
                            "CUSTOMER_LINK_REQUEST",
                            minutes(5, 15)
                    ),
                    Map.entry(
                            "CUSTOMER_LINK_CONFIRM",
                            minutes(10, 15)
                    ),
                    Map.entry(
                            "CUSTOMER_LINK_CANCEL",
                            minutes(10, 15)
                    ),
                    Map.entry(
                            "CUSTOMER_LINK_REVIEW",
                            minutes(60, 1)
                    ),

                    // Agendamento autenticado CUSTOMER.

                    Map.entry(
                            "CUSTOMER_BOOKING_CREATE",
                            minutes(10, 15)
                    )
            );

    public RateLimitProperties {

        Objects.requireNonNull(policies);

        Map<String, Rule> effectivePolicies =
                new HashMap<>(DEFAULT_POLICIES);

        effectivePolicies.putAll(policies);

        policies = Map.copyOf(effectivePolicies);

        var missingPolicies =
                new TreeSet<>(REQUIRED_POLICIES);

        missingPolicies.removeAll(policies.keySet());

        if (!missingPolicies.isEmpty()) {

            throw new IllegalArgumentException(
                    "Políticas obrigatórias de rate limiting ausentes: "
                            + missingPolicies
            );
        }

        policies.forEach((name, rule) ->
                new RateLimitPolicy(
                        name,
                        rule.limit(),
                        rule.window()
                )
        );
    }

    public record Rule(
            int limit,
            Duration window
    ) {
    }

    public RateLimitPolicy policy(String name) {

        Rule rule = policies.get(name);

        if (rule == null) {

            throw new IllegalArgumentException(
                    "Política de rate limiting não configurada."
            );
        }

        return new RateLimitPolicy(
                name,
                rule.limit(),
                rule.window()
        );
    }

    private static Rule minutes(
            int limit,
            long minutes
    ) {

        return new Rule(
                limit,
                Duration.ofMinutes(minutes)
        );
    }

    @Override
    public String toString() {

        return "RateLimitProperties["
                + "hmacSecretBase64=REDACTED"
                + ", policies=" + policies
                + "]";
    }
}
