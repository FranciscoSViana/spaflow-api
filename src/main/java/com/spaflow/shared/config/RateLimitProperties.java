package com.spaflow.shared.config;

import com.spaflow.shared.domain.ratelimit.RateLimitPolicy;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

@ConfigurationProperties(prefix = "spaflow.security.rate-limit")
public record RateLimitProperties(
        String hmacSecretBase64,
        Map<String, Rule> policies
) {

    private static final Set<String> REQUIRED_POLICIES =
            Set.of(
                    // Verificação para criação de agendamento
                    "OTP_START_IP",
                    "OTP_VERIFY_IP",
                    "OTP_RESEND_IP",
                    "OTP_SEND_TENANT_DESTINATION",
                    "OTP_SEND_GLOBAL_DESTINATION",
                    "OTP_VERIFY_CHALLENGE",
                    "OTP_RESEND_CHALLENGE",

                    // Criação pública de agendamento
                    "PUBLIC_BOOKING_CREATE_IP",

                    // Recuperação de acesso ao agendamento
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

    public RateLimitProperties {

        Objects.requireNonNull(policies);

        policies = Map.copyOf(policies);

        var missingPolicies = new TreeSet<>(REQUIRED_POLICIES);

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

    @Override
    public String toString() {

        return "RateLimitProperties["
                + "hmacSecretBase64=REDACTED"
                + ", policies=" + policies
                + "]";
    }
}
