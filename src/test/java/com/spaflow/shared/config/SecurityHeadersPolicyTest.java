package com.spaflow.shared.config;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class SecurityHeadersPolicyTest {

    @ParameterizedTest
    @ValueSource(strings = {
            "local",
            "prod"
    })
    void shouldPreventClickjacking(
            String profile
    ) throws Exception {

        try (var context = context(profile)) {

            mvc(context)
                    .perform(get("/security-probe"))
                    .andExpect(status().isOk())
                    .andExpect(
                            header().string(
                                    "X-Frame-Options",
                                    "DENY"
                            )
                    );
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "local",
            "prod"
    })
    void shouldPreventContentTypeSniffing(
            String profile
    ) throws Exception {

        try (var context = context(profile)) {

            mvc(context)
                    .perform(get("/security-probe"))
                    .andExpect(
                            header().string(
                                    "X-Content-Type-Options",
                                    "nosniff"
                            )
                    );
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "local",
            "prod"
    })
    void shouldPreventReferrerLeakage(
            String profile
    ) throws Exception {

        try (var context = context(profile)) {

            mvc(context)
                    .perform(get("/security-probe"))
                    .andExpect(
                            header().string(
                                    "Referrer-Policy",
                                    "no-referrer"
                            )
                    );
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "local",
            "prod"
    })
    void shouldPreventSensitiveResponseCaching(
            String profile
    ) throws Exception {

        try (var context = context(profile)) {

            mvc(context)
                    .perform(get("/security-probe"))
                    .andExpect(
                            header().string(
                                    "Cache-Control",
                                    containsString("no-store")
                            )
                    )
                    .andExpect(
                            header().string(
                                    "Cache-Control",
                                    containsString("no-cache")
                            )
                    );
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "local",
            "prod"
    })
    void shouldRestrictBrowserPermissions(
            String profile
    ) throws Exception {

        try (var context = context(profile)) {

            mvc(context)
                    .perform(get("/security-probe"))
                    .andExpect(
                            header().string(
                                    "Permissions-Policy",
                                    SecurityHeadersPolicy
                                            .PERMISSIONS_POLICY
                            )
                    );
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "prod",
            "production"
    })
    void shouldApplyProductionCsp(
            String profile
    ) throws Exception {

        try (var context = context(profile)) {

            mvc(context)
                    .perform(get("/security-probe"))
                    .andExpect(
                            header().string(
                                    "Content-Security-Policy",
                                    SecurityHeadersPolicy
                                            .API_CONTENT_SECURITY_POLICY
                            )
                    );
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "local",
            "test"
    })
    void shouldNotBreakLocalDocumentationWithApiCsp(
            String profile
    ) throws Exception {

        try (var context = context(profile)) {

            mvc(context)
                    .perform(get("/security-probe"))
                    .andExpect(
                            header().doesNotExist(
                                    "Content-Security-Policy"
                            )
                    );
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "local",
            "prod"
    })
    void shouldApplyHstsToSecureRequests(
            String profile
    ) throws Exception {

        try (var context = context(profile)) {

            mvc(context)
                    .perform(
                            get("/security-probe")
                                    .secure(true)
                    )
                    .andExpect(
                            header().string(
                                    "Strict-Transport-Security",
                                    containsString(
                                            "max-age=31536000"
                                    )
                            )
                    )
                    .andExpect(
                            header().string(
                                    "Strict-Transport-Security",
                                    not(
                                            containsString(
                                                    "includeSubDomains"
                                            )
                                    )
                            )
                    )
                    .andExpect(
                            header().string(
                                    "Strict-Transport-Security",
                                    not(
                                            containsString(
                                                    "preload"
                                            )
                                    )
                            )
                    );
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "local",
            "prod"
    })
    void shouldNotApplyHstsToInsecureRequests(
            String profile
    ) throws Exception {

        try (var context = context(profile)) {

            mvc(context)
                    .perform(
                            get("/security-probe")
                                    .secure(false)
                    )
                    .andExpect(
                            header().doesNotExist(
                                    "Strict-Transport-Security"
                            )
                    );
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "X-Forwarded-Proto",
            "Forwarded"
    })
    void shouldNotTrustSpoofedHttpsHeaders(
            String headerName
    ) throws Exception {

        try (var context = context("prod")) {

            String value =
                    "Forwarded".equals(headerName)
                            ? "proto=https"
                            : "https";

            mvc(context)
                    .perform(
                            get("/security-probe")
                                    .secure(false)
                                    .header(
                                            headerName,
                                            value
                                    )
                    )
                    .andExpect(
                            header().doesNotExist(
                                    "Strict-Transport-Security"
                            )
                    );
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "local",
            "prod"
    })
    void shouldApplyHeadersToDeniedRequests(
            String profile
    ) throws Exception {

        try (var context = context(profile)) {

            mvc(context)
                    .perform(get("/restricted"))
                    .andExpect(
                            status().isForbidden()
                    )
                    .andExpect(
                            header().string(
                                    "X-Frame-Options",
                                    "DENY"
                            )
                    )
                    .andExpect(
                            header().string(
                                    "X-Content-Type-Options",
                                    "nosniff"
                            )
                    )
                    .andExpect(
                            header().string(
                                    "Cache-Control",
                                    containsString("no-store")
                            )
                    );
        }
    }

    private AnnotationConfigWebApplicationContext
    context(String profile) {

        AnnotationConfigWebApplicationContext context =
                new AnnotationConfigWebApplicationContext();

        context.setServletContext(
                new MockServletContext()
        );

        context.getEnvironment()
                .setActiveProfiles(profile);

        context.register(
                TestSecurityConfiguration.class
        );

        context.refresh();

        return context;
    }

    private MockMvc mvc(
            AnnotationConfigWebApplicationContext context
    ) {

        FilterChainProxy filterChain =
                context.getBean(
                        "springSecurityFilterChain",
                        FilterChainProxy.class
                );

        return MockMvcBuilders
                .standaloneSetup(
                        new SecurityProbeController()
                )
                .addFilters(filterChain)
                .build();
    }

    @Configuration(proxyBeanMethods = false)
    @EnableWebSecurity
    static class TestSecurityConfiguration {

        @Bean
        SecurityFilterChain testSecurityFilterChain(
                HttpSecurity http,
                Environment environment
        ) throws Exception {

            HttpSecurityPolicy policy =
                    new HttpSecurityPolicy(
                            environment
                    );

            http
                    .headers(
                            headers ->
                                    SecurityHeadersPolicy
                                            .configure(
                                                    headers,
                                                    policy.isProduction()
                                            )
                    )
                    .authorizeHttpRequests(
                            authorization -> authorization
                                    .requestMatchers(
                                            "/security-probe"
                                    )
                                    .permitAll()
                                    .anyRequest()
                                    .denyAll()
                    );

            return http.build();
        }
    }

    @RestController
    static class SecurityProbeController {

        @GetMapping("/security-probe")
        String probe() {

            return "ok";
        }
    }
}
