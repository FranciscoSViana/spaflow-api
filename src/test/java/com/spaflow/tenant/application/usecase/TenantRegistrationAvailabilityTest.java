package com.spaflow.tenant.application.usecase;

import com.spaflow.notification.application.port.out.NotificationPayloadCryptoPort;
import com.spaflow.tenant.application.port.in.TenantRegistrationUseCase;
import com.spaflow.tenant.application.port.out.TenantRegistrationOutboxPort;
import com.spaflow.tenant.application.port.out.TenantRegistrationRepositoryPort;
import com.spaflow.tenant.domain.model.TenantRegistrationData;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TenantRegistrationAvailabilityTest {

    private static final String CURRENT_VERSION = "v2";

    private final TenantRegistrationRepositoryPort repository =
            mock(TenantRegistrationRepositoryPort.class);

    private final TenantRegistrationOutboxPort outbox =
            mock(TenantRegistrationOutboxPort.class);

    private final TenantRegistrationTokenService tokens =
            mock(TenantRegistrationTokenService.class);

    private final TenantRegistrationVerificationMailFactory mailFactory =
            mock(TenantRegistrationVerificationMailFactory.class);

    private final NotificationPayloadCryptoPort crypto =
            mock(NotificationPayloadCryptoPort.class);

    @Test
    void shouldOpenRegistrationByDefaultOutsideProduction() {

        for (String profile : new String[]{"local", "dev", "test"}) {

            var environment = new MockEnvironment();

            environment.setActiveProfiles(profile);

            var service = createService(environment);

            assertTrue(service.availability().open());

            assertEquals(
                    CURRENT_VERSION,
                    service.availability().termsVersion()
            );
        }
    }

    @Test
    void shouldCloseRegistrationByDefaultInProduction() {

        for (String profile : new String[]{"prod", "production"}) {

            var environment = new MockEnvironment();

            environment.setActiveProfiles(profile);

            assertFalse(
                    createService(environment)
                            .availability()
                            .open()
            );
        }
    }

    @Test
    void shouldOpenProductionWhenExplicitlyConfiguredAndApproved() {

        var environment = productionEnvironment()

                .withProperty(
                        "SPAFLOW_TENANT_REGISTRATION_OPEN",
                        "true"
                )

                .withProperty(
                        "SPAFLOW_TENANT_REGISTRATION_APPROVED_TERMS_VERSION",
                        CURRENT_VERSION
                );

        assertTrue(
                createService(environment)
                        .availability()
                        .open()
        );
    }

    @Test
    void shouldOpenProductionWithApplicationProperties() {

        var environment = productionEnvironment()

                .withProperty(
                        "spaflow.tenant.registration.open",
                        "true"
                )

                .withProperty(
                        "spaflow.tenant.registration.approved-terms-version",
                        CURRENT_VERSION
                );

        assertTrue(
                createService(environment)
                        .availability()
                        .open()
        );
    }

    @Test
    void shouldNotOpenProductionWithoutApprovedTerms() {

        var environment = productionEnvironment()
                .withProperty(
                        "SPAFLOW_TENANT_REGISTRATION_OPEN",
                        "true"
                );

        assertFalse(
                createService(environment)
                        .availability()
                        .open()
        );
    }

    @Test
    void shouldNotOpenProductionWhenApprovedTermsDiffer() {

        var environment = productionEnvironment()

                .withProperty(
                        "SPAFLOW_TENANT_REGISTRATION_OPEN",
                        "true"
                )

                .withProperty(
                        "SPAFLOW_TENANT_REGISTRATION_APPROVED_TERMS_VERSION",
                        "v3"
                );

        assertFalse(
                createService(environment)
                        .availability()
                        .open()
        );
    }

    @Test
    void shouldNeverOpenProductionWithLegacyTermsVersion() {

        var environment = productionEnvironment()

                .withProperty(
                        "SPAFLOW_TENANT_REGISTRATION_OPEN",
                        "true"
                )

                .withProperty(
                        "SPAFLOW_TENANT_REGISTRATION_APPROVED_TERMS_VERSION",
                        "v1"
                );

        assertFalse(
                createService(environment, "v1")
                        .availability()
                        .open()
        );
    }

    @Test
    void shouldRemainClosedEvenWhenTermsAreApproved() {

        var environment = productionEnvironment()

                .withProperty(
                        "SPAFLOW_TENANT_REGISTRATION_OPEN",
                        "false"
                )

                .withProperty(
                        "SPAFLOW_TENANT_REGISTRATION_APPROVED_TERMS_VERSION",
                        CURRENT_VERSION
                );

        assertFalse(
                createService(environment)
                        .availability()
                        .open()
        );
    }

    @Test
    void shouldAllowExplicitClosingOutsideProduction() {

        var environment = new MockEnvironment()
                .withProperty(
                        "spaflow.tenant.registration.open",
                        "false"
                );

        assertFalse(
                createService(environment)
                        .availability()
                        .open()
        );
    }

    @Test
    void shouldRespectExplicitApplicationProperty() {

        var environment = new MockEnvironment()

                .withProperty(
                        "spaflow.tenant.registration.open",
                        "false"
                )

                .withProperty(
                        "SPAFLOW_TENANT_REGISTRATION_OPEN",
                        "true"
                );

        assertFalse(
                createService(environment)
                        .availability()
                        .open()
        );
    }

    @Test
    void shouldRejectRegistrationWithoutPersistenceWhenClosed() {

        var service = createService(
                productionEnvironment()
        );

        var data = mock(TenantRegistrationData.class);

        assertThrows(
                TenantRegistrationUseCase
                        .RegistrationClosedException.class,
                () -> service.register(
                        UUID.randomUUID(),
                        data,
                        true
                )
        );

        verifyNoInteractions(
                repository,
                outbox,
                tokens,
                mailFactory,
                crypto
        );
    }

    @Test
    void shouldRejectObsoleteTermsWithoutPersistence() {

        var service = createService(
                new MockEnvironment()
        );

        var data = mock(TenantRegistrationData.class);

        when(data.termsVersion())
                .thenReturn("v1");

        assertThrows(
                IllegalArgumentException.class,
                () -> service.register(
                        UUID.randomUUID(),
                        data,
                        true
                )
        );

        verifyNoInteractions(
                repository,
                outbox,
                tokens,
                mailFactory,
                crypto
        );
    }

    @Test
    void shouldContinueEmailVerificationWhenClosed() {

        var service = createService(
                productionEnvironment()
        );

        String rawToken = "a".repeat(43);

        when(tokens.hash(rawToken))
                .thenReturn("test-token-hash");

        when(repository.findRegistrationIdByTokenHash(
                "test-token-hash"
        )).thenReturn(Optional.empty());

        assertFalse(service.verifyEmail(rawToken));

        verify(repository)
                .findRegistrationIdByTokenHash(
                        "test-token-hash"
                );
    }

    @Test
    void shouldContinueVerificationResendWhenClosed() {

        var service = createService(
                productionEnvironment()
        );

        UUID registrationId = UUID.randomUUID();

        when(repository.findByIdForUpdate(registrationId))
                .thenReturn(Optional.empty());

        assertDoesNotThrow(
                () -> service.resendVerification(
                        registrationId,
                        "owner@example.com"
                )
        );

        verify(repository)
                .findByIdForUpdate(registrationId);
    }

    private MockEnvironment productionEnvironment() {

        var environment = new MockEnvironment();

        environment.setActiveProfiles("prod");

        return environment;
    }

    private TenantRegistrationApplicationService createService(
            MockEnvironment environment
    ) {

        return createService(
                environment,
                CURRENT_VERSION
        );
    }

    private TenantRegistrationApplicationService createService(
            MockEnvironment environment,
            String version
    ) {

        return new TenantRegistrationApplicationService(
                repository,
                outbox,
                tokens,
                mailFactory,
                crypto,
                version,
                true,
                environment
        );
    }
}
