
package com.spaflow.access.adapter.in.web;

import com.spaflow.access.application.port.in.AccessAssignmentQueryUseCase;
import com.spaflow.access.application.port.in.AccessQueryUseCase;
import com.spaflow.access.domain.model.AccessAssignmentModels.RolePermissions;
import com.spaflow.access.domain.model.AccessAssignmentModels.UserPermissions;
import com.spaflow.access.domain.model.AccessAssignmentModels.UserRoles;
import com.spaflow.access.domain.model.AccessQueryModels.UserPage;
import com.spaflow.shared.support.TestAuthentication;
import com.spaflow.shared.support.TestJwtKeys;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
@DirtiesContext(
        classMode = DirtiesContext.ClassMode.AFTER_CLASS
)
class AccessQueryControllersSecurityTest {

    private static final String BASE =
            "/api/v1/access";

    private static final UUID TENANT_ID =
            UUID.randomUUID();

    private static final UUID OTHER_TENANT_ID =
            UUID.randomUUID();

    private static final UUID ACTOR_ID =
            UUID.randomUUID();

    private static final UUID USER_ID =
            UUID.randomUUID();

    private static final UUID ROLE_ID =
            UUID.randomUUID();

    private static final String TENANT_BASE =
            BASE + "/tenants/" + TENANT_ID;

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

    @MockitoBean
    private AccessQueryUseCase accessQuery;

    @MockitoBean
    private AccessAssignmentQueryUseCase assignmentQuery;

    static Stream<String> endpoints() {

        return Stream.of(
                BASE + "/platform/users",
                BASE + "/platform/roles",
                BASE + "/platform/permissions",
                BASE + "/platform/roles/"
                        + ROLE_ID + "/permissions",

                TENANT_BASE + "/users",
                TENANT_BASE + "/roles",
                TENANT_BASE + "/permissions",
                TENANT_BASE + "/roles/"
                        + ROLE_ID + "/permissions",
                TENANT_BASE + "/users/"
                        + USER_ID + "/roles",
                TENANT_BASE + "/users/"
                        + USER_ID + "/permissions"
        );
    }

    private RequestPostProcessor tenantOwner() {

        return TestAuthentication.tenant(
                ACTOR_ID,
                TENANT_ID,
                "TENANT_OWNER"
        );
    }

    private RequestPostProcessor platformOwner() {

        return jwt().jwt(token -> token
                .subject(ACTOR_ID.toString())
                .claim("context", "PLATFORM")
                .claim("role", "PLATFORM_OWNER")
        );
    }

    private void verifyNoQueries() {

        verifyNoInteractions(
                accessQuery,
                assignmentQuery
        );
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    void shouldRejectAnonymousRequests(
            String endpoint
    ) throws Exception {

        mockMvc.perform(get(endpoint))
                .andExpect(status().isUnauthorized());

        verifyNoQueries();
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    void shouldRejectCustomerRequests(
            String endpoint
    ) throws Exception {

        mockMvc.perform(
                        get(endpoint)
                                .with(
                                        TestAuthentication.customer(
                                                USER_ID
                                        )
                                )
                )
                .andExpect(status().isForbidden());

        verifyNoQueries();
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    void shouldRejectJwtWithoutRole(
            String endpoint
    ) throws Exception {

        mockMvc.perform(
                        get(endpoint)
                                .with(jwt().jwt(token -> token
                                        .subject(ACTOR_ID.toString())
                                        .claim("context", "TENANT")
                                        .claim(
                                                "tenant_id",
                                                TENANT_ID.toString()
                                        )
                                ))
                )
                .andExpect(status().isForbidden());

        verifyNoQueries();
    }

    @ParameterizedTest
    @MethodSource("endpoints")
    void shouldRejectTenantJwtWithoutTenant(
            String endpoint
    ) throws Exception {

        mockMvc.perform(
                        get(endpoint)
                                .with(jwt().jwt(token -> token
                                        .subject(ACTOR_ID.toString())
                                        .claim("context", "TENANT")
                                        .claim("role", "TENANT_OWNER")
                                ))
                )
                .andExpect(status().isForbidden());

        verifyNoQueries();
    }

    @Test
    void shouldReturnPlatformUsersWithoutCache()
            throws Exception {

        when(accessQuery.findPlatformUsers(
                any(),
                eq(0),
                eq(20)
        )).thenReturn(
                UserPage.of(List.of(), 0, 20, 0)
        );

        mockMvc.perform(
                        get(BASE + "/platform/users")
                                .with(platformOwner())
                )
                .andExpect(status().isOk())
                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL,
                        containsString("no-store")
                ))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.totalElements").value(0))
                .andExpect(jsonPath("$.content").isArray());

        verify(accessQuery).findPlatformUsers(
                any(),
                eq(0),
                eq(20)
        );

        verifyNoInteractions(assignmentQuery);
    }

    @Test
    void shouldReturnTenantUsersWithRequestedPagination()
            throws Exception {

        when(accessQuery.findTenantUsers(
                any(),
                eq(TENANT_ID),
                eq(2),
                eq(50)
        )).thenReturn(
                UserPage.of(List.of(), 2, 50, 100)
        );

        mockMvc.perform(
                        get(TENANT_BASE + "/users")
                                .param("page", "2")
                                .param("size", "50")
                                .with(tenantOwner())
                )
                .andExpect(status().isOk())
                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL,
                        containsString("no-store")
                ))
                .andExpect(jsonPath("$.page").value(2))
                .andExpect(jsonPath("$.size").value(50))
                .andExpect(jsonPath("$.totalElements").value(100))
                .andExpect(jsonPath("$.totalPages").value(2));

        verify(accessQuery).findTenantUsers(
                any(),
                eq(TENANT_ID),
                eq(2),
                eq(50)
        );
    }

    @Test
    void shouldReturnPlatformRoles()
            throws Exception {

        when(accessQuery.findPlatformRoles(any()))
                .thenReturn(List.of());

        mockMvc.perform(
                        get(BASE + "/platform/roles")
                                .with(platformOwner())
                )
                .andExpect(status().isOk())
                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL,
                        containsString("no-store")
                ))
                .andExpect(jsonPath("$").isArray());

        verify(accessQuery).findPlatformRoles(any());
    }

    @Test
    void shouldReturnTenantRoles()
            throws Exception {

        when(accessQuery.findTenantRoles(
                any(),
                eq(TENANT_ID)
        )).thenReturn(List.of());

        mockMvc.perform(
                        get(TENANT_BASE + "/roles")
                                .with(tenantOwner())
                )
                .andExpect(status().isOk())
                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL,
                        containsString("no-store")
                ))
                .andExpect(jsonPath("$").isArray());

        verify(accessQuery).findTenantRoles(
                any(),
                eq(TENANT_ID)
        );
    }

    @Test
    void shouldReturnPlatformPermissions()
            throws Exception {

        when(accessQuery.findPlatformPermissions(any()))
                .thenReturn(List.of());

        mockMvc.perform(
                        get(BASE + "/platform/permissions")
                                .with(platformOwner())
                )
                .andExpect(status().isOk())
                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL,
                        containsString("no-store")
                ))
                .andExpect(jsonPath("$").isArray());

        verify(accessQuery)
                .findPlatformPermissions(any());
    }

    @Test
    void shouldReturnTenantPermissions()
            throws Exception {

        when(accessQuery.findTenantPermissions(
                any(),
                eq(TENANT_ID)
        )).thenReturn(List.of());

        mockMvc.perform(
                        get(TENANT_BASE + "/permissions")
                                .with(tenantOwner())
                )
                .andExpect(status().isOk())
                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL,
                        containsString("no-store")
                ))
                .andExpect(jsonPath("$").isArray());

        verify(accessQuery).findTenantPermissions(
                any(),
                eq(TENANT_ID)
        );
    }

    @Test
    void shouldReturnPlatformRolePermissions()
            throws Exception {

        when(assignmentQuery.findPlatformRolePermissions(
                any(),
                eq(ROLE_ID)
        )).thenReturn(
                new RolePermissions(
                        null,
                        ROLE_ID,
                        List.of()
                )
        );

        mockMvc.perform(
                        get(BASE + "/platform/roles/"
                                + ROLE_ID + "/permissions")
                                .with(platformOwner())
                )
                .andExpect(status().isOk())
                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL,
                        containsString("no-store")
                ))
                .andExpect(jsonPath("$.roleId")
                        .value(ROLE_ID.toString()))
                .andExpect(jsonPath("$.permissions").isArray());

        verify(assignmentQuery)
                .findPlatformRolePermissions(
                        any(),
                        eq(ROLE_ID)
                );
    }

    @Test
    void shouldReturnTenantRolePermissions()
            throws Exception {

        when(assignmentQuery.findTenantRolePermissions(
                any(),
                eq(TENANT_ID),
                eq(ROLE_ID)
        )).thenReturn(
                new RolePermissions(
                        TENANT_ID,
                        ROLE_ID,
                        List.of()
                )
        );

        mockMvc.perform(
                        get(TENANT_BASE + "/roles/"
                                + ROLE_ID + "/permissions")
                                .with(tenantOwner())
                )
                .andExpect(status().isOk())
                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL,
                        containsString("no-store")
                ))
                .andExpect(jsonPath("$.tenantId")
                        .value(TENANT_ID.toString()))
                .andExpect(jsonPath("$.roleId")
                        .value(ROLE_ID.toString()))
                .andExpect(jsonPath("$.permissions").isArray());

        verify(assignmentQuery)
                .findTenantRolePermissions(
                        any(),
                        eq(TENANT_ID),
                        eq(ROLE_ID)
                );
    }

    @Test
    void shouldReturnTenantUserRoles()
            throws Exception {

        when(assignmentQuery.findTenantUserRoles(
                any(),
                eq(TENANT_ID),
                eq(USER_ID)
        )).thenReturn(
                new UserRoles(
                        TENANT_ID,
                        USER_ID,
                        List.of()
                )
        );

        mockMvc.perform(
                        get(TENANT_BASE + "/users/"
                                + USER_ID + "/roles")
                                .with(tenantOwner())
                )
                .andExpect(status().isOk())
                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL,
                        containsString("no-store")
                ))
                .andExpect(jsonPath("$.tenantId")
                        .value(TENANT_ID.toString()))
                .andExpect(jsonPath("$.userId")
                        .value(USER_ID.toString()))
                .andExpect(jsonPath("$.roles").isArray());

        verify(assignmentQuery).findTenantUserRoles(
                any(),
                eq(TENANT_ID),
                eq(USER_ID)
        );
    }

    @Test
    void shouldReturnTenantUserPermissions()
            throws Exception {

        when(assignmentQuery.findTenantUserPermissions(
                any(),
                eq(TENANT_ID),
                eq(USER_ID)
        )).thenReturn(
                new UserPermissions(
                        TENANT_ID,
                        USER_ID,
                        List.of(),
                        List.of()
                )
        );

        mockMvc.perform(
                        get(TENANT_BASE + "/users/"
                                + USER_ID + "/permissions")
                                .with(tenantOwner())
                )
                .andExpect(status().isOk())
                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL,
                        containsString("no-store")
                ))
                .andExpect(jsonPath("$.tenantId")
                        .value(TENANT_ID.toString()))
                .andExpect(jsonPath("$.userId")
                        .value(USER_ID.toString()))
                .andExpect(jsonPath("$.assignedPermissions")
                        .isArray())
                .andExpect(jsonPath("$.overrides").isArray());

        verify(assignmentQuery)
                .findTenantUserPermissions(
                        any(),
                        eq(TENANT_ID),
                        eq(USER_ID)
                );
    }

    @Test
    void shouldReturnForbiddenWhenCrossTenantQueryIsDenied()
            throws Exception {

        when(accessQuery.findTenantUsers(
                any(),
                eq(OTHER_TENANT_ID),
                eq(0),
                eq(20)
        )).thenThrow(
                new AccessDeniedException("Acesso negado")
        );

        mockMvc.perform(
                        get(BASE + "/tenants/"
                                + OTHER_TENANT_ID + "/users")
                                .with(tenantOwner())
                )
                .andExpect(status().isForbidden())
                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL,
                        containsString("no-store")
                ));

        verify(accessQuery).findTenantUsers(
                any(),
                eq(OTHER_TENANT_ID),
                eq(0),
                eq(20)
        );
    }

    @Test
    void shouldReturnForbiddenWhenPlatformQueryIsDenied()
            throws Exception {

        when(accessQuery.findPlatformRoles(any()))
                .thenThrow(
                        new AccessDeniedException("Acesso negado")
                );

        mockMvc.perform(
                        get(BASE + "/platform/roles")
                                .with(platformOwner())
                )
                .andExpect(status().isForbidden())
                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL,
                        containsString("no-store")
                ));
    }

    @Test
    void shouldReturnForbiddenWhenAssignmentQueryIsDenied()
            throws Exception {

        when(assignmentQuery.findTenantUserRoles(
                any(),
                eq(TENANT_ID),
                eq(USER_ID)
        )).thenThrow(
                new AccessDeniedException("Acesso negado")
        );

        mockMvc.perform(
                        get(TENANT_BASE + "/users/"
                                + USER_ID + "/roles")
                                .with(tenantOwner())
                )
                .andExpect(status().isForbidden())
                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL,
                        containsString("no-store")
                ));
    }

    @Test
    void shouldReturnNotFoundForUnavailableRole()
            throws Exception {

        when(assignmentQuery.findTenantRolePermissions(
                any(),
                eq(TENANT_ID),
                eq(ROLE_ID)
        )).thenThrow(
                new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Papel não encontrado."
                )
        );

        mockMvc.perform(
                        get(TENANT_BASE + "/roles/"
                                + ROLE_ID + "/permissions")
                                .with(tenantOwner())
                )
                .andExpect(status().isNotFound())
                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL,
                        containsString("no-store")
                ));
    }

    @Test
    void shouldReturnNotFoundForUnavailableUser()
            throws Exception {

        when(assignmentQuery.findTenantUserPermissions(
                any(),
                eq(TENANT_ID),
                eq(USER_ID)
        )).thenThrow(
                new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Usuário não encontrado."
                )
        );

        mockMvc.perform(
                        get(TENANT_BASE + "/users/"
                                + USER_ID + "/permissions")
                                .with(tenantOwner())
                )
                .andExpect(status().isNotFound())
                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL,
                        containsString("no-store")
                ));
    }

    @Test
    void shouldRejectMalformedTenantId()
            throws Exception {

        mockMvc.perform(
                        get(BASE + "/tenants/invalid/users")
                                .with(tenantOwner())
                )
                .andExpect(status().isBadRequest());

        verifyNoQueries();
    }

    @Test
    void shouldRejectMalformedRoleId()
            throws Exception {

        mockMvc.perform(
                        get(TENANT_BASE
                                + "/roles/invalid/permissions")
                                .with(tenantOwner())
                )
                .andExpect(status().isBadRequest());

        verifyNoQueries();
    }

    @Test
    void shouldRejectMalformedUserId()
            throws Exception {

        mockMvc.perform(
                        get(TENANT_BASE
                                + "/users/invalid/roles")
                                .with(tenantOwner())
                )
                .andExpect(status().isBadRequest());

        verifyNoQueries();
    }

    @Test
    void shouldRejectNonNumericPage()
            throws Exception {

        mockMvc.perform(
                        get(TENANT_BASE + "/users")
                                .param("page", "invalid")
                                .with(tenantOwner())
                )
                .andExpect(status().isBadRequest());

        verifyNoQueries();
    }

    @Test
    void shouldRejectNonNumericPageSize()
            throws Exception {

        mockMvc.perform(
                        get(TENANT_BASE + "/users")
                                .param("size", "invalid")
                                .with(tenantOwner())
                )
                .andExpect(status().isBadRequest());

        verifyNoQueries();
    }

    @Test
    void shouldReturnBadRequestForNegativePage()
            throws Exception {

        when(accessQuery.findTenantUsers(
                any(),
                eq(TENANT_ID),
                eq(-1),
                eq(20)
        )).thenThrow(
                new IllegalArgumentException("Página inválida")
        );

        mockMvc.perform(
                        get(TENANT_BASE + "/users")
                                .param("page", "-1")
                                .with(tenantOwner())
                )
                .andExpect(status().isBadRequest());
    }

    @Test
    void shouldReturnBadRequestForExcessivePageSize()
            throws Exception {

        when(accessQuery.findTenantUsers(
                any(),
                eq(TENANT_ID),
                eq(0),
                eq(101)
        )).thenThrow(
                new IllegalArgumentException("Tamanho inválido")
        );

        mockMvc.perform(
                        get(TENANT_BASE + "/users")
                                .param("size", "101")
                                .with(tenantOwner())
                )
                .andExpect(status().isBadRequest());
    }
}
