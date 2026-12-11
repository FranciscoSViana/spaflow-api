package com.spaflow.shared.security;

import com.spaflow.identity.application.port.out.CustomerAccountRepositoryPort;
import com.spaflow.identity.application.port.out.UserRepositoryPort;
import com.spaflow.identity.domain.model.CustomerAccount;
import com.spaflow.identity.domain.model.User;
import com.spaflow.identity.domain.model.UserStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;

class CustomerAuthorizationServiceTest {

    private static final Instant NOW =
            Instant.parse("2026-12-10T12:00:00Z");

    private UserRepositoryPort users;

    private CustomerAccountRepositoryPort accounts;

    private CustomerAuthorizationService service;

    private UUID userId;

    @BeforeEach
    void setUp() {

        users = mock(UserRepositoryPort.class);

        accounts =
                mock(CustomerAccountRepositoryPort.class);

        service = new CustomerAuthorizationService(
                users,
                accounts
        );

        userId = UUID.randomUUID();
    }

    @Test
    void shouldAuthorizeActiveCustomer() {

        prepareActiveCustomer();

        assertTrue(
                service.canAccess(customerAuthentication())
        );
    }

    @Test
    void shouldAuthorizeOwnIdentity() {

        prepareActiveCustomer();

        assertTrue(
                service.isOwner(
                        customerAuthentication(),
                        userId
                )
        );
    }

    @Test
    void shouldRejectAnotherIdentity() {

        assertFalse(
                service.isOwner(
                        customerAuthentication(),
                        UUID.randomUUID()
                )
        );

        verifyNoInteractions(users, accounts);
    }

    @ParameterizedTest
    @ValueSource(strings = {"PLATFORM", "TENANT"})
    void shouldRejectAdministrativeContext(
            String context
    ) {

        String role = "PLATFORM".equals(context)
                ? "PLATFORM_OWNER"
                : "TENANT_OWNER";

        assertFalse(
                service.canAccess(
                        authentication(
                                context,
                                role,
                                userId.toString(),
                                "TENANT".equals(context)
                        )
                )
        );

        verifyNoInteractions(users, accounts);
    }

    @Test
    void shouldRejectCustomerTokenWithTenant() {

        assertFalse(
                service.canAccess(
                        authentication(
                                "CUSTOMER",
                                "CUSTOMER",
                                userId.toString(),
                                true
                        )
                )
        );

        verifyNoInteractions(users, accounts);
    }

    @Test
    void shouldRejectInvalidRole() {

        assertFalse(
                service.canAccess(
                        authentication(
                                "CUSTOMER",
                                "TENANT_OWNER",
                                userId.toString(),
                                false
                        )
                )
        );

        verifyNoInteractions(users, accounts);
    }

    @ParameterizedTest
    @EnumSource(
            value = UserStatus.class,
            names = {"BLOCKED", "DISABLED"}
    )
    void shouldRejectInactiveUser(UserStatus status) {

        when(users.findById(userId))
                .thenReturn(
                        Optional.of(user(status, NOW))
                );

        assertFalse(
                service.canAccess(customerAuthentication())
        );

        verifyNoInteractions(accounts);
    }

    @Test
    void shouldRejectUnverifiedUser() {

        when(users.findById(userId))
                .thenReturn(
                        Optional.of(
                                user(UserStatus.ACTIVE, null)
                        )
                );

        assertFalse(
                service.canAccess(customerAuthentication())
        );

        verifyNoInteractions(accounts);
    }

    @Test
    void shouldRejectMissingCustomerAccount() {

        when(users.findById(userId))
                .thenReturn(
                        Optional.of(
                                user(UserStatus.ACTIVE, NOW)
                        )
                );

        when(accounts.findByUserId(userId))
                .thenReturn(Optional.empty());

        assertFalse(
                service.canAccess(customerAuthentication())
        );
    }

    @Test
    void shouldRejectDisabledCustomerAccount() {

        prepareActiveCustomer();

        when(accounts.findByUserId(userId))
                .thenReturn(
                        Optional.of(
                                CustomerAccount.create(
                                        userId,
                                        NOW
                                ).disable(NOW)
                        )
                );

        assertFalse(
                service.canAccess(customerAuthentication())
        );
    }

    @Test
    void shouldRejectInvalidSubject() {

        assertFalse(
                service.canAccess(
                        authentication(
                                "CUSTOMER",
                                "CUSTOMER",
                                "invalid",
                                false
                        )
                )
        );

        verifyNoInteractions(users, accounts);
    }

    @Test
    void shouldRejectAnonymousAuthentication() {

        assertFalse(service.canAccess(null));

        verifyNoInteractions(users, accounts);
    }

    private void prepareActiveCustomer() {

        when(users.findById(userId))
                .thenReturn(
                        Optional.of(
                                user(UserStatus.ACTIVE, NOW)
                        )
                );

        when(accounts.findByUserId(userId))
                .thenReturn(
                        Optional.of(
                                CustomerAccount.create(
                                        userId,
                                        NOW
                                )
                        )
                );
    }

    private User user(
            UserStatus status,
            Instant verifiedAt
    ) {

        return new User(
                userId,
                "customer@spaflow.test",
                "encoded-password",
                "Cliente SpaFlow",
                status,
                verifiedAt,
                NOW,
                NOW
        );
    }

    private JwtAuthenticationToken customerAuthentication() {

        return authentication(
                "CUSTOMER",
                "CUSTOMER",
                userId.toString(),
                false
        );
    }

    private JwtAuthenticationToken authentication(
            String context,
            String role,
            String subject,
            boolean includeTenant
    ) {

        var builder = Jwt.withTokenValue("test-token")
                .header("alg", "RS256")
                .subject(subject)
                .issuedAt(NOW)
                .expiresAt(NOW.plusSeconds(600))
                .claim("context", context)
                .claim("role", role);

        if (includeTenant) {

            builder.claim(
                    "tenant_id",
                    UUID.randomUUID().toString()
            );
        }

        return new JwtAuthenticationToken(
                builder.build(),
                List.of()
        );
    }
}
