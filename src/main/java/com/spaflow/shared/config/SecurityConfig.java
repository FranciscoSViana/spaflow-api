package com.spaflow.shared.config;

import com.spaflow.shared.security.*;
import jakarta.servlet.DispatcherType;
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
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

@Configuration
public class SecurityConfig {

    private final JwtRoleConverter jwtRoleConverter;

    private final HttpSecurityPolicy httpSecurityPolicy;

    private final AdministrativeAuthorizationManager
            administrativeAuthorizationManager;

    private final PlatformMonitoringAuthorizationManager
            platformMonitoringAuthorizationManager;

    public SecurityConfig(
            JwtRoleConverter jwtRoleConverter,
            AdministrativeAuthorizationManager administrativeAuthorizationManager,
            PlatformMonitoringAuthorizationManager platformMonitoringAuthorizationManager,
            Environment environment
    ) {

        this.jwtRoleConverter = jwtRoleConverter;

        this.administrativeAuthorizationManager =
                administrativeAuthorizationManager;

        this.platformMonitoringAuthorizationManager =
                platformMonitoringAuthorizationManager;

        this.httpSecurityPolicy =
                new HttpSecurityPolicy(environment);
    }

    @Bean
    @Order(1)
    SecurityFilterChain authSecurityFilterChain(
            HttpSecurity http
    ) throws Exception {

        http
                .securityMatcher(
                        "/api/v1/auth/**",
                        "/api/v1/platform/auth/**",
                        "/api/v1/customer/auth/**"
                )

                .cors(Customizer.withDefaults())

                .headers(headers ->
                        SecurityHeadersPolicy.configure(
                                headers,
                                httpSecurityPolicy.isProduction()
                        )
                )

                .csrf(csrf -> csrf
                        .csrfTokenRepository(
                                httpSecurityPolicy
                                        .csrfTokenRepository()
                        )
                        .csrfTokenRequestHandler(
                                new SpaFlowCsrfTokenRequestHandler()
                        )
                        .requireCsrfProtectionMatcher(
                                AuthenticationEndpointPolicy
                                        .csrfProtectionMatcher()
                        )
                )

                .sessionManagement(session ->
                        session.sessionCreationPolicy(
                                SessionCreationPolicy.STATELESS
                        )
                )

                .formLogin(form -> form.disable())

                .httpBasic(basic -> basic.disable())

                .logout(logout -> logout.disable())

                .requestCache(cache -> cache.disable())

                .authorizeHttpRequests(auth -> auth

                        .requestMatchers(
                                HttpMethod.GET,
                                "/api/v1/auth/csrf"
                        ).permitAll()

                        .requestMatchers(
                                HttpMethod.POST,
                                AuthenticationEndpointPolicy.postPaths()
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

                .headers(headers ->
                        SecurityHeadersPolicy.configure(
                                headers,
                                httpSecurityPolicy.isProduction()
                        )
                )

                // API autenticada por Bearer Token.
                // Os endpoints de autenticação que utilizam
                // refresh cookie possuem cadeia CSRF própria.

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
                                // CONTROLE DE ACESSO
                                // =====================================

                                .requestMatchers(
                                        "/api/v1/access/**"
                                ).access(administrativeAuthorizationManager)

                                // MONITORAMENTO GLOBAL DA PLATAFORMA

                                .requestMatchers(
                                        HttpMethod.GET,
                                        "/api/v1/platform/dashboard/tenants",
                                        "/api/v1/platform/audit/events"
                                ).access(platformMonitoringAuthorizationManager)

                                // =====================================
                                // INFRAESTRUTURA
                                // =====================================

                                .requestMatchers(
                                        HttpMethod.GET,
                                        "/actuator/health"
                                ).permitAll()

                                // =====================================
                                // CLIENTES - REVISÃO DE RELACIONAMENTO
                                // =====================================

                                .requestMatchers(
                                        HttpMethod.GET,
                                        "/api/v1/customers/link-requests/*"
                                ).hasRole("TENANT_OWNER")

                                .requestMatchers(
                                        HttpMethod.POST,
                                        "/api/v1/customers/link-requests/*/approve",
                                        "/api/v1/customers/link-requests/*/reject"
                                ).hasRole("TENANT_OWNER")

                                // =====================================
                                // CLIENTES
                                // =====================================

                                .requestMatchers(
                                        HttpMethod.GET,
                                        "/api/v1/customers",
                                        "/api/v1/customers/*"
                                ).access(administrativeAuthorizationManager)

                                .requestMatchers(
                                        HttpMethod.POST,
                                        "/api/v1/customers"
                                ).access(administrativeAuthorizationManager)

                                .requestMatchers(
                                        HttpMethod.PUT,
                                        "/api/v1/customers/*"
                                ).access(administrativeAuthorizationManager)

                                // =====================================
                                // CONFIGURAÇÕES DO TENANT
                                // =====================================

                                .requestMatchers(
                                        "/api/v1/admin/tenants/*/settings",
                                        "/api/v1/admin/tenants/*/booking-policy",
                                        "/api/v1/admin/tenants/*/domains",
                                        "/api/v1/admin/tenants/*/domains/**"
                                ).access(administrativeAuthorizationManager)

                                // =====================================
                                // ADMINISTRAÇÃO DA PLATAFORMA
                                // =====================================

                                .requestMatchers(
                                        "/api/v1/admin/tenants",
                                        "/api/v1/admin/tenants/*"
                                ).access(administrativeAuthorizationManager)

                                .requestMatchers(
                                        HttpMethod.POST,
                                        "/api/v1/admin/tenants/*/access/provision"
                                ).access(administrativeAuthorizationManager)

                                // =====================================
                                // CATÁLOGO DE SERVIÇOS
                                // =====================================

                                .requestMatchers(
                                        HttpMethod.GET,
                                        "/api/v1/service-categories",
                                        "/api/v1/service-categories/*",
                                        "/api/v1/services",
                                        "/api/v1/services/*"
                                ).access(administrativeAuthorizationManager)

                                .requestMatchers(
                                        HttpMethod.POST,
                                        "/api/v1/service-categories",
                                        "/api/v1/services"
                                ).access(administrativeAuthorizationManager)

                                .requestMatchers(
                                        HttpMethod.PUT,
                                        "/api/v1/service-categories/*",
                                        "/api/v1/services/*"
                                ).access(administrativeAuthorizationManager)

                                .requestMatchers(
                                        HttpMethod.PATCH,
                                        "/api/v1/service-categories/*/status",
                                        "/api/v1/services/*/status",
                                        "/api/v1/services/*/visibility"
                                ).access(administrativeAuthorizationManager)

                                // =====================================
                                // PROFISSIONAIS
                                // =====================================

                                .requestMatchers(
                                        HttpMethod.GET,
                                        "/api/v1/professionals",
                                        "/api/v1/professionals/*",
                                        "/api/v1/professionals/*/services"
                                ).access(administrativeAuthorizationManager)

                                .requestMatchers(
                                        HttpMethod.POST,
                                        "/api/v1/professionals",
                                        "/api/v1/professionals/*/services"
                                ).access(administrativeAuthorizationManager)

                                .requestMatchers(
                                        HttpMethod.PUT,
                                        "/api/v1/professionals/*"
                                ).access(administrativeAuthorizationManager)

                                .requestMatchers(
                                        HttpMethod.PATCH,
                                        "/api/v1/professionals/*/status",
                                        "/api/v1/professionals/*/visibility"
                                ).access(administrativeAuthorizationManager)

                                .requestMatchers(
                                        HttpMethod.DELETE,
                                        "/api/v1/professionals/*/services/*"
                                ).access(administrativeAuthorizationManager)

                                // =====================================
                                // DISPONIBILIDADE
                                // =====================================

                                .requestMatchers(
                                        HttpMethod.GET,
                                        "/api/v1/availability/context",
                                        "/api/v1/availability/slots",
                                        "/api/v1/availability/weekly-hours",
                                        "/api/v1/availability/weekly-hours/*",
                                        "/api/v1/availability/blocks/*",
                                        "/api/v1/availability/blocks"
                                ).access(administrativeAuthorizationManager)

                                .requestMatchers(
                                        HttpMethod.POST,
                                        "/api/v1/availability/weekly-hours",
                                        "/api/v1/availability/blocks"
                                ).access(administrativeAuthorizationManager)

                                .requestMatchers(
                                        HttpMethod.PUT,
                                        "/api/v1/availability/weekly-hours/*",
                                        "/api/v1/availability/blocks/*"
                                ).access(administrativeAuthorizationManager)

                                .requestMatchers(
                                        HttpMethod.DELETE,
                                        "/api/v1/availability/weekly-hours/*",
                                        "/api/v1/availability/blocks/*"
                                ).access(administrativeAuthorizationManager)

                                // =====================================
                                // AGENDAMENTOS ADMINISTRATIVOS
                                // =====================================

                                .requestMatchers(
                                        HttpMethod.GET,
                                        "/api/v1/bookings",
                                        "/api/v1/bookings/*"
                                ).access(administrativeAuthorizationManager)

                                .requestMatchers(
                                        HttpMethod.POST,
                                        "/api/v1/bookings"
                                ).access(administrativeAuthorizationManager)

                                .requestMatchers(
                                        HttpMethod.PATCH,
                                        "/api/v1/bookings/*/confirm",
                                        "/api/v1/bookings/*/cancel",
                                        "/api/v1/bookings/*/complete",
                                        "/api/v1/bookings/*/no-show",
                                        "/api/v1/bookings/*/reschedule"
                                ).access(administrativeAuthorizationManager)

                                .requestMatchers(
                                        HttpMethod.GET,
                                        "/api/v1/bookings/*/history"
                                ).access(administrativeAuthorizationManager)

                                .requestMatchers(
                                        HttpMethod.GET,
                                        "/api/v1/bookings/*/reschedules"
                                ).access(administrativeAuthorizationManager)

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
                                ).access(administrativeAuthorizationManager)

                                .requestMatchers(
                                        HttpMethod.POST,
                                        "/api/v1/financial/receivables",
                                        "/api/v1/financial/receivables/*/discounts",
                                        "/api/v1/financial/receivables/*/payments",
                                        "/api/v1/financial/payments/*/refunds"
                                ).access(administrativeAuthorizationManager)

                                // =====================================
                                // FINANCEIRO - CATEGORIAS DE DESPESAS
                                // =====================================

                                .requestMatchers(
                                        HttpMethod.GET,
                                        "/api/v1/financial/expense-categories",
                                        "/api/v1/financial/expense-categories/*"
                                ).access(administrativeAuthorizationManager)

                                .requestMatchers(
                                        HttpMethod.POST,
                                        "/api/v1/financial/expense-categories"
                                ).access(administrativeAuthorizationManager)

                                .requestMatchers(
                                        HttpMethod.PUT,
                                        "/api/v1/financial/expense-categories/*"
                                ).access(administrativeAuthorizationManager)

                                .requestMatchers(
                                        HttpMethod.PATCH,
                                        "/api/v1/financial/expense-categories/*/activate",
                                        "/api/v1/financial/expense-categories/*/deactivate"
                                ).access(administrativeAuthorizationManager)

                                // =====================================
                                // FINANCEIRO - DESPESAS
                                // =====================================

                                .requestMatchers(
                                        HttpMethod.GET,
                                        "/api/v1/financial/expenses",
                                        "/api/v1/financial/expenses/*",
                                        "/api/v1/financial/expenses/*/payments",
                                        "/api/v1/financial/expenses/*/history"
                                ).access(administrativeAuthorizationManager)

                                .requestMatchers(
                                        HttpMethod.POST,
                                        "/api/v1/financial/expenses",
                                        "/api/v1/financial/expenses/*/approve",
                                        "/api/v1/financial/expenses/*/cancel",
                                        "/api/v1/financial/expenses/*/payments"
                                ).access(administrativeAuthorizationManager)

                                // =====================================
                                // FINANCEIRO - REVERSÕES DE DESPESAS
                                // =====================================

                                .requestMatchers(
                                        HttpMethod.GET,
                                        "/api/v1/financial/expense-payments/*/reversals"
                                ).access(administrativeAuthorizationManager)

                                .requestMatchers(
                                        HttpMethod.POST,
                                        "/api/v1/financial/expense-payments/*/reversals"
                                ).access(administrativeAuthorizationManager)

                                // =====================================
                                // FINANCEIRO - FLUXO DE CAIXA
                                // =====================================

                                .requestMatchers(
                                        HttpMethod.GET,
                                        "/api/v1/financial/cash-flow",
                                        "/api/v1/financial/cash-flow/movements"
                                ).access(administrativeAuthorizationManager)

                                // =====================================
                                // CADASTRO PUBLICO DE ESTABELECIMENTOS
                                // =====================================

                                .requestMatchers(
                                        HttpMethod.POST,
                                        "/api/v1/onboarding/establishments",
                                        "/api/v1/onboarding/establishments/verify-email",
                                        "/api/v1/onboarding/establishments/resend-verification"
                                ).permitAll()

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
                                ).access(administrativeAuthorizationManager)

                                // =====================================
                                // NOTIFICAÇÕES - PREFERÊNCIAS
                                // =====================================

                                .requestMatchers(
                                        HttpMethod.PUT,
                                        "/api/v1/notifications/preferences"
                                ).access(administrativeAuthorizationManager)

                                // =====================================
                                // NOTIFICAÇÕES - TEMPLATES
                                // =====================================

                                .requestMatchers(
                                        HttpMethod.POST,
                                        "/api/v1/notifications/templates"
                                ).access(administrativeAuthorizationManager)

                                .requestMatchers(
                                        HttpMethod.PATCH,
                                        "/api/v1/notifications/templates/*/activate",
                                        "/api/v1/notifications/templates/*/deactivate"
                                ).access(administrativeAuthorizationManager)

                                // ==================================================
                                // DASHBOARD OPERACIONAL
                                // ==================================================

                                .requestMatchers(
                                        HttpMethod.GET,
                                        "/api/v1/dashboard/operational",
                                        "/api/v1/dashboard/bookings/trend",
                                        "/api/v1/dashboard/occupancy",
                                        "/api/v1/dashboard/financial",
                                        "/api/v1/dashboard/financial/receivables",
                                        "/api/v1/dashboard/financial/trend",
                                        "/api/v1/dashboard/financial/payment-methods",
                                        "/api/v1/dashboard/financial/services",
                                        "/api/v1/dashboard/financial/professionals",
                                        "/api/v1/dashboard/services/performance",
                                        "/api/v1/dashboard/professionals/performance",
                                        "/api/v1/dashboard/customers/summary",
                                        "/api/v1/dashboard/bookings/demand"
                                ).access(administrativeAuthorizationManager)

                                .requestMatchers(
                                        HttpMethod.GET,
                                        "/api/v1/reports/bookings",
                                        "/api/v1/reports/bookings/export",
                                        "/api/v1/reports/financial",
                                        "/api/v1/reports/financial/export"
                                ).access(administrativeAuthorizationManager)

                                // Administração global dos cadastros.

                                .requestMatchers(
                                        HttpMethod.GET,
                                        "/api/v1/platform/registrations",
                                        "/api/v1/platform/registrations/*"
                                ).hasRole("PLATFORM_OWNER")

                                .requestMatchers(
                                        HttpMethod.POST,
                                        "/api/v1/platform/registrations/*/approve",
                                        "/api/v1/platform/registrations/*/reject",
                                        "/api/v1/platform/registrations/*/resend-invitation"
                                ).hasRole("PLATFORM_OWNER")

                                // =====================================
                                // CMS - ADMINISTRACAO
                                // =====================================

                                .requestMatchers(
                                        HttpMethod.GET,
                                        "/api/v1/website/admin/*",
                                        "/api/v1/website/admin/*/versions",
                                        "/api/v1/website/admin/*/versions/*"
                                ).access(administrativeAuthorizationManager)

                                .requestMatchers(
                                        HttpMethod.PUT,
                                        "/api/v1/website/admin/*/draft"
                                ).access(administrativeAuthorizationManager)

                                .requestMatchers(
                                        HttpMethod.POST,
                                        "/api/v1/website/admin/*/publish",
                                        "/api/v1/website/admin/*/unpublish",
                                        "/api/v1/website/admin/*/restore"
                                ).access(administrativeAuthorizationManager)

                                // =====================================
                                // CMS - PUBLICACOES PUBLICAS
                                // =====================================

                                .requestMatchers(
                                        HttpMethod.GET,
                                        "/api/v1/website/public/platform",
                                        "/api/v1/website/public/establishments",
                                        "/api/v1/website/public/establishments/*"
                                ).permitAll()

                                // Ativação pública mediante convite de uso único.

                                .requestMatchers(
                                        HttpMethod.POST,
                                        "/api/v1/onboarding/establishments/activate-owner"
                                ).permitAll()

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
    UrlBasedCorsConfigurationSource corsConfigurationSource() {

        return httpSecurityPolicy
                .corsConfigurationSource();
    }
}
