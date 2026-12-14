package com.spaflow.access.application;

import com.spaflow.access.application.port.in.SupportGrantUseCase;
import com.spaflow.access.application.port.out.SupportGrantRepositoryPort;
import com.spaflow.access.domain.model.SupportGrant;
import com.spaflow.access.domain.model.SupportGrantPermission;
import com.spaflow.access.domain.model.SupportGrantStatus;
import com.spaflow.shared.security.PermissionAuthorizationService;
import com.spaflow.shared.security.PlatformOwnerAuthorization;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.*;
import java.util.function.Supplier;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class SupportGrantServiceTest {

    private static final UUID ACTOR_ID = UUID.randomUUID();

    private static final UUID USER_ID = UUID.randomUUID();

    private static final UUID TENANT_ID = UUID.randomUUID();

    private static final UUID GRANT_ID = UUID.randomUUID();

    private static final UUID NIL_UUID = new UUID(0L, 0L);

    private static final String BOOKING_READ =
            "tenant.bookings.read";

    private static final String SERVICE_READ =
            "tenant.services.read";

    private static final String AVAILABILITY_READ =
            "tenant.availability.read";

    private static final List<String> DEFAULT_PERMISSIONS =
            List.of(BOOKING_READ);

    @Mock
    private SupportGrantRepositoryPort repository;

    @Mock
    private PermissionAuthorizationService authorization;

    @Mock
    private JdbcTemplate jdbc;

    private SupportGrantService service;

    private JwtAuthenticationToken authentication;

    @BeforeEach
    void setUp() {

        service = new SupportGrantService(
                repository,
                authorization,
                jdbc
        );

        Jwt jwt = Jwt.withTokenValue("test-token")
                .header("alg", "RS256")
                .subject(ACTOR_ID.toString())
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(3600))
                .build();

        authentication = new JwtAuthenticationToken(
                jwt,
                List.of()
        );
    }

    // ========================================================
    // CRIACAO E AUDITORIA
    // ========================================================

    @Test
    void shouldCreateGrantAndAudit() {

        allowEligibleBeneficiary();

        SupportGrant grant = asOwner(
                () -> service.create(
                        authentication,
                        validCommand()
                )
        );

        assertAll(
                () -> assertNotNull(grant.id()),
                () -> assertEquals(USER_ID, grant.userId()),
                () -> assertEquals(TENANT_ID, grant.tenantId()),
                () -> assertEquals(ACTOR_ID, grant.grantedBy()),
                () -> assertNull(grant.revokedAt()),
                () -> assertEquals(
                        DEFAULT_PERMISSIONS,
                        grant.permissionCodes()
                )
        );

        InOrder order = inOrder(repository);

        order.verify(repository)
                .lockBeneficiary(USER_ID);

        order.verify(repository)
                .isEligibleBeneficiary(USER_ID);

        order.verify(repository)
                .isOperationalTenant(TENANT_ID);

        order.verify(repository)
                .lockAndValidateAllowedPermissions(
                        DEFAULT_PERMISSIONS
                );

        order.verify(repository)
                .hasActiveGrant(
                        eq(USER_ID),
                        eq(TENANT_ID),
                        any(Instant.class)
                );

        order.verify(repository)
                .insert(grant);

        order.verify(repository)
                .audit(
                        ACTOR_ID,
                        grant,
                        "SUPPORT_GRANT_CREATED"
                );

        order.verifyNoMoreInteractions();
    }

    @Test
    void shouldNormalizeReason() {

        allowEligibleBeneficiary();

        SupportGrant grant = asOwner(
                () -> service.create(
                        authentication,
                        command(
                                USER_ID,
                                TENANT_ID,
                                "  Suporte técnico  ",
                                futureExpiration(),
                                DEFAULT_PERMISSIONS
                        )
                )
        );

        assertEquals(
                "Suporte técnico",
                grant.reason()
        );
    }

    // ========================================================
    // AUTORIZACAO ADMINISTRATIVA
    // ========================================================

    @Test
    void shouldRejectAnonymousAuthentication() {

        assertThrows(
                AccessDeniedException.class,
                () -> service.create(
                        null,
                        validCommand()
                )
        );

        verifyNoInteractions(repository);
    }

    @Test
    void shouldRejectNonOwner() {

        try (
                MockedStatic<PlatformOwnerAuthorization> owner =
                        mockStatic(PlatformOwnerAuthorization.class)
        ) {

            owner.when(
                    () -> PlatformOwnerAuthorization.isOwner(
                            authentication,
                            jdbc
                    )
            ).thenReturn(false);

            assertThrows(
                    AccessDeniedException.class,
                    () -> service.create(
                            authentication,
                            validCommand()
                    )
            );
        }

        verifyNoInteractions(repository);
    }

    @Test
    void shouldRejectOwnerWithoutRequiredPermission() {

        try (
                MockedStatic<PlatformOwnerAuthorization> owner =
                        mockStatic(PlatformOwnerAuthorization.class)
        ) {

            owner.when(
                    () -> PlatformOwnerAuthorization.isOwner(
                            authentication,
                            jdbc
                    )
            ).thenReturn(true);

            when(
                    authorization.can(
                            authentication,
                            "platform.support.grant",
                            null
                    )
            ).thenReturn(false);

            assertThrows(
                    AccessDeniedException.class,
                    () -> service.create(
                            authentication,
                            validCommand()
                    )
            );
        }

        verifyNoInteractions(repository);
    }

    // ========================================================
    // VALIDACAO DO COMANDO
    // ========================================================

    @Test
    void shouldRejectNullCommand() {

        assertBadRequest(
                () -> service.create(authentication, null)
        );

        verifyNoInteractions(repository);
    }

    @Test
    void shouldRejectNullBeneficiary() {

        assertInvalidCommand(
                command(
                        null,
                        TENANT_ID,
                        "Suporte",
                        futureExpiration(),
                        DEFAULT_PERMISSIONS
                )
        );
    }

    @Test
    void shouldRejectNilBeneficiary() {

        assertInvalidCommand(
                command(
                        NIL_UUID,
                        TENANT_ID,
                        "Suporte",
                        futureExpiration(),
                        DEFAULT_PERMISSIONS
                )
        );
    }

    @Test
    void shouldRejectNullTenant() {

        assertInvalidCommand(
                command(
                        USER_ID,
                        null,
                        "Suporte",
                        futureExpiration(),
                        DEFAULT_PERMISSIONS
                )
        );
    }

    @Test
    void shouldRejectNilTenant() {

        assertInvalidCommand(
                command(
                        USER_ID,
                        NIL_UUID,
                        "Suporte",
                        futureExpiration(),
                        DEFAULT_PERMISSIONS
                )
        );
    }

    @Test
    void shouldRejectSelfGrant() {

        assertInvalidCommand(
                command(
                        ACTOR_ID,
                        TENANT_ID,
                        "Suporte",
                        futureExpiration(),
                        DEFAULT_PERMISSIONS
                )
        );
    }

    @Test
    void shouldRejectNullReason() {

        assertInvalidReason(null);
    }

    @Test
    void shouldRejectBlankReason() {

        assertInvalidReason("   ");
    }

    @Test
    void shouldRejectOversizedReason() {

        assertInvalidReason("A".repeat(501));
    }

    @Test
    void shouldRejectNullExpiration() {

        assertInvalidCommand(
                command(
                        USER_ID,
                        TENANT_ID,
                        "Suporte",
                        null,
                        DEFAULT_PERMISSIONS
                )
        );
    }

    @Test
    void shouldRejectIneligibleBeneficiary() {

        when(
                repository.isEligibleBeneficiary(USER_ID)
        ).thenReturn(false);

        assertBadRequest(
                () -> service.create(
                        authentication,
                        validCommand()
                )
        );

        verify(repository).lockBeneficiary(USER_ID);

        verify(repository, never())
                .lockAndValidateAllowedPermissions(anyList());

        verifyNoPersistence();
    }

    @Test
    void shouldRejectUnavailableTenant() {

        when(
                repository.isEligibleBeneficiary(USER_ID)
        ).thenReturn(true);

        when(
                repository.isOperationalTenant(TENANT_ID)
        ).thenReturn(false);

        assertBadRequest(
                () -> service.create(
                        authentication,
                        validCommand()
                )
        );

        verify(repository, never())
                .lockAndValidateAllowedPermissions(anyList());

        verifyNoPersistence();
    }

    @Test
    void shouldRejectPastExpiration() {

        allowEligibleBeneficiary();

        assertBadRequest(
                () -> service.create(
                        authentication,
                        command(
                                USER_ID,
                                TENANT_ID,
                                "Suporte",
                                Instant.now().minusSeconds(60),
                                DEFAULT_PERMISSIONS
                        )
                )
        );

        verifyNoPersistence();
    }

    @Test
    void shouldRejectExpirationAboveTwentyFourHours() {

        allowEligibleBeneficiary();

        assertBadRequest(
                () -> service.create(
                        authentication,
                        command(
                                USER_ID,
                                TENANT_ID,
                                "Suporte",
                                Instant.now().plusSeconds(90000),
                                DEFAULT_PERMISSIONS
                        )
                )
        );

        verifyNoPersistence();
    }

    @Test
    void shouldRejectDuplicateActiveGrant() {

        allowEligibleBeneficiary();

        when(
                repository.hasActiveGrant(
                        eq(USER_ID),
                        eq(TENANT_ID),
                        any(Instant.class)
                )
        ).thenReturn(true);

        assertStatus(
                HttpStatus.CONFLICT,
                () -> service.create(
                        authentication,
                        validCommand()
                )
        );

        verifyNoPersistence();
    }

    // ========================================================
    // CONSULTA E PAGINACAO
    // ========================================================

    @Test
    void shouldFindExistingGrant() {

        SupportGrant grant = activeGrant();

        when(
                repository.findById(GRANT_ID)
        ).thenReturn(Optional.of(grant));

        SupportGrant result = asOwner(
                () -> service.findById(
                        authentication,
                        GRANT_ID
                )
        );

        assertEquals(grant, result);
    }

    @Test
    void shouldRejectUnknownGrant() {

        when(
                repository.findById(GRANT_ID)
        ).thenReturn(Optional.empty());

        assertStatus(
                HttpStatus.NOT_FOUND,
                () -> service.findById(
                        authentication,
                        GRANT_ID
                )
        );
    }

    @Test
    void shouldRejectNilGrantIdentifier() {

        assertBadRequest(
                () -> service.findById(
                        authentication,
                        NIL_UUID
                )
        );

        verifyNoInteractions(repository);
    }

    @Test
    void shouldListGrantsWithFilters() {

        SupportGrant grant = activeGrant();

        when(
                repository.count(
                        eq(USER_ID),
                        eq(TENANT_ID),
                        eq(SupportGrantStatus.ACTIVE),
                        any(Instant.class)
                )
        ).thenReturn(21L);

        when(
                repository.findAll(
                        eq(USER_ID),
                        eq(TENANT_ID),
                        eq(SupportGrantStatus.ACTIVE),
                        any(Instant.class),
                        eq(1),
                        eq(20)
                )
        ).thenReturn(List.of(grant));

        SupportGrantUseCase.GrantPage result = asOwner(
                () -> service.findAll(
                        authentication,
                        USER_ID,
                        TENANT_ID,
                        SupportGrantStatus.ACTIVE,
                        1,
                        20
                )
        );

        assertAll(
                () -> assertEquals(
                        List.of(grant),
                        result.content()
                ),
                () -> assertEquals(1, result.page()),
                () -> assertEquals(20, result.size()),
                () -> assertEquals(21L, result.totalElements()),
                () -> assertEquals(2L, result.totalPages())
        );
    }

    @Test
    void shouldUseSameReferenceTimeForCountAndContent() {

        when(
                repository.findAll(
                        isNull(),
                        isNull(),
                        isNull(),
                        any(Instant.class),
                        eq(0),
                        eq(20)
                )
        ).thenReturn(List.of());

        asOwner(
                () -> service.findAll(
                        authentication,
                        null,
                        null,
                        null,
                        0,
                        20
                )
        );

        ArgumentCaptor<Instant> countTime =
                ArgumentCaptor.forClass(Instant.class);

        ArgumentCaptor<Instant> contentTime =
                ArgumentCaptor.forClass(Instant.class);

        verify(repository).count(
                isNull(),
                isNull(),
                isNull(),
                countTime.capture()
        );

        verify(repository).findAll(
                isNull(),
                isNull(),
                isNull(),
                contentTime.capture(),
                eq(0),
                eq(20)
        );

        assertEquals(
                countTime.getValue(),
                contentTime.getValue()
        );
    }

    @Test
    void shouldReturnEmptyPage() {

        when(
                repository.findAll(
                        isNull(),
                        isNull(),
                        isNull(),
                        any(Instant.class),
                        eq(0),
                        eq(20)
                )
        ).thenReturn(List.of());

        SupportGrantUseCase.GrantPage result = asOwner(
                () -> service.findAll(
                        authentication,
                        null,
                        null,
                        null,
                        0,
                        20
                )
        );

        assertAll(
                () -> assertTrue(result.content().isEmpty()),
                () -> assertEquals(0L, result.totalElements()),
                () -> assertEquals(0L, result.totalPages())
        );
    }

    @Test
    void shouldRejectNegativePage() {

        assertInvalidPagination(-1, 20);
    }

    @Test
    void shouldRejectZeroPageSize() {

        assertInvalidPagination(0, 0);
    }

    @Test
    void shouldRejectNegativePageSize() {

        assertInvalidPagination(0, -1);
    }

    @Test
    void shouldRejectOversizedPage() {

        assertInvalidPagination(0, 101);
    }

    // ========================================================
    // REVOGACAO
    // ========================================================

    @Test
    void shouldRevokeActiveGrantAndAudit() {

        SupportGrant grant = activeGrant();

        when(
                repository.findById(GRANT_ID)
        ).thenReturn(Optional.of(grant));

        when(
                repository.revoke(
                        eq(GRANT_ID),
                        any(Instant.class)
                )
        ).thenReturn(true);

        revokeAsOwner();

        InOrder order = inOrder(repository);

        order.verify(repository)
                .findById(GRANT_ID);

        order.verify(repository)
                .lockBeneficiary(USER_ID);

        order.verify(repository)
                .findById(GRANT_ID);

        order.verify(repository)
                .revoke(
                        eq(GRANT_ID),
                        any(Instant.class)
                );

        order.verify(repository)
                .audit(
                        ACTOR_ID,
                        grant,
                        "SUPPORT_GRANT_REVOKED"
                );

        order.verifyNoMoreInteractions();
    }

    @Test
    void shouldRevokeIdempotently() {

        Instant now = Instant.now();

        SupportGrant grant = new SupportGrant(
                GRANT_ID,
                USER_ID,
                TENANT_ID,
                ACTOR_ID,
                "Suporte",
                now.plusSeconds(3600),
                now.minusSeconds(60),
                now.minusSeconds(600),
                DEFAULT_PERMISSIONS
        );

        when(
                repository.findById(GRANT_ID)
        ).thenReturn(Optional.of(grant));

        revokeAsOwner();

        verify(repository, never())
                .revoke(any(), any());

        verify(repository, never())
                .audit(any(), any(), any());
    }

    @Test
    void shouldRejectRevocationOfExpiredGrant() {

        Instant now = Instant.now();

        SupportGrant grant = new SupportGrant(
                GRANT_ID,
                USER_ID,
                TENANT_ID,
                ACTOR_ID,
                "Suporte",
                now.minusSeconds(60),
                null,
                now.minusSeconds(3600),
                DEFAULT_PERMISSIONS
        );

        when(
                repository.findById(GRANT_ID)
        ).thenReturn(Optional.of(grant));

        assertStatus(
                HttpStatus.CONFLICT,
                () -> {
                    service.revoke(authentication, GRANT_ID);
                    return null;
                }
        );

        verify(repository, never())
                .revoke(any(), any());

        verify(repository, never())
                .audit(any(), any(), any());
    }

    @Test
    void shouldRejectRevocationOfUnknownGrant() {

        when(
                repository.findById(GRANT_ID)
        ).thenReturn(Optional.empty());

        assertStatus(
                HttpStatus.NOT_FOUND,
                () -> {
                    service.revoke(authentication, GRANT_ID);
                    return null;
                }
        );

        verify(repository, never())
                .revoke(any(), any());
    }

    @Test
    void shouldRejectRevocationWhenUpdateFails() {

        SupportGrant grant = activeGrant();

        when(
                repository.findById(GRANT_ID)
        ).thenReturn(Optional.of(grant));

        when(
                repository.revoke(
                        eq(GRANT_ID),
                        any(Instant.class)
                )
        ).thenReturn(false);

        assertStatus(
                HttpStatus.CONFLICT,
                () -> {
                    service.revoke(authentication, GRANT_ID);
                    return null;
                }
        );

        verify(repository, never())
                .audit(any(), any(), any());
    }

    // ========================================================
    // VALIDACAO DAS PERMISSOES
    // ========================================================

    @Test
    void shouldRejectNullPermissionList() {

        assertInvalidPermissions(null);
    }

    @Test
    void shouldRejectEmptyPermissionList() {

        assertInvalidPermissions(List.of());
    }

    @Test
    void shouldRejectNullPermissionElement() {

        assertInvalidPermissions(
                Arrays.asList(BOOKING_READ, null)
        );
    }

    @Test
    void shouldRejectEmptyPermissionCode() {

        assertInvalidPermissions(List.of(""));
    }

    @Test
    void shouldRejectBlankPermissionCode() {

        assertInvalidPermissions(List.of("   "));
    }

    @Test
    void shouldRejectDuplicatePermissionCodes() {

        assertInvalidPermissions(
                List.of(BOOKING_READ, BOOKING_READ)
        );
    }

    @Test
    void shouldRejectPlatformPermissionCode() {

        assertInvalidPermissions(
                List.of("platform.support.grant")
        );
    }

    @Test
    void shouldRejectPermissionWithLeadingWhitespace() {

        assertInvalidPermissions(
                List.of(" " + BOOKING_READ)
        );
    }

    @Test
    void shouldRejectPermissionWithTrailingWhitespace() {

        assertInvalidPermissions(
                List.of(BOOKING_READ + " ")
        );
    }

    @Test
    void shouldRejectOversizedPermissionCode() {

        assertInvalidPermissions(
                List.of("tenant." + "a".repeat(144))
        );
    }

    @Test
    void shouldRejectMoreThanFiftyPermissions() {

        List<String> permissions = IntStream.range(0, 51)
                .mapToObj(index -> "tenant.test." + index)
                .toList();

        assertInvalidPermissions(permissions);
    }

    @Test
    void shouldRejectUnknownPermission() {

        assertCatalogRejection(
                List.of("tenant.unknown.permission")
        );
    }

    @Test
    void shouldRejectFinancialPermissionOutsideCatalog() {

        assertCatalogRejection(
                List.of("tenant.finance.read")
        );
    }

    @Test
    void shouldRejectDisabledPermission() {

        assertCatalogRejection(DEFAULT_PERMISSIONS);
    }

    @Test
    void shouldRejectEntireCommandWhenOnePermissionIsNotAllowed() {

        assertCatalogRejection(
                List.of(
                        BOOKING_READ,
                        "tenant.finance.read"
                )
        );
    }

    @Test
    void shouldSortPermissionsBeforeAcquiringCatalogLocks() {

        List<String> requested = List.of(
                SERVICE_READ,
                BOOKING_READ,
                AVAILABILITY_READ
        );

        List<String> expected = List.of(
                AVAILABILITY_READ,
                BOOKING_READ,
                SERVICE_READ
        );

        allowEligibleBeneficiary(expected);

        SupportGrant grant = asOwner(
                () -> service.create(
                        authentication,
                        commandWithPermissions(requested)
                )
        );

        assertEquals(
                expected,
                grant.permissionCodes()
        );

        InOrder order = inOrder(repository);

        order.verify(repository)
                .lockBeneficiary(USER_ID);

        order.verify(repository)
                .isEligibleBeneficiary(USER_ID);

        order.verify(repository)
                .isOperationalTenant(TENANT_ID);

        order.verify(repository)
                .lockAndValidateAllowedPermissions(expected);

        order.verify(repository)
                .hasActiveGrant(
                        eq(USER_ID),
                        eq(TENANT_ID),
                        any(Instant.class)
                );

        order.verify(repository)
                .insert(grant);

        order.verify(repository)
                .audit(
                        ACTOR_ID,
                        grant,
                        "SUPPORT_GRANT_CREATED"
                );
    }

    @Test
    void shouldPersistImmutablePermissionSnapshot() {

        List<String> requested =
                new ArrayList<>(DEFAULT_PERMISSIONS);

        allowEligibleBeneficiary();

        SupportGrant grant = asOwner(
                () -> service.create(
                        authentication,
                        commandWithPermissions(requested)
                )
        );

        requested.add(SERVICE_READ);

        assertEquals(
                DEFAULT_PERMISSIONS,
                grant.permissionCodes()
        );

        assertThrows(
                UnsupportedOperationException.class,
                () -> grant.permissionCodes().add(SERVICE_READ)
        );

        verify(repository).insert(grant);
    }

    @Test
    void shouldAcceptFiftyEligiblePermissions() {

        List<String> permissions = IntStream.range(0, 50)
                .mapToObj(index -> "tenant.test." + index)
                .sorted()
                .toList();

        allowEligibleBeneficiary(permissions);

        SupportGrant grant = asOwner(
                () -> service.create(
                        authentication,
                        commandWithPermissions(permissions)
                )
        );

        assertEquals(
                permissions,
                grant.permissionCodes()
        );

        assertEquals(
                50,
                grant.permissionCodes().size()
        );
    }

    // ========================================================
    // CATALOGO DE PERMISSOES
    // ========================================================

    @Test
    void shouldReturnAllowedPermissionsForOwner() {

        List<SupportGrantPermission> permissions = List.of(
                new SupportGrantPermission(
                        BOOKING_READ,
                        "Consultar agendamentos"
                ),
                new SupportGrantPermission(
                        SERVICE_READ,
                        "Consultar serviços"
                )
        );

        when(
                repository.findAllowedPermissions()
        ).thenReturn(permissions);

        List<SupportGrantPermission> result = asOwner(
                () -> service.findAllowedPermissions(authentication)
        );

        assertEquals(permissions, result);

        verify(repository).findAllowedPermissions();

        verifyNoMoreInteractions(repository);
    }

    @Test
    void shouldReturnImmutableCatalogSnapshot() {

        List<SupportGrantPermission> permissions =
                new ArrayList<>();

        SupportGrantPermission bookingPermission =
                new SupportGrantPermission(
                        BOOKING_READ,
                        "Consultar agendamentos"
                );

        permissions.add(bookingPermission);

        when(
                repository.findAllowedPermissions()
        ).thenReturn(permissions);

        List<SupportGrantPermission> result = asOwner(
                () -> service.findAllowedPermissions(authentication)
        );

        permissions.clear();

        assertEquals(
                List.of(bookingPermission),
                result
        );

        assertThrows(
                UnsupportedOperationException.class,
                result::clear
        );
    }

    @Test
    void shouldReturnEmptyCatalog() {

        when(
                repository.findAllowedPermissions()
        ).thenReturn(List.of());

        List<SupportGrantPermission> result = asOwner(
                () -> service.findAllowedPermissions(authentication)
        );

        assertTrue(result.isEmpty());
    }

    @Test
    void shouldRejectAnonymousCatalogAccess() {

        assertThrows(
                AccessDeniedException.class,
                () -> service.findAllowedPermissions(null)
        );

        verifyNoInteractions(repository);
    }

    @Test
    void shouldRejectNonOwnerCatalogAccess() {

        try (
                MockedStatic<PlatformOwnerAuthorization> owner =
                        mockStatic(PlatformOwnerAuthorization.class)
        ) {

            owner.when(
                    () -> PlatformOwnerAuthorization.isOwner(
                            authentication,
                            jdbc
                    )
            ).thenReturn(false);

            assertThrows(
                    AccessDeniedException.class,
                    () -> service.findAllowedPermissions(authentication)
            );
        }

        verifyNoInteractions(repository);
    }

    @Test
    void shouldRejectCatalogAccessWithoutRequiredPermission() {

        try (
                MockedStatic<PlatformOwnerAuthorization> owner =
                        mockStatic(PlatformOwnerAuthorization.class)
        ) {

            owner.when(
                    () -> PlatformOwnerAuthorization.isOwner(
                            authentication,
                            jdbc
                    )
            ).thenReturn(true);

            when(
                    authorization.can(
                            authentication,
                            "platform.support.grant",
                            null
                    )
            ).thenReturn(false);

            assertThrows(
                    AccessDeniedException.class,
                    () -> service.findAllowedPermissions(authentication)
            );
        }

        verifyNoInteractions(repository);
    }

    // ========================================================
    // HELPERS
    // ========================================================

    private <T> T asOwner(Supplier<T> action) {

        try (
                MockedStatic<PlatformOwnerAuthorization> owner =
                        mockStatic(PlatformOwnerAuthorization.class)
        ) {

            owner.when(
                    () -> PlatformOwnerAuthorization.isOwner(
                            authentication,
                            jdbc
                    )
            ).thenReturn(true);

            when(
                    authorization.can(
                            authentication,
                            "platform.support.grant",
                            null
                    )
            ).thenReturn(true);

            return action.get();
        }
    }

    private void allowEligibleBeneficiary() {

        allowEligibleBeneficiary(DEFAULT_PERMISSIONS);
    }

    private void allowEligibleBeneficiary(
            List<String> permissionCodes
    ) {

        when(
                repository.isEligibleBeneficiary(USER_ID)
        ).thenReturn(true);

        when(
                repository.isOperationalTenant(TENANT_ID)
        ).thenReturn(true);

        when(
                repository.lockAndValidateAllowedPermissions(
                        permissionCodes
                )
        ).thenReturn(true);
    }

    private void assertCatalogRejection(
            List<String> permissionCodes
    ) {

        when(
                repository.isEligibleBeneficiary(USER_ID)
        ).thenReturn(true);

        when(
                repository.isOperationalTenant(TENANT_ID)
        ).thenReturn(true);

        List<String> sortedPermissions =
                permissionCodes.stream().sorted().toList();

        when(
                repository.lockAndValidateAllowedPermissions(
                        sortedPermissions
                )
        ).thenReturn(false);

        assertBadRequest(
                () -> service.create(
                        authentication,
                        commandWithPermissions(permissionCodes)
                )
        );

        verify(repository)
                .lockAndValidateAllowedPermissions(sortedPermissions);

        verify(repository, never())
                .hasActiveGrant(any(), any(), any());

        verifyNoPersistence();
    }

    private void verifyNoPersistence() {

        verify(repository, never())
                .insert(any());

        verify(repository, never())
                .audit(any(), any(), any());
    }

    private void assertBadRequest(Supplier<?> action) {

        assertStatus(
                HttpStatus.BAD_REQUEST,
                action
        );
    }

    private void assertStatus(
            HttpStatus status,
            Supplier<?> action
    ) {

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> asOwner(action)
        );

        assertEquals(
                status,
                exception.getStatusCode()
        );
    }

    private void assertInvalidCommand(
            SupportGrantUseCase.GrantCommand command
    ) {

        assertBadRequest(
                () -> service.create(authentication, command)
        );

        verifyNoInteractions(repository);
    }

    private void assertInvalidPermissions(
            List<String> permissionCodes
    ) {

        assertInvalidCommand(
                commandWithPermissions(permissionCodes)
        );
    }

    private void assertInvalidReason(String reason) {

        assertInvalidCommand(
                command(
                        USER_ID,
                        TENANT_ID,
                        reason,
                        futureExpiration(),
                        DEFAULT_PERMISSIONS
                )
        );
    }

    private void assertInvalidPagination(
            int page,
            int size
    ) {

        assertBadRequest(
                () -> service.findAll(
                        authentication,
                        null,
                        null,
                        null,
                        page,
                        size
                )
        );

        verifyNoInteractions(repository);
    }

    private void revokeAsOwner() {

        asOwner(
                () -> {
                    service.revoke(authentication, GRANT_ID);
                    return null;
                }
        );
    }

    private SupportGrantUseCase.GrantCommand validCommand() {

        return commandWithPermissions(DEFAULT_PERMISSIONS);
    }

    private SupportGrantUseCase.GrantCommand commandWithPermissions(
            List<String> permissionCodes
    ) {

        return command(
                USER_ID,
                TENANT_ID,
                "Investigação de incidente",
                futureExpiration(),
                permissionCodes
        );
    }

    private SupportGrantUseCase.GrantCommand command(
            UUID userId,
            UUID tenantId,
            String reason,
            Instant expiresAt,
            List<String> permissionCodes
    ) {

        return new SupportGrantUseCase.GrantCommand(
                userId,
                tenantId,
                reason,
                expiresAt,
                permissionCodes
        );
    }

    private Instant futureExpiration() {

        return Instant.now().plusSeconds(3600);
    }

    private SupportGrant activeGrant() {

        Instant now = Instant.now();

        return new SupportGrant(
                GRANT_ID,
                USER_ID,
                TENANT_ID,
                ACTOR_ID,
                "Investigação de incidente",
                now.plusSeconds(3600),
                null,
                now.minusSeconds(60),
                DEFAULT_PERMISSIONS
        );
    }
}
