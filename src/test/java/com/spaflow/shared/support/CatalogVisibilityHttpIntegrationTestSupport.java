package com.spaflow.shared.support;

import com.spaflow.booking.support.PublicBookingIntegrationTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.UUID;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

public abstract class CatalogVisibilityHttpIntegrationTestSupport extends PublicBookingIntegrationTestSupport {

    protected Fixture tenantA;
    protected Fixture tenantB;

    protected UUID managerA;
    protected UUID managerB;
    protected UUID readerA;

    @BeforeEach
    void initializeCatalogSecurity() {

        tenantA = createFixture();
        tenantB = createFixture();

        managerA = createUser(tenantA.tenantId());
        managerB = createUser(tenantB.tenantId());
        readerA = createUser(tenantA.tenantId());

        grantCatalogRead(managerA, tenantA.tenantId());
        grantCatalogRead(managerB, tenantB.tenantId());
        grantCatalogRead(readerA, tenantA.tenantId());

        grantCatalogManage(managerA, tenantA.tenantId());
        grantCatalogManage(managerB, tenantB.tenantId());
    }

    protected UUID createUser(UUID tenantId) {

        UUID userId = UUID.randomUUID();

        jdbc.update("""
                        INSERT INTO users (
                            id,
                            email,
                            password_hash,
                            full_name,
                            status
                        )
                        VALUES (?, ?, ?, ?, 'ACTIVE')
                        """,
                userId,
                userId + "@example.test",
                "test-only",
                "Catalog Integration User"
        );

        jdbc.update("""
                        INSERT INTO tenant_memberships (
                            tenant_id,
                            user_id,
                            role,
                            status
                        )
                        VALUES (?, ?, 'TENANT_STAFF', 'ACTIVE')
                        """,
                tenantId,
                userId
        );

        return userId;
    }

    protected void grantPermission(
            UUID userId,
            UUID tenantId,
            String permission
    ) {

        jdbc.update("""
                        INSERT INTO access_user_overrides (
                            user_id,
                            tenant_id,
                            permission_code,
                            effect
                        )
                        VALUES (?, ?, ?, 'ALLOW')
                        """,
                userId,
                tenantId,
                permission
        );
    }

    private void grantCatalogRead(
            UUID userId,
            UUID tenantId
    ) {

        grantPermission(
                userId,
                tenantId,
                "tenant.professionals.read"
        );

        grantPermission(
                userId,
                tenantId,
                "tenant.services.read"
        );
    }

    private void grantCatalogManage(
            UUID userId,
            UUID tenantId
    ) {

        grantPermission(
                userId,
                tenantId,
                "tenant.professionals.manage"
        );

        grantPermission(
                userId,
                tenantId,
                "tenant.services.manage"
        );
    }

    protected RequestPostProcessor identity(
            UUID userId,
            UUID tenantId
    ) {

        return jwt().jwt(token -> token
                .subject(userId.toString())
                .claim(
                        "tenant_id",
                        tenantId.toString()
                )
                .claim("role", "TENANT_STAFF")
        );
    }

    protected RequestPostProcessor managerIdentity() {

        return identity(
                managerA,
                tenantA.tenantId()
        );
    }

    protected RequestPostProcessor readerIdentity() {

        return identity(
                readerA,
                tenantA.tenantId()
        );
    }

    protected boolean professionalVisible(
            Fixture fixture
    ) {

        return Boolean.TRUE.equals(
                jdbc.queryForObject("""
                                SELECT public_visible
                                FROM professionals
                                WHERE tenant_id = ?
                                  AND id = ?
                                """,
                        Boolean.class,
                        fixture.tenantId(),
                        fixture.professionalId()
                )
        );
    }

    protected boolean serviceVisible(
            Fixture fixture
    ) {

        return Boolean.TRUE.equals(
                jdbc.queryForObject("""
                                SELECT public_visible
                                FROM spa_services
                                WHERE tenant_id = ?
                                  AND id = ?
                                """,
                        Boolean.class,
                        fixture.tenantId(),
                        fixture.serviceId()
                )
        );
    }
}
