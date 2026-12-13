package com.spaflow.access.application;

import com.spaflow.access.application.port.in.SupportGrantUseCase;
import com.spaflow.access.application.port.out.SupportGrantRepositoryPort;
import com.spaflow.access.domain.model.SupportGrant;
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
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class SupportGrantServiceTest {

    private static final UUID ACTOR_ID =
            UUID.randomUUID();

    private static final UUID USER_ID =
            UUID.randomUUID();

    private static final UUID TENANT_ID =
            UUID.randomUUID();

    private static final UUID GRANT_ID =
            UUID.randomUUID();

    private static final UUID NIL_UUID =
            new UUID(0L, 0L);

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
                .expiresAt(
                        Instant.now().plusSeconds(3600)
                )
                .build();

        authentication =
                new JwtAuthenticationToken(
                        jwt,
                        List.of()
                );
    }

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
                () -> assertEquals(
                        USER_ID,
                        grant.userId()
                ),
                () -> assertEquals(
                        TENANT_ID,
                        grant.tenantId()
                ),
                () -> assertEquals(
                        ACTOR_ID,
                        grant.grantedBy()
                ),
                () -> assertNull(grant.revokedAt())
        );

        InOrder order = inOrder(repository);

        order.verify(repository)
                .lockBeneficiary(USER_ID);

        order.verify(repository)
                .isEligibleBeneficiary(USER_ID);

        order.verify(repository)
                .isOperationalTenant(TENANT_ID);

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
    void shouldNormalizeReason() {

        allowEligibleBeneficiary();

        SupportGrant grant = asOwner(
                () -> service.create(
                        authentication,
                        new SupportGrantUseCase.GrantCommand(
                                USER_ID,
                                TENANT_ID,
                                "  Suporte técnico  ",
                                futureExpiration()
                        )
                )
        );

        assertEquals(
                "Suporte técnico",
                grant.reason()
        );
    }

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
                MockedStatic<PlatformOwnerAuthorization>
                        owner = mockStatic(
                        PlatformOwnerAuthorization.class
                )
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
                MockedStatic<PlatformOwnerAuthorization>
                        owner = mockStatic(
                        PlatformOwnerAuthorization.class
                )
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

    @Test
    void shouldRejectNullCommand() {

        assertBadRequest(
                () -> service.create(
                        authentication,
                        null
                )
        );

        verifyNoInteractions(repository);
    }

    @Test
    void shouldRejectNullBeneficiary() {

        assertBadRequest(
                () -> service.create(
                        authentication,
                        new SupportGrantUseCase.GrantCommand(
                                null,
                                TENANT_ID,
                                "Suporte",
                                futureExpiration()
                        )
                )
        );

        verifyNoInteractions(repository);
    }

    @Test
    void shouldRejectNilBeneficiary() {

        assertBadRequest(
                () -> service.create(
                        authentication,
                        new SupportGrantUseCase.GrantCommand(
                                NIL_UUID,
                                TENANT_ID,
                                "Suporte",
                                futureExpiration()
                        )
                )
        );

        verifyNoInteractions(repository);
    }

    @Test
    void shouldRejectNullTenant() {

        assertBadRequest(
                () -> service.create(
                        authentication,
                        new SupportGrantUseCase.GrantCommand(
                                USER_ID,
                                null,
                                "Suporte",
                                futureExpiration()
                        )
                )
        );

        verifyNoInteractions(repository);
    }

    @Test
    void shouldRejectNilTenant() {

        assertBadRequest(
                () -> service.create(
                        authentication,
                        new SupportGrantUseCase.GrantCommand(
                                USER_ID,
                                NIL_UUID,
                                "Suporte",
                                futureExpiration()
                        )
                )
        );

        verifyNoInteractions(repository);
    }

    @Test
    void shouldRejectSelfGrant() {

        assertBadRequest(
                () -> service.create(
                        authentication,
                        new SupportGrantUseCase.GrantCommand(
                                ACTOR_ID,
                                TENANT_ID,
                                "Suporte",
                                futureExpiration()
                        )
                )
        );

        verifyNoInteractions(repository);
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

        assertInvalidReason(
                "A".repeat(501)
        );
    }

    @Test
    void shouldRejectNullExpiration() {

        assertBadRequest(
                () -> service.create(
                        authentication,
                        new SupportGrantUseCase.GrantCommand(
                                USER_ID,
                                TENANT_ID,
                                "Suporte",
                                null
                        )
                )
        );

        verifyNoInteractions(repository);
    }

    @Test
    void shouldRejectIneligibleBeneficiary() {

        when(
                repository.isEligibleBeneficiary(
                        USER_ID
                )
        ).thenReturn(false);

        assertBadRequest(
                () -> service.create(
                        authentication,
                        validCommand()
                )
        );

        verify(repository)
                .lockBeneficiary(USER_ID);

        verify(repository, never())
                .insert(any());

        verify(repository, never())
                .audit(any(), any(), any());
    }

    @Test
    void shouldRejectUnavailableTenant() {

        when(
                repository.isEligibleBeneficiary(
                        USER_ID
                )
        ).thenReturn(true);

        when(
                repository.isOperationalTenant(
                        TENANT_ID
                )
        ).thenReturn(false);

        assertBadRequest(
                () -> service.create(
                        authentication,
                        validCommand()
                )
        );

        verify(repository, never())
                .insert(any());
    }

    @Test
    void shouldRejectPastExpiration() {

        allowEligibleBeneficiary();

        assertBadRequest(
                () -> service.create(
                        authentication,
                        new SupportGrantUseCase.GrantCommand(
                                USER_ID,
                                TENANT_ID,
                                "Suporte",
                                Instant.now().minusSeconds(60)
                        )
                )
        );

        verify(repository, never())
                .insert(any());
    }

    @Test
    void shouldRejectExpirationAboveTwentyFourHours() {

        allowEligibleBeneficiary();

        assertBadRequest(
                () -> service.create(
                        authentication,
                        new SupportGrantUseCase.GrantCommand(
                                USER_ID,
                                TENANT_ID,
                                "Suporte",
                                Instant.now().plusSeconds(90000)
                        )
                )
        );

        verify(repository, never())
                .insert(any());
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

        verify(repository, never())
                .insert(any());

        verify(repository, never())
                .audit(any(), any(), any());
    }

    @Test
    void shouldFindExistingGrant() {

        SupportGrant grant = activeGrant();

        when(
                repository.findById(GRANT_ID)
        ).thenReturn(
                Optional.of(grant)
        );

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

        SupportGrantUseCase.GrantPage result =
                asOwner(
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
                () -> assertEquals(
                        1,
                        result.page()
                ),
                () -> assertEquals(
                        20,
                        result.size()
                ),
                () -> assertEquals(
                        21L,
                        result.totalElements()
                ),
                () -> assertEquals(
                        2L,
                        result.totalPages()
                )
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
                ArgumentCaptor.forClass(
                        Instant.class
                );

        ArgumentCaptor<Instant> contentTime =
                ArgumentCaptor.forClass(
                        Instant.class
                );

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

        SupportGrantUseCase.GrantPage result =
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

        assertTrue(result.content().isEmpty());

        assertEquals(
                0L,
                result.totalElements()
        );

        assertEquals(
                0L,
                result.totalPages()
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

    @Test
    void shouldRevokeActiveGrantAndAudit() {

        SupportGrant grant = activeGrant();

        when(
                repository.findById(GRANT_ID)
        ).thenReturn(
                Optional.of(grant)
        );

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
                now.minusSeconds(600)
        );

        when(
                repository.findById(GRANT_ID)
        ).thenReturn(
                Optional.of(grant)
        );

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
                now.minusSeconds(3600)
        );

        when(
                repository.findById(GRANT_ID)
        ).thenReturn(
                Optional.of(grant)
        );

        assertStatus(
                HttpStatus.CONFLICT,
                () -> {
                    service.revoke(
                            authentication,
                            GRANT_ID
                    );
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
                    service.revoke(
                            authentication,
                            GRANT_ID
                    );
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
        ).thenReturn(
                Optional.of(grant)
        );

        when(
                repository.revoke(
                        eq(GRANT_ID),
                        any(Instant.class)
                )
        ).thenReturn(false);

        assertStatus(
                HttpStatus.CONFLICT,
                () -> {
                    service.revoke(
                            authentication,
                            GRANT_ID
                    );
                    return null;
                }
        );

        verify(repository, never())
                .audit(any(), any(), any());
    }

    private <T> T asOwner(
            Supplier<T> action
    ) {

        try (
                MockedStatic<PlatformOwnerAuthorization>
                        owner = mockStatic(
                        PlatformOwnerAuthorization.class
                )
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

        when(
                repository.isEligibleBeneficiary(
                        USER_ID
                )
        ).thenReturn(true);

        when(
                repository.isOperationalTenant(
                        TENANT_ID
                )
        ).thenReturn(true);
    }

    private void assertBadRequest(
            Supplier<?> action
    ) {

        assertStatus(
                HttpStatus.BAD_REQUEST,
                action
        );
    }

    private void assertStatus(
            HttpStatus status,
            Supplier<?> action
    ) {

        ResponseStatusException exception =
                assertThrows(
                        ResponseStatusException.class,
                        () -> asOwner(action)
                );

        assertEquals(
                status,
                exception.getStatusCode()
        );
    }

    private void assertInvalidReason(
            String reason
    ) {

        assertBadRequest(
                () -> service.create(
                        authentication,
                        new SupportGrantUseCase.GrantCommand(
                                USER_ID,
                                TENANT_ID,
                                reason,
                                futureExpiration()
                        )
                )
        );

        verifyNoInteractions(repository);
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
                    service.revoke(
                            authentication,
                            GRANT_ID
                    );

                    return null;
                }
        );
    }

    private SupportGrantUseCase.GrantCommand validCommand() {

        return new SupportGrantUseCase.GrantCommand(
                USER_ID,
                TENANT_ID,
                "Investigação de incidente",
                futureExpiration()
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
                now.minusSeconds(60)
        );
    }
}
