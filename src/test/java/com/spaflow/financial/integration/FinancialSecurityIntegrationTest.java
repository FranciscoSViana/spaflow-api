package com.spaflow.financial.integration;

import com.spaflow.shared.support.CatalogVisibilityHttpIntegrationTestSupport;
import com.spaflow.tenant.application.port.out.TenantAccessProvisioningPort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class FinancialSecurityIntegrationTest
        extends CatalogVisibilityHttpIntegrationTestSupport {

    private static final String BASE =
            "/api/v1/financial";

    private static final String REVERSAL_PERMISSION =
            "tenant.finance.expense.reversal.execute";

    @Autowired
    private TenantAccessProvisioningPort provisioning;

    @BeforeEach
    void initializeFinancialPermissions() {

        grantPermission(
                managerA,
                tenantA.tenantId(),
                "tenant.finance.read"
        );

        grantPermission(
                managerA,
                tenantA.tenantId(),
                "tenant.finance.manage"
        );
    }

    @Test
    void authenticatedUserMustNotAccessUnknownFinancialRoute()
            throws Exception {

        mvc.perform(
                get(BASE + "/unknown-resource")
                        .with(managerIdentity())
        ).andExpect(status().isForbidden());
    }

    @Test
    void authenticatedUserMustNotDeleteExpense()
            throws Exception {

        mvc.perform(
                delete(BASE + "/expenses/" + UUID.randomUUID())
                        .with(managerIdentity())
        ).andExpect(status().isForbidden());
    }

    @Test
    void authenticatedUserMustNotDeleteCategory()
            throws Exception {

        mvc.perform(
                delete(
                        BASE + "/expense-categories/"
                                + UUID.randomUUID()
                ).with(managerIdentity())
        ).andExpect(status().isForbidden());
    }

    @Test
    void authenticatedUserMustNotUpdateExpenseDirectly()
            throws Exception {

        mvc.perform(
                put(BASE + "/expenses/" + UUID.randomUUID())
                        .with(managerIdentity())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}")
        ).andExpect(status().isForbidden());
    }

    @Test
    void authenticatedUserMustNotPostCashFlow()
            throws Exception {

        mvc.perform(
                post(BASE + "/cash-flow")
                        .with(managerIdentity())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}")
        ).andExpect(status().isForbidden());
    }

    @Test
    void authenticatedUserMustNotAccessUnknownReceivableAction()
            throws Exception {

        mvc.perform(
                post(
                        BASE + "/receivables/"
                                + UUID.randomUUID()
                                + "/unknown-action"
                ).with(managerIdentity())
        ).andExpect(status().isForbidden());
    }

    @Test
    void shouldRejectCashFlowReadWithoutPermission()
            throws Exception {

        mvc.perform(
                get(BASE + "/cash-flow")
                        .with(readerIdentity())
                        .param(
                                "from",
                                "2026-12-01T00:00:00Z"
                        )
                        .param(
                                "to",
                                "2027-01-01T00:00:00Z"
                        )
        ).andExpect(status().isForbidden());
    }

    @Test
    void shouldRegisterExpenseReversalPermission() {

        Integer count = jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                        FROM access_permissions
                        WHERE code = ?
                          AND scope = 'TENANT'
                        """,
                Integer.class,
                REVERSAL_PERMISSION
        );

        assertEquals(1, count);
    }

    @Test
    void defaultRolesMustNotReceiveExpenseReversalPermission() {

        provision(tenantA.tenantId());

        for (String role : new String[]{
                "TENANT_ADMIN",
                "TENANT_MANAGER",
                "TENANT_STAFF"
        }) {

            assertFalse(
                    hasRolePermission(
                            tenantA.tenantId(),
                            role,
                            REVERSAL_PERMISSION
                    ),
                    "Unexpected permission for " + role
            );
        }
    }

    @Test
    void repeatedProvisioningMustNotGrantReversalPermission() {

        provision(tenantA.tenantId());

        provision(tenantA.tenantId());

        assertFalse(
                hasRolePermission(
                        tenantA.tenantId(),
                        "TENANT_ADMIN",
                        REVERSAL_PERMISSION
                )
        );
    }

    @Test
    void adminMustKeepExistingFinancialRestrictions() {

        provision(tenantA.tenantId());

        for (String permission : new String[]{
                "tenant.finance.payment.execute",
                "tenant.finance.refund.execute",
                REVERSAL_PERMISSION
        }) {

            assertFalse(
                    hasRolePermission(
                            tenantA.tenantId(),
                            "TENANT_ADMIN",
                            permission
                    )
            );
        }

        for (String permission : new String[]{
                "tenant.finance.read",
                "tenant.finance.manage",
                "tenant.finance.expense.create",
                "tenant.finance.payment.approve",
                "tenant.finance.discount.manage"
        }) {

            assertTrue(
                    hasRolePermission(
                            tenantA.tenantId(),
                            "TENANT_ADMIN",
                            permission
                    ),
                    "Missing permission: " + permission
            );
        }
    }

    @Test
    void provisioningMustRemainIsolatedByTenant() {

        provision(tenantA.tenantId());

        provision(tenantB.tenantId());

        assertFalse(
                hasRolePermission(
                        tenantA.tenantId(),
                        "TENANT_ADMIN",
                        REVERSAL_PERMISSION
                )
        );

        assertFalse(
                hasRolePermission(
                        tenantB.tenantId(),
                        "TENANT_ADMIN",
                        REVERSAL_PERMISSION
                )
        );

        assertTrue(
                hasRolePermission(
                        tenantA.tenantId(),
                        "TENANT_ADMIN",
                        "tenant.finance.read"
                )
        );

        assertTrue(
                hasRolePermission(
                        tenantB.tenantId(),
                        "TENANT_ADMIN",
                        "tenant.finance.read"
                )
        );
    }

    private void provision(UUID tenantId) {

        transactions.executeWithoutResult(
                status -> provisioning.provision(tenantId)
        );
    }

    private boolean hasRolePermission(
            UUID tenantId,
            String role,
            String permission
    ) {

        return Boolean.TRUE.equals(
                jdbc.queryForObject(
                        """
                                SELECT EXISTS (
                                    SELECT 1
                                    FROM access_roles r
                                    JOIN access_role_permissions rp
                                      ON rp.role_id = r.id
                                    WHERE r.tenant_id = ?
                                      AND r.code = ?
                                      AND rp.permission_code = ?
                                )
                                """,
                        Boolean.class,
                        tenantId,
                        role,
                        permission
                )
        );
    }
}
