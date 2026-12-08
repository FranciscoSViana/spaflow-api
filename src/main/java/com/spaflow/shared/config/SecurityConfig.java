package com.spaflow.shared.config;

import com.spaflow.shared.security.JwtRoleConverter;
import com.spaflow.shared.security.PlatformAuthorizationService;
import com.spaflow.shared.security.SpaFlowCsrfTokenRequestHandler;
import jakarta.servlet.DispatcherType;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.List;

@Configuration
public class SecurityConfig {

    private final JwtRoleConverter jwtRoleConverter;

    private final PlatformAuthorizationService
            platformAuthorizationService;

    public SecurityConfig(
            JwtRoleConverter jwtRoleConverter,
            PlatformAuthorizationService platformAuthorizationService
    ) {
        this.jwtRoleConverter = jwtRoleConverter;
        this.platformAuthorizationService =
                platformAuthorizationService;
    }

    @Bean
    @Order(1)
    SecurityFilterChain authSecurityFilterChain(
            HttpSecurity http
    ) throws Exception {

        http
                .securityMatcher("/api/v1/auth/**")

                .cors(Customizer.withDefaults())

                .csrf(csrf -> csrf
                        .csrfTokenRepository(
                                CookieCsrfTokenRepository
                                        .withHttpOnlyFalse()
                        )
                        .csrfTokenRequestHandler(
                                new SpaFlowCsrfTokenRequestHandler()
                        )
                        .requireCsrfProtectionMatcher(
                                new OrRequestMatcher(
                                        PathPatternRequestMatcher
                                                .withDefaults()
                                                .matcher(
                                                        HttpMethod.POST,
                                                        "/api/v1/auth/login"
                                                ),
                                        PathPatternRequestMatcher
                                                .withDefaults()
                                                .matcher(
                                                        HttpMethod.POST,
                                                        "/api/v1/auth/refresh"
                                                ),
                                        PathPatternRequestMatcher
                                                .withDefaults()
                                                .matcher(
                                                        HttpMethod.POST,
                                                        "/api/v1/auth/logout"
                                                )
                                )
                        )
                )

                .sessionManagement(session ->
                        session.sessionCreationPolicy(
                                SessionCreationPolicy.STATELESS
                        )
                )

                .formLogin(form -> form.disable())

                .httpBasic(basic -> basic.disable())

                .authorizeHttpRequests(auth -> auth

                        .requestMatchers(
                                HttpMethod.GET,
                                "/api/v1/auth/csrf"
                        ).permitAll()

                        .requestMatchers(
                                HttpMethod.POST,
                                "/api/v1/auth/login",
                                "/api/v1/auth/refresh",
                                "/api/v1/auth/logout"
                        ).permitAll()

                        .anyRequest().denyAll()
                );

        return http.build();
    }

    @Bean
    @Order(2)
    SecurityFilterChain publicBookingManagementSecurityFilterChain(
            HttpSecurity http
    ) throws Exception {

        var builder =
                PathPatternRequestMatcher.withDefaults();

        var matcher = new OrRequestMatcher(

                builder.matcher(
                        HttpMethod.GET,
                        "/api/v1/public/*/bookings/*"
                ),

                builder.matcher(
                        HttpMethod.GET,
                        "/api/v1/public/*/bookings/*/availability"
                ),

                builder.matcher(
                        HttpMethod.POST,
                        "/api/v1/public/*/bookings/*/cancel"
                ),

                builder.matcher(
                        HttpMethod.POST,
                        "/api/v1/public/*/bookings/*/reschedule"
                )
        );

        http
                .securityMatcher(matcher)

                .cors(Customizer.withDefaults())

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

                .headers(headers -> headers
                        .cacheControl(Customizer.withDefaults())
                )

                .authorizeHttpRequests(auth -> auth

                        .requestMatchers(matcher).permitAll()

                        .anyRequest().denyAll()
                );

        return http.build();
    }

    @Bean
    @Order(3)
    SecurityFilterChain apiSecurityFilterChain(
            HttpSecurity http
    ) throws Exception {

        http
                .cors(Customizer.withDefaults())

                // API autenticada por Bearer ‘Token’.
                // Os endpoints de autenticação que utilizam
                // refresh ‘cookie’ possuem cadeia CSRF própria.
                .csrf(csrf -> csrf.disable())

                .formLogin(form -> form.disable())

                .httpBasic(basic -> basic.disable())

                .sessionManagement(session ->
                        session.sessionCreationPolicy(
                                SessionCreationPolicy.STATELESS
                        )
                )

                .authorizeHttpRequests(auth -> auth

                                // =====================================
                                // CONTROLE DE ACESSO
                                // =====================================

                                .requestMatchers(
                                        "/api/v1/access/**"
                                ).authenticated()

                                // =====================================
                                // INFRAESTRUTURA
                                // =====================================

                                .requestMatchers(
                                        HttpMethod.GET,
                                        "/actuator/health"
                                ).permitAll()

                                // =====================================
                                // CLIENTES
                                // =====================================

                                .requestMatchers(
                                        HttpMethod.GET,
                                        "/api/v1/customers",
                                        "/api/v1/customers/*"
                                ).authenticated()

                                .requestMatchers(
                                        HttpMethod.POST,
                                        "/api/v1/customers"
                                ).authenticated()

                                .requestMatchers(
                                        HttpMethod.PUT,
                                        "/api/v1/customers/*"
                                ).authenticated()

                                // =====================================
                                // CONFIGURAÇÕES DO TENANT
                                // =====================================

                                .requestMatchers(
                                        "/api/v1/admin/tenants/*/settings",
                                        "/api/v1/admin/tenants/*/booking-policy",
                                        "/api/v1/admin/tenants/*/domains",
                                        "/api/v1/admin/tenants/*/domains/**"
                                ).authenticated()

                                // =====================================
                                // ADMINISTRAÇÃO DA PLATAFORMA
                                // =====================================

                                .requestMatchers(
                                        "/api/v1/admin/tenants",
                                        "/api/v1/admin/tenants/*"
                                ).authenticated()

                                .requestMatchers(
                                        HttpMethod.POST,
                                        "/api/v1/admin/tenants/*/access/provision"
                                ).authenticated()

                                // =====================================
                                // CATÁLOGO DE SERVIÇOS
                                // =====================================

                                .requestMatchers(
                                        HttpMethod.GET,
                                        "/api/v1/service-categories",
                                        "/api/v1/services",
                                        "/api/v1/services/*"
                                ).authenticated()

                                .requestMatchers(
                                        HttpMethod.POST,
                                        "/api/v1/service-categories",
                                        "/api/v1/services"
                                ).authenticated()

                                .requestMatchers(
                                        HttpMethod.PUT,
                                        "/api/v1/services/*"
                                ).authenticated()

                                .requestMatchers(
                                        HttpMethod.PATCH,
                                        "/api/v1/services/*/status",
                                        "/api/v1/services/*/visibility"
                                ).authenticated()

                                // =====================================
                                // PROFISSIONAIS
                                // =====================================

                                .requestMatchers(
                                        HttpMethod.GET,
                                        "/api/v1/professionals",
                                        "/api/v1/professionals/*",
                                        "/api/v1/professionals/*/services"
                                ).authenticated()

                                .requestMatchers(
                                        HttpMethod.POST,
                                        "/api/v1/professionals",
                                        "/api/v1/professionals/*/services"
                                ).authenticated()

                                .requestMatchers(
                                        HttpMethod.PUT,
                                        "/api/v1/professionals/*"
                                ).authenticated()

                                .requestMatchers(
                                        HttpMethod.PATCH,
                                        "/api/v1/professionals/*/status",
                                        "/api/v1/professionals/*/visibility"
                                ).authenticated()

                                .requestMatchers(
                                        HttpMethod.DELETE,
                                        "/api/v1/professionals/*/services/*"
                                ).authenticated()

                                // =====================================
                                // DISPONIBILIDADE
                                // =====================================

                                .requestMatchers(
                                        HttpMethod.GET,
                                        "/api/v1/availability/slots",
                                        "/api/v1/availability/weekly-hours",
                                        "/api/v1/availability/blocks"
                                ).authenticated()

                                .requestMatchers(
                                        HttpMethod.POST,
                                        "/api/v1/availability/weekly-hours",
                                        "/api/v1/availability/blocks"
                                ).authenticated()

                                // =====================================
                                // AGENDAMENTOS ADMINISTRATIVOS
                                // =====================================

                                .requestMatchers(
                                        HttpMethod.GET,
                                        "/api/v1/bookings",
                                        "/api/v1/bookings/*"
                                ).authenticated()

                                .requestMatchers(
                                        HttpMethod.POST,
                                        "/api/v1/bookings"
                                ).authenticated()

                                .requestMatchers(
                                        HttpMethod.PATCH,
                                        "/api/v1/bookings/*/confirm",
                                        "/api/v1/bookings/*/cancel",
                                        "/api/v1/bookings/*/complete",
                                        "/api/v1/bookings/*/no-show",
                                        "/api/v1/bookings/*/reschedule"
                                ).authenticated()

                                .requestMatchers(
                                        HttpMethod.GET,
                                        "/api/v1/bookings/*/history"
                                ).authenticated()

                                .requestMatchers(
                                        HttpMethod.GET,
                                        "/api/v1/bookings/*/reschedules"
                                ).authenticated()

                                // =====================================
                                // FINANCEIRO - RECEBÍVEIS
                                // =====================================

                                .requestMatchers(
                                        HttpMethod.GET,
                                        "/api/v1/financial/receivables",
                                        "/api/v1/financial/receivables/*",
                                        "/api/v1/financial/receivables/*/payments",
                                        "/api/v1/financial/receivables/*/refunds",
                                        "/api/v1/financial/receivables/*/discounts"
                                ).authenticated()

                                .requestMatchers(
                                        HttpMethod.POST,
                                        "/api/v1/financial/receivables",
                                        "/api/v1/financial/receivables/*/discounts",
                                        "/api/v1/financial/receivables/*/payments",
                                        "/api/v1/financial/payments/*/refunds"
                                ).authenticated()

                                // =====================================
                                // FINANCEIRO - CATEGORIAS DE DESPESAS
                                // =====================================

                                .requestMatchers(
                                        HttpMethod.GET,
                                        "/api/v1/financial/expense-categories",
                                        "/api/v1/financial/expense-categories/*"
                                ).authenticated()

                                .requestMatchers(
                                        HttpMethod.POST,
                                        "/api/v1/financial/expense-categories"
                                ).authenticated()

                                .requestMatchers(
                                        HttpMethod.PUT,
                                        "/api/v1/financial/expense-categories/*"
                                ).authenticated()

                                .requestMatchers(
                                        HttpMethod.PATCH,
                                        "/api/v1/financial/expense-categories/*/activate",
                                        "/api/v1/financial/expense-categories/*/deactivate"
                                ).authenticated()

                                // =====================================
                                // FINANCEIRO - DESPESAS
                                // =====================================

                                .requestMatchers(
                                        HttpMethod.GET,
                                        "/api/v1/financial/expenses",
                                        "/api/v1/financial/expenses/*",
                                        "/api/v1/financial/expenses/*/payments",
                                        "/api/v1/financial/expenses/*/history"
                                ).authenticated()

                                .requestMatchers(
                                        HttpMethod.POST,
                                        "/api/v1/financial/expenses",
                                        "/api/v1/financial/expenses/*/approve",
                                        "/api/v1/financial/expenses/*/cancel",
                                        "/api/v1/financial/expenses/*/payments"
                                ).authenticated()

                                // =====================================
                                // FINANCEIRO - REVERSÕES DE DESPESAS
                                // =====================================

                                .requestMatchers(
                                        HttpMethod.GET,
                                        "/api/v1/financial/expense-payments/*/reversals"
                                ).authenticated()

                                .requestMatchers(
                                        HttpMethod.POST,
                                        "/api/v1/financial/expense-payments/*/reversals"
                                ).authenticated()

                                // =====================================
                                // FINANCEIRO - FLUXO DE CAIXA
                                // =====================================

                                .requestMatchers(
                                        HttpMethod.GET,
                                        "/api/v1/financial/cash-flow",
                                        "/api/v1/financial/cash-flow/movements"
                                ).authenticated()

                                // =====================================
                                // PORTAL PÚBLICO
                                // =====================================

                                .requestMatchers(
                                        HttpMethod.GET,
                                        "/api/v1/public/*",
                                        "/api/v1/public/*/services",
                                        "/api/v1/public/*/professionals",
                                        "/api/v1/public/*/availability"
                                ).permitAll()

                                .requestMatchers(
                                        HttpMethod.POST,
                                        "/api/v1/public/*/customer-verifications",
                                        "/api/v1/public/*/customer-verifications/*/verify",
                                        "/api/v1/public/*/customer-verifications/*/resend",
                                        "/api/v1/public/*/bookings"
                                ).permitAll()

                                .requestMatchers(
                                        HttpMethod.POST,
                                        "/api/v1/public/*/bookings/*/access-verifications",
                                        "/api/v1/public/*/bookings/*/access-verifications/*/verify",
                                        "/api/v1/public/*/bookings/*/access-verifications/*/resend"
                                ).permitAll()

                                // =====================================
                                // NOTIFICAÇÕES - CONSULTAS
                                // =====================================

                                .requestMatchers(
                                        HttpMethod.GET,
                                        "/api/v1/notifications",
                                        "/api/v1/notifications/*",
                                        "/api/v1/notifications/*/attempts",
                                        "/api/v1/notifications/references/*/*",
                                        "/api/v1/notifications/preferences",
                                        "/api/v1/notifications/preferences/*",
                                        "/api/v1/notifications/templates",
                                        "/api/v1/notifications/templates/*"
                                ).authenticated()

                                // =====================================
                                // NOTIFICAÇÕES - PREFERÊNCIAS
                                // =====================================

                                .requestMatchers(
                                        HttpMethod.PUT,
                                        "/api/v1/notifications/preferences"
                                ).authenticated()

                                // =====================================
                                // NOTIFICAÇÕES - TEMPLATES
                                // =====================================

                                .requestMatchers(
                                        HttpMethod.POST,
                                        "/api/v1/notifications/templates"
                                ).authenticated()

                                .requestMatchers(
                                        HttpMethod.PATCH,
                                        "/api/v1/notifications/templates/*/activate",
                                        "/api/v1/notifications/templates/*/deactivate"
                                ).authenticated()

                                // =====================================
                                // DOCUMENTAÇÃO
                                // =====================================

                                .requestMatchers(
                                        HttpMethod.GET,
                                        "/swagger-ui.html",
                                        "/swagger-ui/**",
                                        "/v3/api-docs",
                                        "/v3/api-docs/**",
                                        "/v3/api-docs.yaml"
                                ).permitAll()

                                // =====================================
                                // TRATAMENTO DE ERROS
                                // =====================================

                                .dispatcherTypeMatchers(
                                        DispatcherType.ERROR
                                ).permitAll()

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

    @Bean
    CorsConfigurationSource corsConfigurationSource() {

        CorsConfiguration configuration =
                new CorsConfiguration();

        configuration.setAllowedOrigins(
                List.of("http://localhost:4200")
        );

        configuration.setAllowedMethods(
                List.of(
                        "GET",
                        "POST",
                        "PUT",
                        "PATCH",
                        "DELETE",
                        "OPTIONS"
                )
        );

        configuration.setAllowedHeaders(
                List.of(
                        "Authorization",
                        "Content-Type",
                        "Idempotency-Key",
                        "X-CSRF-TOKEN",
                        "X-XSRF-TOKEN"
                )
        );

        configuration.addExposedHeader("Retry-After");

        configuration.addExposedHeader(
                "Idempotency-Replayed"
        );

        configuration.setAllowCredentials(true);

        UrlBasedCorsConfigurationSource source =
                new UrlBasedCorsConfigurationSource();

        source.registerCorsConfiguration(
                "/api/**",
                configuration
        );

        return source;
    }
}
