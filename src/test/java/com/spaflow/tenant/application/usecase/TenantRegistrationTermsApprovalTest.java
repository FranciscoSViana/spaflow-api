package com.spaflow.tenant.application.usecase;

import com.spaflow.notification.application.port.out.NotificationPayloadCryptoPort;
import com.spaflow.tenant.application.port.in.TenantRegistrationUseCase;
import com.spaflow.tenant.application.port.out.TenantRegistrationOutboxPort;
import com.spaflow.tenant.application.port.out.TenantRegistrationRepositoryPort;
import com.spaflow.tenant.domain.model.TenantRegistrationData;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.mock.env.MockEnvironment;

import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class TenantRegistrationTermsApprovalTest {

    private static final String OPEN_PROPERTY =
            "SPAFLOW_TENANT_REGISTRATION_OPEN";

    private static final String APPROVED_VERSION_PROPERTY =
            "SPAFLOW_TENANT_REGISTRATION_APPROVED_TERMS_VERSION";

    @ParameterizedTest(
            name = "[{index}] profile={0}, open={1}, version={2}, approved={3}"
    )
    @MethodSource("registrationAvailabilityScenarios")
    void shouldRespectRegistrationTermsApproval(
            String profile,
            Boolean configuredOpen,
            String currentVersion,
            String approvedVersion,
            boolean expectedOpen
    ) {

        MockEnvironment environment =
                new MockEnvironment();

        environment.setActiveProfiles(profile);

        if (configuredOpen != null) {

            environment.setProperty(
                    OPEN_PROPERTY,
                    configuredOpen.toString()
            );
        }

        if (approvedVersion != null) {

            environment.setProperty(
                    APPROVED_VERSION_PROPERTY,
                    approvedVersion
            );
        }

        TenantRegistrationApplicationService service =
                createService(
                        environment,
                        currentVersion
                );

        TenantRegistrationUseCase.RegistrationAvailability result =
                service.availability();

        assertEquals(
                expectedOpen,
                result.open()
        );

        assertEquals(
                currentVersion,
                result.termsVersion()
        );
    }

    private static Stream<Arguments>
    registrationAvailabilityScenarios() {

        return Stream.of(

                // Producao fechada por padrao.
                Arguments.of(
                        "prod", null, "v2", null, false
                ),

                // Abertura explicita sem aprovacao.
                Arguments.of(
                        "prod", true, "v2", null, false
                ),

                // Versao juridica divergente.
                Arguments.of(
                        "prod", true, "v2", "v3", false
                ),

                // Versao antiga nao autorizada.
                Arguments.of(
                        "prod", true, "v1", "v1", false
                ),

                // Versao vigente expressamente aprovada.
                Arguments.of(
                        "prod", true, "v2", "v2", true
                ),

                // Encerramento administrativo.
                Arguments.of(
                        "prod", false, "v2", "v2", false
                ),

                // Versao aprovada vazia.
                Arguments.of(
                        "prod", true, "v2", "", false
                ),

                // Versao vigente vazia.
                Arguments.of(
                        "prod", true, "", "", false
                ),

                // Versao vigente nula.
                Arguments.of(
                        "prod", true, null, "v2", false
                ),

                // Perfil alternativo de producao.
                Arguments.of(
                        "production", true, "v2", null, false
                ),

                Arguments.of(
                        "production", true, "v2", "v2", true
                ),

                // Desenvolvimento preservado.
                Arguments.of(
                        "local", null, "v1", null, true
                ),

                Arguments.of(
                        "local", false, "v2", null, false
                ),

                Arguments.of(
                        "local", true, "v2", null, true
                )
        );
    }

    @Test
    void shouldRespectExplicitSpringPropertyPrecedence() {

        MockEnvironment environment =
                new MockEnvironment();

        environment.setActiveProfiles("prod");

        environment.setProperty(
                OPEN_PROPERTY,
                "true"
        );

        environment.setProperty(
                APPROVED_VERSION_PROPERTY,
                "v2"
        );

        environment.setProperty(
                "spaflow.tenant.registration.open",
                "false"
        );

        TenantRegistrationApplicationService service =
                createService(environment, "v2");

        assertEquals(
                false,
                service.availability().open()
        );
    }

    @Test
    void shouldRespectApprovedSpringPropertyPrecedence() {

        MockEnvironment environment =
                new MockEnvironment();

        environment.setActiveProfiles("prod");

        environment.setProperty(
                OPEN_PROPERTY,
                "true"
        );

        environment.setProperty(
                APPROVED_VERSION_PROPERTY,
                "v2"
        );

        environment.setProperty(
                "spaflow.tenant.registration.approved-terms-version",
                "v3"
        );

        TenantRegistrationApplicationService service =
                createService(environment, "v2");

        assertEquals(
                false,
                service.availability().open()
        );
    }

    @Test
    void shouldRejectRegistrationWithoutPersistenceWhenClosed() {

        MockEnvironment environment =
                new MockEnvironment();

        environment.setActiveProfiles("prod");

        environment.setProperty(
                OPEN_PROPERTY,
                "true"
        );

        TenantRegistrationRepositoryPort repository =
                mock(TenantRegistrationRepositoryPort.class);

        TenantRegistrationOutboxPort outbox =
                mock(TenantRegistrationOutboxPort.class);

        TenantRegistrationApplicationService service =
                new TenantRegistrationApplicationService(
                        repository,
                        outbox,
                        mock(TenantRegistrationTokenService.class),
                        mock(TenantRegistrationVerificationMailFactory.class),
                        mock(NotificationPayloadCryptoPort.class),
                        "v2",
                        true,
                        environment
                );

        TenantRegistrationData registrationData =
                mock(TenantRegistrationData.class);

        assertThrows(
                TenantRegistrationUseCase.RegistrationClosedException.class,
                () -> service.register(
                        UUID.randomUUID(),
                        registrationData,
                        true
                )
        );

        verifyNoInteractions(
                repository,
                outbox
        );
    }

    private static TenantRegistrationApplicationService createService(
            MockEnvironment environment,
            String currentVersion
    ) {

        return new TenantRegistrationApplicationService(
                mock(TenantRegistrationRepositoryPort.class),
                mock(TenantRegistrationOutboxPort.class),
                mock(TenantRegistrationTokenService.class),
                mock(TenantRegistrationVerificationMailFactory.class),
                mock(NotificationPayloadCryptoPort.class),
                currentVersion,
                true,
                environment
        );
    }
}