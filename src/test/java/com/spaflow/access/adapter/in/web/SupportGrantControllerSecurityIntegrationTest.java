package com.spaflow.access.adapter.in.web;

import com.spaflow.access.domain.model.SupportGrant;
import com.spaflow.access.support.SupportGrantIntegrationTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@AutoConfigureMockMvc
class SupportGrantControllerSecurityIntegrationTest
        extends SupportGrantIntegrationTestSupport {

    private static final String BASE =
            "/api/v1/access/platform/support-grants";

    private static final String PERMISSIONS_URL =
            BASE + "/permissions";

    @Autowired
    private MockMvc mockMvc;

    // ========================================================
    // 1. AUTENTICACAO
    // ========================================================

    @Test
    void shouldRejectAnonymousList()
            throws Exception {

        mockMvc.perform(get(BASE))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void shouldRejectAnonymousCreation()
            throws Exception {

        mockMvc.perform(
                        post(BASE)
                                .with(csrf())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(validRequest())
                )
                .andExpect(status().isUnauthorized());

        assertNoGrantCreated();
    }

    @Test
    void shouldRejectAnonymousRevocation()
            throws Exception {

        SupportGrant grant = createGrant(
                beneficiaryId,
                tenantA
        );

        mockMvc.perform(
                        patch(revokeUrl(grant.id()))
                                .with(csrf())
                )
                .andExpect(status().isUnauthorized());

        assertEquals(
                1L,
                countActiveGrants(
                        beneficiaryId,
                        tenantA
                )
        );
    }

    // ========================================================
    // 2. OPERACOES DO PLATFORM_OWNER
    // ========================================================

    @Test
    void shouldAllowPlatformOwnerToCreateGrant()
            throws Exception {

        mockMvc.perform(
                        post(BASE)
                                .with(owner())
                                .with(csrf())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(validRequest())
                )
                .andExpect(status().isCreated())
                .andExpect(header().string(
                        "Cache-Control",
                        "no-store"
                ))
                .andExpect(jsonPath("$.id").isNotEmpty())
                .andExpect(jsonPath("$.userId").value(
                        beneficiaryId.toString()
                ))
                .andExpect(jsonPath("$.tenantId").value(
                        tenantA.toString()
                ))
                .andExpect(jsonPath("$.grantedBy").value(
                        ownerId.toString()
                ))
                .andExpect(jsonPath("$.status").value(
                        "ACTIVE"
                ))
                .andExpect(jsonPath(
                        "$.permissionCodes",
                        hasSize(1)
                ))
                .andExpect(jsonPath(
                        "$.permissionCodes[0]"
                ).value(BOOKING_READ));

        assertEquals(
                1L,
                countActiveGrants(
                        beneficiaryId,
                        tenantA
                )
        );

        assertEquals(
                1L,
                countAudit(
                        beneficiaryId,
                        tenantA,
                        SUPPORT_GRANT_CREATED
                )
        );
    }

    @Test
    void shouldAllowPlatformOwnerToReadGrant()
            throws Exception {

        SupportGrant grant = createGrant(
                beneficiaryId,
                tenantA
        );

        mockMvc.perform(
                        get(BASE + "/" + grant.id())
                                .with(owner())
                )
                .andExpect(status().isOk())
                .andExpect(header().string(
                        "Cache-Control",
                        "no-store"
                ))
                .andExpect(jsonPath("$.id").value(
                        grant.id().toString()
                ))
                .andExpect(jsonPath("$.status").value(
                        "ACTIVE"
                ))
                .andExpect(jsonPath("$.recordNumber").value(jdbc.queryForObject(
                        "SELECT record_number::text FROM access_support_grants WHERE id = ? AND tenant_id = ?",
                        String.class, grant.id(), tenantA)))
                .andExpect(jsonPath("$.userIdentity.recordNumber").value(jdbc.queryForObject(
                        "SELECT record_number::text FROM users WHERE id = ?", String.class, beneficiaryId)))
                .andExpect(jsonPath("$.userIdentity.name").value(jdbc.queryForObject(
                        "SELECT full_name FROM users WHERE id = ?", String.class, beneficiaryId)))
                .andExpect(jsonPath("$.tenantIdentity.recordNumber").value(jdbc.queryForObject(
                        "SELECT record_number::text FROM tenants WHERE id = ?", String.class, tenantA)))
                .andExpect(jsonPath("$.tenantIdentity.name").value(jdbc.queryForObject(
                        "SELECT name FROM tenants WHERE id = ?", String.class, tenantA)))
                .andExpect(jsonPath("$.grantedByIdentity.recordNumber").value(jdbc.queryForObject(
                        "SELECT record_number::text FROM users WHERE id = ?", String.class, ownerId)))
                .andExpect(jsonPath("$.grantedByIdentity.name").value(jdbc.queryForObject(
                        "SELECT full_name FROM users WHERE id = ?", String.class, ownerId)))
                .andExpect(jsonPath(
                        "$.permissionCodes[0]"
                ).value(BOOKING_READ));
    }

    @Test
    void shouldAllowFilteredList()
            throws Exception {

        SupportGrant grant = createGrant(
                beneficiaryId,
                tenantA
        );

        createGrant(
                beneficiaryId,
                tenantB,
                List.of(SERVICE_READ)
        );

        mockMvc.perform(
                        get(BASE)
                                .with(owner())
                                .param(
                                        "userId",
                                        beneficiaryId.toString()
                                )
                                .param(
                                        "tenantId",
                                        tenantA.toString()
                                )
                                .param("status", "ACTIVE")
                                .param("page", "0")
                                .param("size", "20")
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath(
                        "$.totalElements"
                ).value(1))
                .andExpect(jsonPath(
                        "$.content.length()"
                ).value(1))
                .andExpect(jsonPath(
                        "$.content[0].id"
                ).value(grant.id().toString()))
                .andExpect(jsonPath(
                        "$.content[0].permissionCodes",
                        hasSize(1)
                ))
                .andExpect(jsonPath(
                        "$.content[0].permissionCodes[0]"
                ).value(BOOKING_READ));
    }

    @Test
    void shouldAllowPlatformOwnerToRevokeGrant()
            throws Exception {

        SupportGrant grant = createGrant(
                beneficiaryId,
                tenantA
        );

        mockMvc.perform(
                        patch(revokeUrl(grant.id()))
                                .with(owner())
                                .with(csrf())
                )
                .andExpect(status().isNoContent())
                .andExpect(header().string(
                        "Cache-Control",
                        "no-store"
                ))
                .andExpect(content().string(""));

        assertEquals(
                0L,
                countActiveGrants(
                        beneficiaryId,
                        tenantA
                )
        );

        assertEquals(
                1L,
                countAudit(
                        beneficiaryId,
                        tenantA,
                        SUPPORT_GRANT_REVOKED
                )
        );

        assertEquals(
                DEFAULT_PERMISSIONS,
                findGrantPermissions(grant.id())
        );
    }

    // ========================================================
    // 3. PROTECAO ADMINISTRATIVA
    // ========================================================

    @Test
    void shouldRejectPlatformAdminList()
            throws Exception {

        mockMvc.perform(
                        get(BASE)
                                .with(platformAdmin())
                )
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldRejectPlatformAdminCreation()
            throws Exception {

        mockMvc.perform(
                        post(BASE)
                                .with(platformAdmin())
                                .with(csrf())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(validRequest())
                )
                .andExpect(status().isForbidden());

        assertNoGrantCreated();
    }

    @Test
    void shouldRejectPlatformAdminRevocation()
            throws Exception {

        SupportGrant grant = createGrant(
                beneficiaryId,
                tenantA
        );

        mockMvc.perform(
                        patch(revokeUrl(grant.id()))
                                .with(platformAdmin())
                                .with(csrf())
                )
                .andExpect(status().isForbidden());

        assertEquals(
                1L,
                countActiveGrants(
                        beneficiaryId,
                        tenantA
                )
        );
    }

    @Test
    void shouldRejectForgedOwnerRole()
            throws Exception {

        mockMvc.perform(
                        get(BASE)
                                .with(forgedOwner())
                )
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldRejectTenantContext()
            throws Exception {

        mockMvc.perform(
                        get(BASE)
                                .with(tenantOwner())
                )
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldRejectCustomerContext()
            throws Exception {

        mockMvc.perform(
                        get(BASE)
                                .with(customer())
                )
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldRejectSuspendedPlatformOwner()
            throws Exception {

        suspendPlatformOwner();

        mockMvc.perform(
                        get(BASE)
                                .with(owner())
                )
                .andExpect(status().isForbidden());
    }

    // ========================================================
    // 4. VALIDACAO E CONFLITOS
    // ========================================================

    @Test
    void shouldRejectDuplicateGrant()
            throws Exception {

        createGrant(
                beneficiaryId,
                tenantA
        );

        mockMvc.perform(
                        post(BASE)
                                .with(owner())
                                .with(csrf())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(validRequest())
                )
                .andExpect(status().isConflict());

        assertEquals(
                1L,
                countGrants(
                        beneficiaryId,
                        tenantA
                )
        );
    }

    @Test
    void shouldReturnNotFoundForUnknownGrant()
            throws Exception {

        mockMvc.perform(
                        get(BASE + "/" + UUID.randomUUID())
                                .with(owner())
                )
                .andExpect(status().isNotFound());
    }

    @Test
    void shouldRejectInvalidPagination()
            throws Exception {

        mockMvc.perform(
                        get(BASE)
                                .with(owner())
                                .param("page", "-1")
                                .param("size", "20")
                )
                .andExpect(status().isBadRequest());
    }

    @Test
    void shouldRejectInvalidRequestBody()
            throws Exception {

        assertBadRequest("{}");
    }

    @Test
    void shouldRejectExpiredGrantRevocation()
            throws Exception {

        SupportGrant grant = createGrant(
                beneficiaryId,
                tenantA
        );

        expireGrant(grant.id());

        mockMvc.perform(
                        patch(revokeUrl(grant.id()))
                                .with(owner())
                                .with(csrf())
                )
                .andExpect(status().isConflict());

        assertEquals(
                0L,
                countAudit(
                        beneficiaryId,
                        tenantA,
                        SUPPORT_GRANT_REVOKED
                )
        );
    }

    @Test
    void shouldMakeRepeatedRevocationIdempotent()
            throws Exception {

        SupportGrant grant = createGrant(
                beneficiaryId,
                tenantA
        );

        for (int index = 0; index < 2; index++) {

            mockMvc.perform(
                            patch(revokeUrl(grant.id()))
                                    .with(owner())
                                    .with(csrf())
                    )
                    .andExpect(status().isNoContent());
        }

        assertEquals(
                1L,
                countAudit(
                        beneficiaryId,
                        tenantA,
                        SUPPORT_GRANT_REVOKED
                )
        );
    }

    // ========================================================
    // 5. CATALOGO DE PERMISSOES
    // ========================================================

    @Test
    void shouldAllowOwnerToReadPermissionCatalog()
            throws Exception {

        mockMvc.perform(
                        get(PERMISSIONS_URL)
                                .with(owner())
                )
                .andExpect(status().isOk())
                .andExpect(header().string(
                        "Cache-Control",
                        "no-store"
                ))
                .andExpect(jsonPath("$", hasSize(5)))
                .andExpect(jsonPath(
                        "$[*].code",
                        hasItems(
                                AVAILABILITY_READ,
                                BOOKING_READ,
                                PROFESSIONAL_READ,
                                SERVICE_READ,
                                SETTINGS_READ
                        )
                ))
                .andExpect(jsonPath(
                        "$[0].description"
                ).isNotEmpty());
    }

    @Test
    void shouldReturnCatalogInDeterministicOrder()
            throws Exception {

        mockMvc.perform(
                        get(PERMISSIONS_URL)
                                .with(owner())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath(
                        "$[0].code"
                ).value(AVAILABILITY_READ))
                .andExpect(jsonPath(
                        "$[1].code"
                ).value(BOOKING_READ))
                .andExpect(jsonPath(
                        "$[2].code"
                ).value(PROFESSIONAL_READ))
                .andExpect(jsonPath(
                        "$[3].code"
                ).value(SERVICE_READ))
                .andExpect(jsonPath(
                        "$[4].code"
                ).value(SETTINGS_READ));
    }

    @Test
    void shouldRejectAnonymousCatalogAccess()
            throws Exception {

        mockMvc.perform(
                        get(PERMISSIONS_URL)
                )
                .andExpect(status().isUnauthorized());
    }

    @Test
    void shouldRejectPlatformAdminCatalogAccess()
            throws Exception {

        mockMvc.perform(
                        get(PERMISSIONS_URL)
                                .with(platformAdmin())
                )
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldRejectForgedOwnerCatalogAccess()
            throws Exception {

        mockMvc.perform(
                        get(PERMISSIONS_URL)
                                .with(forgedOwner())
                )
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldRejectTenantCatalogAccess()
            throws Exception {

        mockMvc.perform(
                        get(PERMISSIONS_URL)
                                .with(tenantOwner())
                )
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldRejectCustomerCatalogAccess()
            throws Exception {

        mockMvc.perform(
                        get(PERMISSIONS_URL)
                                .with(customer())
                )
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldRejectSuspendedOwnerCatalogAccess()
            throws Exception {

        suspendPlatformOwner();

        mockMvc.perform(
                        get(PERMISSIONS_URL)
                                .with(owner())
                )
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldExcludeDisabledPermissionFromCatalog()
            throws Exception {

        try {

            setCatalogEnabled(
                    BOOKING_READ,
                    false
            );

            mockMvc.perform(
                            get(PERMISSIONS_URL)
                                    .with(owner())
                    )
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$", hasSize(4)))
                    .andExpect(jsonPath(
                            "$[?(@.code == 'tenant.bookings.read')]"
                    ).isEmpty());

        } finally {

            setCatalogEnabled(
                    BOOKING_READ,
                    true
            );
        }
    }

    // ========================================================
    // 6. VALIDACAO DO CONTRATO DE PERMISSOES
    // ========================================================

    @Test
    void shouldRejectMissingPermissionCodes()
            throws Exception {

        assertBadRequest(
                requestWithoutPermissions()
        );
    }

    @Test
    void shouldRejectNullPermissionCodes()
            throws Exception {

        assertBadRequest(
                requestWithPermissions("null")
        );
    }

    @Test
    void shouldRejectEmptyPermissionCodes()
            throws Exception {

        assertBadRequest(
                requestWithPermissions("[]")
        );
    }

    @Test
    void shouldRejectNullPermissionElement()
            throws Exception {

        assertBadRequest(
                requestWithPermissions(
                        """
                                ["tenant.bookings.read", null]
                                """
                )
        );
    }

    @Test
    void shouldRejectBlankPermissionElement()
            throws Exception {

        assertBadRequest(
                requestWithPermissions(
                        """
                                ["   "]
                                """
                )
        );
    }

    @Test
    void shouldRejectDuplicatePermissionCodes()
            throws Exception {

        assertBadRequest(
                requestWithPermissions(
                        """
                                [
                                    "tenant.bookings.read",
                                    "tenant.bookings.read"
                                ]
                                """
                )
        );
    }

    @Test
    void shouldRejectPlatformPermissionCode()
            throws Exception {

        assertBadRequest(
                requestWithPermissions(
                        """
                                ["platform.support.grant"]
                                """
                )
        );
    }

    @Test
    void shouldRejectUnknownPermissionCode()
            throws Exception {

        assertBadRequest(
                requestWithPermissions(
                        """
                                ["tenant.unknown.permission"]
                                """
                )
        );
    }

    @Test
    void shouldRejectFinancialPermissionCode()
            throws Exception {

        assertBadRequest(
                requestWithPermissions(
                        """
                                ["tenant.finance.read"]
                                """
                )
        );
    }

    @Test
    void shouldRejectPermissionCodeWithTrailingWhitespace()
            throws Exception {

        assertBadRequest(
                requestWithPermissions(
                        """
                                ["tenant.bookings.read "]
                                """
                )
        );
    }

    @Test
    void shouldRejectOversizedPermissionCode()
            throws Exception {

        String code =
                "tenant." + "a".repeat(144);

        assertBadRequest(
                requestWithPermissions(
                        "[\"" + code + "\"]"
                )
        );
    }

    @Test
    void shouldRejectMoreThanFiftyPermissions()
            throws Exception {

        String permissions = IntStream.range(0, 51)
                .mapToObj(
                        index ->
                                "\"tenant.test." + index + "\""
                )
                .collect(
                        Collectors.joining(
                                ",",
                                "[",
                                "]"
                        )
                );

        assertBadRequest(
                requestWithPermissions(permissions)
        );
    }

    @Test
    void shouldRejectDisabledPermission()
            throws Exception {

        try {

            setCatalogEnabled(
                    BOOKING_READ,
                    false
            );

            assertBadRequest(validRequest());

        } finally {

            setCatalogEnabled(
                    BOOKING_READ,
                    true
            );
        }
    }

    @Test
    void shouldRejectEntireRequestWhenOnePermissionIsInvalid()
            throws Exception {

        assertBadRequest(
                requestWithPermissions(
                        """
                                [
                                    "tenant.bookings.read",
                                    "tenant.finance.read"
                                ]
                                """
                )
        );
    }

    // ========================================================
    // 7. RESPOSTAS E ISOLAMENTO
    // ========================================================

    @Test
    void shouldCreateGrantWithMultiplePermissions()
            throws Exception {

        mockMvc.perform(
                        post(BASE)
                                .with(owner())
                                .with(csrf())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(
                                        requestWithPermissions(
                                                """
                                                        [
                                                            "tenant.services.read",
                                                            "tenant.bookings.read"
                                                        ]
                                                        """
                                        )
                                )
                )
                .andExpect(status().isCreated())
                .andExpect(jsonPath(
                        "$.permissionCodes",
                        hasSize(2)
                ))
                .andExpect(jsonPath(
                        "$.permissionCodes[0]"
                ).value(BOOKING_READ))
                .andExpect(jsonPath(
                        "$.permissionCodes[1]"
                ).value(SERVICE_READ));

        assertEquals(
                1L,
                countGrants(
                        beneficiaryId,
                        tenantA
                )
        );

        assertEquals(
                1L,
                countAudit(
                        beneficiaryId,
                        tenantA,
                        SUPPORT_GRANT_CREATED
                )
        );

        assertTrue(
                authorization.can(
                        beneficiaryAuthentication(),
                        BOOKING_READ,
                        tenantA
                )
        );

        assertTrue(
                authorization.can(
                        beneficiaryAuthentication(),
                        SERVICE_READ,
                        tenantA
                )
        );
    }

    @Test
    void shouldPreservePermissionCodesInRevokedGrantResponse()
            throws Exception {

        SupportGrant grant = createGrant(
                beneficiaryId,
                tenantA,
                List.of(
                        BOOKING_READ,
                        SERVICE_READ
                )
        );

        supportGrants.revoke(
                ownerAuthentication(),
                grant.id()
        );

        mockMvc.perform(
                        get(BASE + "/" + grant.id())
                                .with(owner())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath(
                        "$.status"
                ).value("REVOKED"))
                .andExpect(jsonPath(
                        "$.permissionCodes",
                        hasSize(2)
                ))
                .andExpect(jsonPath(
                        "$.permissionCodes",
                        hasItems(
                                BOOKING_READ,
                                SERVICE_READ
                        )
                ));
    }

    @Test
    void shouldPreservePermissionCodesInExpiredGrantResponse()
            throws Exception {

        SupportGrant grant = createGrant(
                beneficiaryId,
                tenantA
        );

        expireGrant(grant.id());

        mockMvc.perform(
                        get(BASE + "/" + grant.id())
                                .with(owner())
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath(
                        "$.status"
                ).value("EXPIRED"))
                .andExpect(jsonPath(
                        "$.permissionCodes[0]"
                ).value(BOOKING_READ));
    }

    @Test
    void shouldNotAllowBeneficiaryToReadAdministrativeGrant()
            throws Exception {

        SupportGrant grant = createGrant(
                beneficiaryId,
                tenantA
        );

        mockMvc.perform(
                        get(BASE + "/" + grant.id())
                                .with(platformAdmin())
                )
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldNotAllowBeneficiaryToReadCatalogUsingActiveGrant()
            throws Exception {

        createGrant(
                beneficiaryId,
                tenantA
        );

        mockMvc.perform(
                        get(PERMISSIONS_URL)
                                .with(platformAdmin())
                )
                .andExpect(status().isForbidden());
    }

    // ========================================================
    // 8. HELPERS DE AUTENTICACAO
    // ========================================================

    private RequestPostProcessor owner() {

        return jwt().jwt(token -> token
                .subject(ownerId.toString())
                .claim("context", "PLATFORM")
                .claim("role", "PLATFORM_OWNER")
        );
    }

    private RequestPostProcessor platformAdmin() {

        return jwt().jwt(token -> token
                .subject(beneficiaryId.toString())
                .claim("context", "PLATFORM")
                .claim("role", "PLATFORM_ADMIN")
        );
    }

    private RequestPostProcessor forgedOwner() {

        return jwt().jwt(token -> token
                .subject(beneficiaryId.toString())
                .claim("context", "PLATFORM")
                .claim("role", "PLATFORM_OWNER")
        );
    }

    private RequestPostProcessor tenantOwner() {

        return jwt().jwt(token -> token
                .subject(ownerId.toString())
                .claim("context", "TENANT")
                .claim("role", "TENANT_OWNER")
                .claim("tenant_id", tenantA.toString())
        );
    }

    private RequestPostProcessor customer() {

        return jwt().jwt(token -> token
                .subject(ownerId.toString())
                .claim("context", "CUSTOMER")
                .claim("role", "CUSTOMER")
        );
    }

    // ========================================================
    // 9. HELPERS DE REQUEST
    // ========================================================

    private String revokeUrl(UUID grantId) {

        return BASE + "/" + grantId + "/revoke";
    }

    private String validRequest() {

        return requestWithPermissions(
                """
                        ["tenant.bookings.read"]
                        """
        );
    }

    private String requestWithoutPermissions() {

        return """
                {
                    "userId": "%s",
                    "tenantId": "%s",
                    "reason": "Suporte operacional autorizado",
                    "expiresAt": "%s"
                }
                """.formatted(
                beneficiaryId,
                tenantA,
                Instant.now().plusSeconds(3600)
        );
    }

    private String requestWithPermissions(
            String permissionsJson
    ) {

        return """
                {
                    "userId": "%s",
                    "tenantId": "%s",
                    "reason": "Suporte operacional autorizado",
                    "expiresAt": "%s",
                    "permissionCodes": %s
                }
                """.formatted(
                beneficiaryId,
                tenantA,
                Instant.now().plusSeconds(3600),
                permissionsJson
        );
    }

    private void assertBadRequest(
            String request
    ) throws Exception {

        mockMvc.perform(
                        post(BASE)
                                .with(owner())
                                .with(csrf())
                                .contentType(
                                        MediaType.APPLICATION_JSON
                                )
                                .content(request)
                )
                .andExpect(status().isBadRequest());

        assertNoGrantCreated();
    }

    private void assertNoGrantCreated() {

        assertEquals(
                0L,
                countGrants(
                        beneficiaryId,
                        tenantA
                )
        );

        assertEquals(
                0L,
                countAudit(
                        beneficiaryId,
                        tenantA,
                        SUPPORT_GRANT_CREATED
                )
        );
    }

    private void suspendPlatformOwner() {

        assertEquals(
                1,
                jdbc.update(
                        """
                                UPDATE platform_access_memberships
                                SET status = 'SUSPENDED'
                                WHERE user_id = ?
                                """,
                        ownerId
                )
        );
    }

    private void setCatalogEnabled(
            String permissionCode,
            boolean enabled
    ) {

        assertEquals(
                1,
                jdbc.update(
                        """
                                UPDATE access_support_allowed_permissions
                                SET enabled = ?
                                WHERE permission_code = ?
                                """,
                        enabled,
                        permissionCode
                )
        );
    }
}
