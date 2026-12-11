package com.spaflow.shared.config;

import com.spaflow.shared.security.CustomerAuthorizationManager;
import com.spaflow.shared.security.JwtRoleConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.AndRequestMatcher;
import org.springframework.security.web.util.matcher.NegatedRequestMatcher;

@Configuration(proxyBeanMethods = false)
public class CustomerPortalSecurityConfiguration {

    private final JwtRoleConverter jwtRoleConverter;

    private final CustomerAuthorizationManager authorizationManager;

    private final HttpSecurityPolicy httpSecurityPolicy;

    public CustomerPortalSecurityConfiguration(
            JwtRoleConverter jwtRoleConverter,
            CustomerAuthorizationManager authorizationManager,
            Environment environment
    ) {

        this.jwtRoleConverter = jwtRoleConverter;

        this.authorizationManager = authorizationManager;

        this.httpSecurityPolicy =
                new HttpSecurityPolicy(environment);
    }

    @Bean
    @Order(0)
    SecurityFilterChain customerPortalSecurityFilterChain(
            HttpSecurity http
    ) throws Exception {

        var builder =
                PathPatternRequestMatcher.withDefaults();

        var matcher = new AndRequestMatcher(

                builder.matcher(
                        "/api/v1/customer/**"
                ),

                new NegatedRequestMatcher(
                        builder.matcher(
                                "/api/v1/customer/auth/**"
                        )
                )
        );

        http
                .securityMatcher(matcher)

                .cors(Customizer.withDefaults())

                .headers(headers ->
                        SecurityHeadersPolicy.configure(
                                headers,
                                httpSecurityPolicy.isProduction()
                        )
                )

                .csrf(csrf -> csrf.disable())

                .formLogin(form -> form.disable())

                .httpBasic(basic -> basic.disable())

                .logout(logout -> logout.disable())

                .requestCache(cache -> cache.disable())

                .sessionManagement(session ->
                        session.sessionCreationPolicy(
                                SessionCreationPolicy.STATELESS
                        )
                )

                .authorizeHttpRequests(auth -> auth

                        // =====================================
                        // PERFIL DO CLIENTE
                        // =====================================

                        .requestMatchers(
                                HttpMethod.GET,
                                "/api/v1/customer/me"
                        ).access(authorizationManager)

                        // =====================================
                        // ESTABELECIMENTOS
                        // =====================================

                        .requestMatchers(
                                HttpMethod.GET,
                                "/api/v1/customer/spas"
                        ).access(authorizationManager)

                        // =====================================
                        // AGENDAMENTOS
                        // =====================================

                        .requestMatchers(
                                HttpMethod.GET,
                                "/api/v1/customer/bookings",
                                "/api/v1/customer/bookings/*"
                        ).access(authorizationManager)

                        .requestMatchers(
                                HttpMethod.POST,
                                "/api/v1/customer/spas/*/bookings"
                        ).access(authorizationManager)

                        // =====================================
                        // PAGAMENTOS
                        // =====================================

                        .requestMatchers(
                                HttpMethod.GET,
                                "/api/v1/customer/payments",
                                "/api/v1/customer/payments/*"
                        ).access(authorizationManager)

                        // =====================================
                        // SOLICITAÇÕES DE RELACIONAMENTO
                        // =====================================

                        .requestMatchers(
                                HttpMethod.POST,
                                "/api/v1/customer/link-requests"
                        ).access(authorizationManager)

                        .requestMatchers(
                                HttpMethod.GET,
                                "/api/v1/customer/link-requests/*"
                        ).access(authorizationManager)

                        .requestMatchers(
                                HttpMethod.POST,
                                "/api/v1/customer/link-requests/*/confirm"
                        ).access(authorizationManager)

                        .requestMatchers(
                                HttpMethod.DELETE,
                                "/api/v1/customer/link-requests/*"
                        ).access(authorizationManager)

                        // =====================================
                        // POLÍTICA PADRÃO
                        // =====================================

                        .anyRequest().denyAll()
                )

                .oauth2ResourceServer(oauth2 ->
                        oauth2.jwt(jwt ->
                                jwt.jwtAuthenticationConverter(
                                        jwtRoleConverter
                                )
                        )
                );

        return http.build();
    }
}
