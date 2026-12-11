package com.spaflow.access.adapter.in.web;

import com.spaflow.access.application.AccessManagementService;
import com.spaflow.shared.support.TestAuthentication;
import com.spaflow.shared.support.TestJwtKeys;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request
        .SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request
        .SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request
        .MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result
        .MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
@DirtiesContext(
        classMode = DirtiesContext.ClassMode.AFTER_CLASS
)
class AccessManagementControllerSecurityTest {

    @Container
    static final PostgreSQLContainer<?> postgres =
            new PostgreSQLContainer<>("postgres:17");

    @DynamicPropertySource
    static void databaseProperties(
            DynamicPropertyRegistry registry
    ) {

        registry.add(
                "spring.datasource.url",
                postgres::getJdbcUrl
        );

        registry.add(
                "spring.datasource.username",
                postgres::getUsername
        );

        registry.add(
                "spring.datasource.password",
                postgres::getPassword
        );

        TestJwtKeys.register(registry);
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private FilterChainProxy springSecurityFilterChain;

    @MockitoBean
    private AccessManagementService accessManagement;

    private final UUID tenantId = UUID.randomUUID();

    private final UUID userId = UUID.randomUUID();

    private final UUID administratorId = UUID.randomUUID();

    private final UUID roleId = UUID.randomUUID();

    private String assignUrl() {

        return "/api/v1/access/tenants/" + tenantId
                + "/users/" + userId + "/roles";
    }

    private String assignBody() {

        return """
                {"roleId":"%s"}
                """.formatted(roleId);
    }

    private org.springframework.test.web.servlet.request
            .RequestPostProcessor administrator() {

        return TestAuthentication.tenant(
                administratorId,
                tenantId,
                "TENANT_OWNER"
        );
    }

    @Test
    void shouldRejectRequestWithoutJwt() throws Exception {

        mockMvc.perform(post(assignUrl())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(assignBody()))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(accessManagement);
    }

    @Test
    void shouldAcceptBearerRequestWithoutCsrf()
            throws Exception {

        mockMvc.perform(post(assignUrl())
                        .with(administrator())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(assignBody()))
                .andExpect(status().isNoContent());

        verify(accessManagement).assignTenantRole(
                any(),
                eq(tenantId),
                eq(userId),
                eq(roleId)
        );
    }

    @Test
    void shouldAllowAuthenticatedRequestWithCsrf()
            throws Exception {

        mockMvc.perform(post(assignUrl())
                        .with(csrf())
                        .with(administrator())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(assignBody()))
                .andExpect(status().isNoContent());

        verify(accessManagement).assignTenantRole(
                any(),
                eq(tenantId),
                eq(userId),
                eq(roleId)
        );
    }

    @Test
    void shouldReturnForbiddenWhenServiceDeniesAccess()
            throws Exception {

        doThrow(new AccessDeniedException("Acesso negado"))
                .when(accessManagement)
                .assignTenantRole(
                        any(),
                        eq(tenantId),
                        eq(userId),
                        eq(roleId)
                );

        mockMvc.perform(post(assignUrl())
                        .with(csrf())
                        .with(administrator())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(assignBody()))
                .andExpect(status().isForbidden());

        verify(accessManagement).assignTenantRole(
                any(),
                eq(tenantId),
                eq(userId),
                eq(roleId)
        );
    }

    @Test
    void shouldRejectInvalidRequestBody()
            throws Exception {

        mockMvc.perform(post(assignUrl())
                        .with(csrf())
                        .with(administrator())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(accessManagement);
    }

    @Test
    void shouldNotRequireCsrfForAccessManagement()
            throws Exception {

        mockMvc.perform(post(assignUrl())
                        .with(csrf().useInvalidToken())
                        .with(administrator())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(assignBody()))
                .andExpect(status().isNoContent());

        verify(accessManagement).assignTenantRole(
                any(),
                eq(tenantId),
                eq(userId),
                eq(roleId)
        );
    }

    @Test
    void shouldRejectAnonymousRequest()
            throws Exception {

        mockMvc.perform(post(assignUrl())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(assignBody()))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(accessManagement);
    }

    @Test
    void shouldRejectCustomerAuthentication()
            throws Exception {

        mockMvc.perform(post(assignUrl())
                        .with(TestAuthentication.customer(userId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(assignBody()))
                .andExpect(status().isForbidden());

        verifyNoInteractions(accessManagement);
    }

    @Test
    void shouldRejectJwtWithoutRole()
            throws Exception {

        mockMvc.perform(post(assignUrl())
                        .with(jwt().jwt(token -> token
                                .subject(administratorId.toString())
                                .claim("context", "TENANT")
                                .claim(
                                        "tenant_id",
                                        tenantId.toString()
                                )))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(assignBody()))
                .andExpect(status().isForbidden());

        verifyNoInteractions(accessManagement);
    }

    @Test
    void shouldRejectTenantJwtWithoutTenant()
            throws Exception {

        mockMvc.perform(post(assignUrl())
                        .with(jwt().jwt(token -> token
                                .subject(administratorId.toString())
                                .claim("context", "TENANT")
                                .claim("role", "TENANT_OWNER")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(assignBody()))
                .andExpect(status().isForbidden());

        verifyNoInteractions(accessManagement);
    }

    @Test
    void shouldRejectIncompatibleAuthenticationContext()
            throws Exception {

        mockMvc.perform(post(assignUrl())
                        .with(jwt().jwt(token -> token
                                .subject(administratorId.toString())
                                .claim("context", "CUSTOMER")
                                .claim("role", "TENANT_OWNER")
                                .claim(
                                        "tenant_id",
                                        tenantId.toString()
                                )))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(assignBody()))
                .andExpect(status().isForbidden());

        verifyNoInteractions(accessManagement);
    }
}
