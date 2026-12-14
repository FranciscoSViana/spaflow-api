package com.spaflow.access.adapter.out.persistence;

import com.spaflow.access.domain.model.SupportGrant;
import com.spaflow.access.domain.model.SupportGrantPermission;
import com.spaflow.access.domain.model.SupportGrantStatus;
import com.spaflow.shared.support.TestJwtKeys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Testcontainers
@Transactional
@DirtiesContext(
        classMode = DirtiesContext.ClassMode.AFTER_CLASS
)
class JdbcSupportGrantRepositoryAdapterIntegrationTest {

    private static final String BOOKING_READ =
            "tenant.bookings.read";

    private static final String SERVICE_READ =
            "tenant.services.read";

    private static final String AVAILABILITY_READ =
            "tenant.availability.read";

    private static final List<String> DEFAULT_PERMISSIONS =
            List.of(BOOKING_READ);

    private static final List<String> ALLOWED_PERMISSIONS =
            List.of(
                    AVAILABILITY_READ,
                    BOOKING_READ,
                    "tenant.professionals.read",
                    SERVICE_READ,
                    "tenant.settings.read"
            );

    @Container
    static final PostgreSQLContainer<?> postgres =
            new PostgreSQLContainer<>("postgres:17")
                    .withDatabaseName("spaflow_support_test")
                    .withUsername("spaflow_test")
                    .withPassword("spaflow_test");

    @DynamicPropertySource
    static void configureDatabase(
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
    private JdbcSupportGrantRepositoryAdapter repository;

    @Autowired
    private JdbcTemplate jdbc;

    private UUID ownerId;

    private UUID beneficiaryId;

    private UUID otherUserId;

    private UUID tenantA;

    private UUID tenantB;

    private Instant now;

    @BeforeEach
    void setUp() {

        now = Instant.now()
                .truncatedTo(ChronoUnit.MICROS);

        ownerId = UUID.randomUUID();

        beneficiaryId = UUID.randomUUID();

        otherUserId = UUID.randomUUID();

        tenantA = UUID.randomUUID();

        tenantB = UUID.randomUUID();

        createUser(ownerId);
        createUser(beneficiaryId);
        createUser(otherUserId);

        createTenant(tenantA);
        createTenant(tenantB);
    }

    // ========================================================
    // 1. PERSISTENCIA
    // ========================================================

    @Test
    void shouldPersistAndFindGrant() {

        SupportGrant grant =
                createActiveGrant(beneficiaryId, tenantA);

        repository.insert(grant);

        SupportGrant persisted =
                repository.findById(grant.id())
                        .orElseThrow();

        assertEquals(grant, persisted);
    }

    @Test
    void shouldReturnEmptyForUnknownGrant() {

        assertTrue(
                repository.findById(UUID.randomUUID())
                        .isEmpty()
        );
    }

    @Test
    void shouldPreserveGrantMetadata() {

        SupportGrant grant =
                createActiveGrant(beneficiaryId, tenantA);

        repository.insert(grant);

        SupportGrant persisted =
                repository.findById(grant.id())
                        .orElseThrow();

        assertAll(
                () -> assertEquals(
                        beneficiaryId,
                        persisted.userId()
                ),
                () -> assertEquals(
                        tenantA,
                        persisted.tenantId()
                ),
                () -> assertEquals(
                        ownerId,
                        persisted.grantedBy()
                ),
                () -> assertEquals(
                        grant.reason(),
                        persisted.reason()
                ),
                () -> assertEquals(
                        grant.createdAt(),
                        persisted.createdAt()
                ),
                () -> assertEquals(
                        grant.expiresAt(),
                        persisted.expiresAt()
                ),
                () -> assertNull(persisted.revokedAt()),
                () -> assertEquals(
                        DEFAULT_PERMISSIONS,
                        persisted.permissionCodes()
                )
        );
    }

    // ========================================================
    // 2. CONCESSOES ATIVAS E EXPIRADAS
    // ========================================================

    @Test
    void shouldIdentifyActiveGrant() {

        repository.insert(
                createActiveGrant(beneficiaryId, tenantA)
        );

        assertTrue(
                repository.hasActiveGrant(
                        beneficiaryId,
                        tenantA,
                        now
                )
        );
    }

    @Test
    void shouldNotIdentifyExpiredGrantAsActive() {

        persistExpiredGrant(
                beneficiaryId,
                tenantA
        );

        assertFalse(
                repository.hasActiveGrant(
                        beneficiaryId,
                        tenantA,
                        now
                )
        );
    }

    @Test
    void shouldTreatExactExpirationAsInactive() {

        SupportGrant grant = persistGrantWithExpiration(
                beneficiaryId,
                tenantA,
                now
        );

        assertEquals(now, grant.expiresAt());

        assertFalse(
                repository.hasActiveGrant(
                        beneficiaryId,
                        tenantA,
                        now
                )
        );
    }

    @Test
    void shouldNotIdentifyRevokedGrantAsActive() {

        SupportGrant grant =
                createActiveGrant(beneficiaryId, tenantA);

        repository.insert(grant);

        assertTrue(
                repository.revoke(
                        grant.id(),
                        now.plusSeconds(1)
                )
        );

        assertFalse(
                repository.hasActiveGrant(
                        beneficiaryId,
                        tenantA,
                        now.plusSeconds(2)
                )
        );
    }

    // ========================================================
    // 3. ISOLAMENTO MULTI-TENANT
    // ========================================================

    @Test
    void shouldNotReuseGrantAcrossTenants() {

        repository.insert(
                createActiveGrant(beneficiaryId, tenantA)
        );

        assertTrue(
                repository.hasActiveGrant(
                        beneficiaryId,
                        tenantA,
                        now
                )
        );

        assertFalse(
                repository.hasActiveGrant(
                        beneficiaryId,
                        tenantB,
                        now
                )
        );
    }

    @Test
    void shouldNotReuseGrantAcrossUsers() {

        repository.insert(
                createActiveGrant(beneficiaryId, tenantA)
        );

        assertFalse(
                repository.hasActiveGrant(
                        otherUserId,
                        tenantA,
                        now
                )
        );
    }

    @Test
    void shouldFilterByTenant() {

        SupportGrant grantA =
                createActiveGrant(beneficiaryId, tenantA);

        SupportGrant grantB =
                createActiveGrant(beneficiaryId, tenantB);

        repository.insert(grantA);
        repository.insert(grantB);

        List<SupportGrant> result =
                repository.findAll(
                        beneficiaryId,
                        tenantA,
                        null,
                        now,
                        0,
                        20
                );

        assertEquals(1, result.size());

        assertEquals(
                grantA.id(),
                result.getFirst().id()
        );
    }

    @Test
    void shouldFilterByBeneficiary() {

        SupportGrant expected =
                createActiveGrant(beneficiaryId, tenantA);

        repository.insert(expected);

        repository.insert(
                createActiveGrant(otherUserId, tenantA)
        );

        List<SupportGrant> result =
                repository.findAll(
                        beneficiaryId,
                        tenantA,
                        null,
                        now,
                        0,
                        20
                );

        assertEquals(1, result.size());

        assertEquals(
                expected.id(),
                result.getFirst().id()
        );
    }

    // ========================================================
    // 4. FILTROS POR STATUS
    // ========================================================

    @Test
    void shouldFilterActiveGrants() {

        SupportGrant active =
                createActiveGrant(beneficiaryId, tenantA);

        repository.insert(active);

        persistExpiredGrant(
                beneficiaryId,
                tenantA
        );

        List<SupportGrant> result =
                repository.findAll(
                        beneficiaryId,
                        tenantA,
                        SupportGrantStatus.ACTIVE,
                        now,
                        0,
                        20
                );

        assertEquals(1, result.size());

        assertEquals(
                active.id(),
                result.getFirst().id()
        );
    }

    @Test
    void shouldFilterExpiredGrants() {

        SupportGrant expired = persistExpiredGrant(
                beneficiaryId,
                tenantA
        );

        repository.insert(
                createActiveGrant(beneficiaryId, tenantA)
        );

        List<SupportGrant> result =
                repository.findAll(
                        beneficiaryId,
                        tenantA,
                        SupportGrantStatus.EXPIRED,
                        now,
                        0,
                        20
                );

        assertEquals(1, result.size());

        assertEquals(
                expired.id(),
                result.getFirst().id()
        );
    }

    @Test
    void shouldFilterRevokedGrants() {

        SupportGrant revoked =
                createActiveGrant(beneficiaryId, tenantA);

        repository.insert(revoked);

        assertTrue(
                repository.revoke(
                        revoked.id(),
                        now.plusSeconds(1)
                )
        );

        List<SupportGrant> result =
                repository.findAll(
                        beneficiaryId,
                        tenantA,
                        SupportGrantStatus.REVOKED,
                        now.plusSeconds(2),
                        0,
                        20
                );

        assertEquals(1, result.size());

        assertEquals(
                revoked.id(),
                result.getFirst().id()
        );

        assertNotNull(
                result.getFirst().revokedAt()
        );
    }

    @Test
    void shouldMatchCountAndStatusFilter() {

        repository.insert(
                createActiveGrant(beneficiaryId, tenantA)
        );

        persistExpiredGrant(
                beneficiaryId,
                tenantA
        );

        long count = repository.count(
                beneficiaryId,
                tenantA,
                SupportGrantStatus.ACTIVE,
                now
        );

        assertEquals(1L, count);

        assertEquals(
                count,
                repository.findAll(
                        beneficiaryId,
                        tenantA,
                        SupportGrantStatus.ACTIVE,
                        now,
                        0,
                        20
                ).size()
        );
    }

    // ========================================================
    // 5. PAGINACAO
    // ========================================================

    @Test
    void shouldPaginateWithoutDuplicatingRecords() {

        for (int index = 0; index < 3; index++) {

            persistExpiredGrant(
                    beneficiaryId,
                    tenantA
            );
        }

        List<SupportGrant> firstPage =
                repository.findAll(
                        beneficiaryId,
                        tenantA,
                        null,
                        now,
                        0,
                        2
                );

        List<SupportGrant> secondPage =
                repository.findAll(
                        beneficiaryId,
                        tenantA,
                        null,
                        now,
                        1,
                        2
                );

        assertEquals(2, firstPage.size());

        assertEquals(1, secondPage.size());

        assertTrue(
                firstPage.stream().noneMatch(
                        grant -> grant.id().equals(
                                secondPage.getFirst().id()
                        )
                )
        );

        assertEquals(
                3L,
                repository.count(
                        beneficiaryId,
                        tenantA,
                        null,
                        now
                )
        );
    }

    @Test
    void shouldReturnEmptyPageBeyondLastResult() {

        repository.insert(
                createActiveGrant(beneficiaryId, tenantA)
        );

        assertTrue(
                repository.findAll(
                        beneficiaryId,
                        tenantA,
                        null,
                        now,
                        Integer.MAX_VALUE,
                        100
                ).isEmpty()
        );
    }

    @Test
    void shouldOrderByMostRecentCreation() {

        SupportGrant older = persistExpiredGrant(
                beneficiaryId,
                tenantA
        );

        SupportGrant newer =
                createActiveGrant(beneficiaryId, tenantA);

        repository.insert(newer);

        List<SupportGrant> result =
                repository.findAll(
                        beneficiaryId,
                        tenantA,
                        null,
                        now,
                        0,
                        20
                );

        assertEquals(2, result.size());

        assertEquals(
                newer.id(),
                result.get(0).id()
        );

        assertEquals(
                older.id(),
                result.get(1).id()
        );
    }

    // ========================================================
    // 6. REVOGACAO
    // ========================================================

    @Test
    void shouldPersistRevocationTimestamp() {

        SupportGrant grant =
                createActiveGrant(beneficiaryId, tenantA);

        repository.insert(grant);

        Instant revokedAt =
                now.plusSeconds(10);

        assertTrue(
                repository.revoke(
                        grant.id(),
                        revokedAt
                )
        );

        SupportGrant persisted =
                repository.findById(grant.id())
                        .orElseThrow();

        assertAll(
                () -> assertEquals(
                        revokedAt,
                        persisted.revokedAt()
                ),
                () -> assertEquals(
                        grant.expiresAt(),
                        persisted.expiresAt()
                ),
                () -> assertEquals(
                        grant.createdAt(),
                        persisted.createdAt()
                ),
                () -> assertEquals(
                        grant.permissionCodes(),
                        persisted.permissionCodes()
                )
        );
    }

    @Test
    void shouldNotOverwritePreviousRevocation() {

        SupportGrant grant =
                createActiveGrant(beneficiaryId, tenantA);

        repository.insert(grant);

        Instant firstRevocation =
                now.plusSeconds(1);

        assertTrue(
                repository.revoke(
                        grant.id(),
                        firstRevocation
                )
        );

        assertFalse(
                repository.revoke(
                        grant.id(),
                        now.plusSeconds(2)
                )
        );

        assertEquals(
                firstRevocation,
                repository.findById(grant.id())
                        .orElseThrow()
                        .revokedAt()
        );
    }

    @Test
    void shouldNotRevokeExpiredGrant() {

        SupportGrant grant = persistExpiredGrant(
                beneficiaryId,
                tenantA
        );

        assertFalse(
                repository.revoke(
                        grant.id(),
                        now
                )
        );

        assertNull(
                repository.findById(grant.id())
                        .orElseThrow()
                        .revokedAt()
        );
    }

    @Test
    void shouldNotRevokeUnknownGrant() {

        assertFalse(
                repository.revoke(
                        UUID.randomUUID(),
                        now
                )
        );
    }

    // ========================================================
    // 7. ELEGIBILIDADE
    // ========================================================

    @Test
    void shouldRejectUnknownBeneficiary() {

        assertFalse(
                repository.isEligibleBeneficiary(
                        UUID.randomUUID()
                )
        );
    }

    @Test
    void shouldRejectUserWithoutPlatformMembership() {

        assertFalse(
                repository.isEligibleBeneficiary(
                        beneficiaryId
                )
        );
    }

    @Test
    void shouldRecognizeActiveTenant() {

        assertTrue(
                repository.isOperationalTenant(tenantA)
        );
    }

    @Test
    void shouldRecognizeTrialTenant() {

        updateTenantStatus(
                tenantA,
                "TRIAL"
        );

        assertTrue(
                repository.isOperationalTenant(tenantA)
        );
    }

    @Test
    void shouldRejectSuspendedTenant() {

        updateTenantStatus(
                tenantA,
                "SUSPENDED"
        );

        assertFalse(
                repository.isOperationalTenant(tenantA)
        );
    }

    @Test
    void shouldRejectCancelledTenant() {

        updateTenantStatus(
                tenantA,
                "CANCELLED"
        );

        assertFalse(
                repository.isOperationalTenant(tenantA)
        );
    }

    @Test
    void shouldRejectUnknownTenant() {

        assertFalse(
                repository.isOperationalTenant(
                        UUID.randomUUID()
                )
        );
    }

    // ========================================================
    // 8. AUDITORIA
    // ========================================================

    @Test
    void shouldPersistCreationAudit() {

        SupportGrant grant =
                createActiveGrant(beneficiaryId, tenantA);

        repository.insert(grant);

        repository.audit(
                ownerId,
                grant,
                "SUPPORT_GRANT_CREATED"
        );

        assertEquals(
                1L,
                countAudit(
                        grant,
                        "SUPPORT_GRANT_CREATED"
                )
        );
    }

    @Test
    void shouldPersistRevocationAudit() {

        SupportGrant grant =
                createActiveGrant(beneficiaryId, tenantA);

        repository.insert(grant);

        assertTrue(
                repository.revoke(
                        grant.id(),
                        now.plusSeconds(1)
                )
        );

        repository.audit(
                ownerId,
                grant,
                "SUPPORT_GRANT_REVOKED"
        );

        assertEquals(
                1L,
                countAudit(
                        grant,
                        "SUPPORT_GRANT_REVOKED"
                )
        );
    }

    // ========================================================
    // 9. CATALOGO DE PERMISSOES
    // ========================================================

    @Test
    void shouldReturnAllInitiallyAllowedPermissions() {

        List<String> codes =
                repository.findAllowedPermissions()
                        .stream()
                        .map(SupportGrantPermission::code)
                        .toList();

        assertEquals(
                ALLOWED_PERMISSIONS,
                codes
        );
    }

    @Test
    void shouldReturnCatalogWithDescriptions() {

        List<SupportGrantPermission> permissions =
                repository.findAllowedPermissions();

        assertFalse(permissions.isEmpty());

        assertTrue(
                permissions.stream().allMatch(
                        permission ->
                                permission.description() != null
                                        && !permission.description()
                                        .isBlank()
                )
        );
    }

    @Test
    void shouldExcludeDisabledPermissionsFromCatalog() {

        disableCatalogPermission(BOOKING_READ);

        List<String> codes =
                repository.findAllowedPermissions()
                        .stream()
                        .map(SupportGrantPermission::code)
                        .toList();

        assertFalse(
                codes.contains(BOOKING_READ)
        );

        assertTrue(
                codes.contains(SERVICE_READ)
        );

        assertEquals(4, codes.size());
    }

    @Test
    void shouldLockAndValidateAllowedPermission() {

        assertTrue(
                repository.lockAndValidateAllowedPermissions(
                        DEFAULT_PERMISSIONS
                )
        );
    }

    @Test
    void shouldLockAndValidateMultipleAllowedPermissions() {

        assertTrue(
                repository.lockAndValidateAllowedPermissions(
                        List.of(
                                SERVICE_READ,
                                BOOKING_READ
                        )
                )
        );
    }

    @Test
    void shouldRejectEmptyPermissionSelection() {

        assertFalse(
                repository.lockAndValidateAllowedPermissions(
                        List.of()
                )
        );
    }

    @Test
    void shouldRejectNullPermissionSelection() {

        assertFalse(
                repository.lockAndValidateAllowedPermissions(
                        null
                )
        );
    }

    @Test
    void shouldRejectDuplicatePermissionSelection() {

        assertFalse(
                repository.lockAndValidateAllowedPermissions(
                        List.of(
                                BOOKING_READ,
                                BOOKING_READ
                        )
                )
        );
    }

    @Test
    void shouldRejectUnknownPermissionSelection() {

        assertFalse(
                repository.lockAndValidateAllowedPermissions(
                        List.of("tenant.unknown.permission")
                )
        );
    }

    @Test
    void shouldRejectFinancialPermissionOutsideCatalog() {

        assertFalse(
                repository.lockAndValidateAllowedPermissions(
                        List.of("tenant.finance.read")
                )
        );
    }

    @Test
    void shouldRejectPlatformPermissionOutsideCatalog() {

        assertFalse(
                repository.lockAndValidateAllowedPermissions(
                        List.of("platform.support.grant")
                )
        );
    }

    @Test
    void shouldRejectDisabledPermissionSelection() {

        disableCatalogPermission(BOOKING_READ);

        assertFalse(
                repository.lockAndValidateAllowedPermissions(
                        DEFAULT_PERMISSIONS
                )
        );
    }

    @Test
    void shouldRejectSelectionContainingIneligiblePermission() {

        assertFalse(
                repository.lockAndValidateAllowedPermissions(
                        List.of(
                                BOOKING_READ,
                                "tenant.finance.read"
                        )
                )
        );
    }

    // ========================================================
    // 10. PERSISTENCIA DAS PERMISSOES
    // ========================================================

    @Test
    void shouldPersistMultiplePermissions() {

        SupportGrant grant = createActiveGrant(
                beneficiaryId,
                tenantA,
                List.of(
                        SERVICE_READ,
                        BOOKING_READ,
                        AVAILABILITY_READ
                )
        );

        repository.insert(grant);

        SupportGrant persisted =
                repository.findById(grant.id())
                        .orElseThrow();

        assertEquals(
                List.of(
                        AVAILABILITY_READ,
                        BOOKING_READ,
                        SERVICE_READ
                ),
                persisted.permissionCodes()
        );

        assertEquals(
                3L,
                countPermissions(grant.id())
        );
    }

    @Test
    void shouldReturnPermissionsWhenListingGrants() {

        SupportGrant grant = createActiveGrant(
                beneficiaryId,
                tenantA,
                List.of(
                        BOOKING_READ,
                        SERVICE_READ
                )
        );

        repository.insert(grant);

        List<SupportGrant> result =
                repository.findAll(
                        beneficiaryId,
                        tenantA,
                        null,
                        now,
                        0,
                        20
                );

        assertEquals(1, result.size());

        assertEquals(
                grant.permissionCodes(),
                result.getFirst().permissionCodes()
        );
    }

    @Test
    void shouldNotMixPermissionsBetweenTenants() {

        SupportGrant grantA = createActiveGrant(
                beneficiaryId,
                tenantA,
                List.of(BOOKING_READ)
        );

        SupportGrant grantB = createActiveGrant(
                beneficiaryId,
                tenantB,
                List.of(SERVICE_READ)
        );

        repository.insert(grantA);
        repository.insert(grantB);

        assertEquals(
                List.of(BOOKING_READ),
                repository.findById(grantA.id())
                        .orElseThrow()
                        .permissionCodes()
        );

        assertEquals(
                List.of(SERVICE_READ),
                repository.findById(grantB.id())
                        .orElseThrow()
                        .permissionCodes()
        );
    }

    @Test
    void shouldPreservePermissionsAfterExpiration() {

        SupportGrant grant = persistExpiredGrant(
                beneficiaryId,
                tenantA
        );

        assertEquals(
                DEFAULT_PERMISSIONS,
                grant.permissionCodes()
        );

        assertEquals(
                SupportGrantStatus.EXPIRED,
                grant.statusAt(now)
        );
    }

    @Test
    void shouldPreserveMultiplePermissionsAfterRevocation() {

        SupportGrant grant = createActiveGrant(
                beneficiaryId,
                tenantA,
                List.of(
                        BOOKING_READ,
                        SERVICE_READ
                )
        );

        repository.insert(grant);

        assertTrue(
                repository.revoke(
                        grant.id(),
                        now.plusSeconds(1)
                )
        );

        SupportGrant persisted =
                repository.findById(grant.id())
                        .orElseThrow();

        assertEquals(
                grant.permissionCodes(),
                persisted.permissionCodes()
        );

        assertEquals(
                2L,
                countPermissions(grant.id())
        );
    }

    @Test
    void shouldIncludePermissionCodesInCreationAudit() {

        SupportGrant grant = createActiveGrant(
                beneficiaryId,
                tenantA,
                List.of(
                        BOOKING_READ,
                        SERVICE_READ
                )
        );

        repository.insert(grant);

        repository.audit(
                ownerId,
                grant,
                "SUPPORT_GRANT_CREATED"
        );

        assertEquals(
                grant.permissionCodes(),
                findAuditPermissions(
                        grant.id(),
                        "SUPPORT_GRANT_CREATED"
                )
        );
    }

    @Test
    void shouldIncludePermissionCodesInRevocationAudit() {

        SupportGrant grant = createActiveGrant(
                beneficiaryId,
                tenantA,
                List.of(
                        BOOKING_READ,
                        SERVICE_READ
                )
        );

        repository.insert(grant);

        assertTrue(
                repository.revoke(
                        grant.id(),
                        now.plusSeconds(1)
                )
        );

        repository.audit(
                ownerId,
                grant,
                "SUPPORT_GRANT_REVOKED"
        );

        assertEquals(
                grant.permissionCodes(),
                findAuditPermissions(
                        grant.id(),
                        "SUPPORT_GRANT_REVOKED"
                )
        );
    }

    // ========================================================
    // 11. FIXTURES
    // ========================================================

    private SupportGrant createActiveGrant(
            UUID userId,
            UUID tenantId
    ) {

        return createActiveGrant(
                userId,
                tenantId,
                DEFAULT_PERMISSIONS
        );
    }

    private SupportGrant createActiveGrant(
            UUID userId,
            UUID tenantId,
            List<String> permissionCodes
    ) {

        return new SupportGrant(
                UUID.randomUUID(),
                userId,
                tenantId,
                ownerId,
                "Concessão temporária para teste",
                now.plusSeconds(3600),
                null,
                now,
                permissionCodes
        );
    }

    private SupportGrant persistExpiredGrant(
            UUID userId,
            UUID tenantId
    ) {

        return persistGrantWithExpiration(
                userId,
                tenantId,
                now.minusSeconds(1)
        );
    }

    private SupportGrant persistGrantWithExpiration(
            UUID userId,
            UUID tenantId,
            Instant expiration
    ) {

        SupportGrant grant =
                createActiveGrant(userId, tenantId);

        repository.insert(grant);

        assertEquals(
                1,
                jdbc.update(
                        """
                                UPDATE access_support_grants
                                SET created_at = ?,
                                    expires_at = ?
                                WHERE id = ?
                                """,
                        Timestamp.from(
                                expiration.minusSeconds(3600)
                        ),
                        Timestamp.from(expiration),
                        grant.id()
                )
        );

        return repository.findById(grant.id())
                .orElseThrow();
    }

    private void disableCatalogPermission(
            String permissionCode
    ) {

        assertEquals(
                1,
                jdbc.update(
                        """
                                UPDATE access_support_allowed_permissions
                                SET enabled = false
                                WHERE permission_code = ?
                                """,
                        permissionCode
                )
        );
    }

    private long countPermissions(UUID grantId) {

        Long count = jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                        FROM access_support_grant_permissions
                        WHERE grant_id = ?
                        """,
                Long.class,
                grantId
        );

        assertNotNull(count);

        return count;
    }

    private List<String> findAuditPermissions(
            UUID grantId,
            String action
    ) {

        return jdbc.queryForList(
                """
                        SELECT permission_code
                        FROM access_audit_events a
                        CROSS JOIN LATERAL
                            jsonb_array_elements_text(
                                a.details -> 'permissionCodes'
                            ) AS p(permission_code)
                        WHERE a.action = ?
                          AND a.details ->> 'grantId' = ?
                        ORDER BY permission_code
                        """,
                String.class,
                action,
                grantId.toString()
        );
    }

    private void createUser(UUID id) {

        assertEquals(
                1,
                jdbc.update(
                        """
                                INSERT INTO users (
                                    id,
                                    email,
                                    password_hash,
                                    full_name,
                                    status,
                                    email_verified_at
                                )
                                VALUES (?, ?, ?, ?, 'ACTIVE', now())
                                """,
                        id,
                        "support-" + id + "@spaflow.test",
                        "hash-ficticio-apenas-para-teste",
                        "Usuário de teste"
                )
        );
    }

    private void createTenant(UUID id) {

        assertEquals(
                1,
                jdbc.update(
                        """
                                INSERT INTO tenants (
                                    id,
                                    name,
                                    slug,
                                    status,
                                    timezone
                                )
                                VALUES (
                                    ?, ?, ?, 'ACTIVE',
                                    'America/Sao_Paulo'
                                )
                                """,
                        id,
                        "Estabelecimento de teste",
                        "support-" + id
                )
        );
    }

    private void updateTenantStatus(
            UUID tenantId,
            String status
    ) {

        assertEquals(
                1,
                jdbc.update(
                        """
                                UPDATE tenants
                                SET status = ?
                                WHERE id = ?
                                """,
                        status,
                        tenantId
                )
        );
    }

    private long countAudit(
            SupportGrant grant,
            String action
    ) {

        Long count = jdbc.queryForObject(
                """
                        SELECT COUNT(*)
                        FROM access_audit_events
                        WHERE actor_user_id = ?
                          AND target_user_id = ?
                          AND tenant_id = ?
                          AND action = ?
                          AND details ->> 'grantId' = ?
                        """,
                Long.class,
                ownerId,
                grant.userId(),
                grant.tenantId(),
                action,
                grant.id().toString()
        );

        assertNotNull(count);

        return count;
    }
}
