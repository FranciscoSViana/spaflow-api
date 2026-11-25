package com.spaflow.customer.application.usecase;

import com.spaflow.customer.application.port.out.CustomerVerificationRepositoryPort;
import com.spaflow.customer.domain.model.VerificationChannel;
import com.spaflow.tenant.application.usecase.FindPublicTenantUseCase;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PublicCustomerVerificationRateLimitTest {

    private static final String SLUG = "spa-teste";

    private static final UUID TENANT_ID =
            UUID.randomUUID();

    private static final UUID VERIFICATION_ID =
            UUID.randomUUID();

    private static final String EMAIL =
            "cliente@example.com";

    private static final String PHONE =
            "+5511999999999";

    @Mock(answer = org.mockito.Answers.RETURNS_DEEP_STUBS)
    private FindPublicTenantUseCase tenantFinder;

    @Mock
    private CustomerVerificationRepositoryPort repository;

    @Mock
    private PublicOtpRateLimitService rateLimit;

    @Mock
    private CustomerVerificationTransactionalService transactionalService;

    @InjectMocks
    private PublicCustomerVerificationService service;

    private void configureTenant() {

        when(tenantFinder.execute(SLUG).id())
                .thenReturn(TENANT_ID);
    }

    private PublicCustomerVerificationService.StartCommand command(
            VerificationChannel channel
    ) {

        return new PublicCustomerVerificationService.StartCommand(
                " Cliente Teste ",
                " CLIENTE@EXAMPLE.COM ",
                PHONE,
                channel
        );
    }

    private CustomerVerificationRepositoryPort.Verification verification(
            VerificationChannel channel
    ) {

        Instant now = Instant.now();

        return new CustomerVerificationRepositoryPort.Verification(
                VERIFICATION_ID,
                TENANT_ID,
                "Cliente Teste",
                EMAIL,
                PHONE,
                channel,
                "a".repeat(64),
                null,
                0,
                0,
                now.plusSeconds(300),
                now.minusSeconds(120),
                null,
                null,
                null
        );
    }

    // CT01 — Normalizar e-mail antes de consumir a cota

    @Test
    void shouldNormalizeEmailBeforeEnforcingRateLimit() {

        configureTenant();

        var expected =
                new PublicCustomerVerificationService.StartResult(
                        VERIFICATION_ID,
                        VerificationChannel.EMAIL,
                        Instant.now().plusSeconds(300)
                );

        when(transactionalService.start(
                TENANT_ID,
                "Cliente Teste",
                EMAIL,
                PHONE,
                VerificationChannel.EMAIL
        )).thenReturn(expected);

        var result = service.start(
                SLUG,
                command(VerificationChannel.EMAIL)
        );

        assertEquals(expected, result);

        var order = inOrder(
                rateLimit,
                transactionalService
        );

        order.verify(rateLimit).enforceSend(
                TENANT_ID,
                VerificationChannel.EMAIL,
                EMAIL
        );

        order.verify(transactionalService).start(
                TENANT_ID,
                "Cliente Teste",
                EMAIL,
                PHONE,
                VerificationChannel.EMAIL
        );
    }

    // CT02 — Utilizar telefone quando o canal for SMS

    @Test
    void shouldEnforceSmsDestination() {

        configureTenant();

        service.start(
                SLUG,
                command(VerificationChannel.SMS)
        );

        verify(rateLimit).enforceSend(
                TENANT_ID,
                VerificationChannel.SMS,
                PHONE
        );

        verify(transactionalService).start(
                TENANT_ID,
                "Cliente Teste",
                EMAIL,
                PHONE,
                VerificationChannel.SMS
        );
    }

    // CT03 — Falha no limitador impede criação do OTP

    @Test
    void shouldNotStartWhenRateLimitFails() {

        configureTenant();

        doThrow(new IllegalStateException("Rate limit denied"))
                .when(rateLimit)
                .enforceSend(
                        TENANT_ID,
                        VerificationChannel.EMAIL,
                        EMAIL
                );

        assertThrows(
                IllegalStateException.class,
                () -> service.start(
                        SLUG,
                        command(VerificationChannel.EMAIL)
                )
        );

        verifyNoInteractions(transactionalService);
        verifyNoInteractions(repository);
    }

    // CT04 — Dados inválidos não consomem cota por destinatário

    @Test
    void shouldNotConsumeDestinationQuotaForInvalidEmail() {

        configureTenant();

        var invalid =
                new PublicCustomerVerificationService.StartCommand(
                        "Cliente Teste",
                        "invalid-email",
                        PHONE,
                        VerificationChannel.EMAIL
                );

        assertThrows(
                org.springframework.web.server.ResponseStatusException.class,
                () -> service.start(SLUG, invalid)
        );

        verifyNoInteractions(rateLimit);
        verifyNoInteractions(transactionalService);
    }

    // CT05 — Verificar limite antes da transação

    @Test
    void shouldEnforceVerifyBeforeTransactionalOperation() {

        configureTenant();

        var expected =
                PublicCustomerVerificationService.VerifyResult.invalid();

        when(transactionalService.verify(
                TENANT_ID,
                VERIFICATION_ID,
                "123456"
        )).thenReturn(expected);

        var result = service.verify(
                SLUG,
                VERIFICATION_ID,
                "123456"
        );

        assertEquals(expected, result);

        var order = inOrder(
                rateLimit,
                transactionalService
        );

        order.verify(rateLimit).enforceVerify(
                TENANT_ID,
                VERIFICATION_ID
        );

        order.verify(transactionalService).verify(
                TENANT_ID,
                VERIFICATION_ID,
                "123456"
        );
    }

    // CT06 — Falha no limite impede validação do código

    @Test
    void shouldNotVerifyWhenRateLimitFails() {

        configureTenant();

        doThrow(new IllegalStateException("Rate limit denied"))
                .when(rateLimit)
                .enforceVerify(
                        TENANT_ID,
                        VERIFICATION_ID
                );

        assertThrows(
                IllegalStateException.class,
                () -> service.verify(
                        SLUG,
                        VERIFICATION_ID,
                        "123456"
                )
        );

        verifyNoInteractions(transactionalService);
        verifyNoInteractions(repository);
    }

    // CT07 — Reenvio utiliza destinatário persistido

    @Test
    void shouldEnforcePersistedDestinationBeforeResend() {

        configureTenant();

        var verification = verification(
                VerificationChannel.EMAIL
        );

        when(repository.find(
                TENANT_ID,
                VERIFICATION_ID
        )).thenReturn(Optional.of(verification));

        when(transactionalService.canResend(
                eq(verification),
                any(Instant.class)
        )).thenReturn(true);

        when(transactionalService.resend(
                TENANT_ID,
                VERIFICATION_ID
        )).thenReturn(true);

        assertTrue(
                service.resend(
                        SLUG,
                        VERIFICATION_ID
                )
        );

        var order = inOrder(
                rateLimit,
                repository,
                transactionalService
        );

        order.verify(rateLimit).enforceResend(
                TENANT_ID,
                VERIFICATION_ID
        );

        order.verify(repository).find(
                TENANT_ID,
                VERIFICATION_ID
        );

        order.verify(transactionalService).canResend(
                eq(verification),
                any(Instant.class)
        );

        order.verify(rateLimit).enforceSend(
                TENANT_ID,
                VerificationChannel.EMAIL,
                EMAIL
        );

        order.verify(transactionalService).resend(
                TENANT_ID,
                VERIFICATION_ID
        );
    }

    // CT08 — Desafio inexistente não consome cota de envio

    @Test
    void shouldNotConsumeSendQuotaForUnknownChallenge() {

        configureTenant();

        when(repository.find(
                TENANT_ID,
                VERIFICATION_ID
        )).thenReturn(Optional.empty());

        assertFalse(
                service.resend(
                        SLUG,
                        VERIFICATION_ID
                )
        );

        verify(rateLimit).enforceResend(
                TENANT_ID,
                VERIFICATION_ID
        );

        verify(rateLimit, never()).enforceSend(
                any(),
                any(),
                anyString()
        );

        verifyNoInteractions(transactionalService);
    }

    // CT09 — Reenvio inelegível não consome cota de envio

    @Test
    void shouldNotConsumeSendQuotaWhenResendIsNotEligible() {

        configureTenant();

        var verification = verification(
                VerificationChannel.SMS
        );

        when(repository.find(
                TENANT_ID,
                VERIFICATION_ID
        )).thenReturn(Optional.of(verification));

        when(transactionalService.canResend(
                eq(verification),
                any(Instant.class)
        )).thenReturn(false);

        assertFalse(
                service.resend(
                        SLUG,
                        VERIFICATION_ID
                )
        );

        verify(rateLimit, never()).enforceSend(
                any(),
                any(),
                anyString()
        );

        verify(transactionalService, never()).resend(
                any(),
                any()
        );
    }

    // CT10 — Limite por destinatário impede reenvio

    @Test
    void shouldNotResendWhenDestinationRateLimitFails() {

        configureTenant();

        var verification = verification(
                VerificationChannel.SMS
        );

        when(repository.find(
                TENANT_ID,
                VERIFICATION_ID
        )).thenReturn(Optional.of(verification));

        when(transactionalService.canResend(
                eq(verification),
                any(Instant.class)
        )).thenReturn(true);

        doThrow(new IllegalStateException("Rate limit denied"))
                .when(rateLimit)
                .enforceSend(
                        TENANT_ID,
                        VerificationChannel.SMS,
                        PHONE
                );

        assertThrows(
                IllegalStateException.class,
                () -> service.resend(
                        SLUG,
                        VERIFICATION_ID
                )
        );

        verify(transactionalService, never()).resend(
                any(),
                any()
        );
    }

    // CT11 — Limite do desafio impede consulta preliminar

    @Test
    void shouldNotReadChallengeWhenResendRateLimitFails() {

        configureTenant();

        doThrow(new IllegalStateException("Rate limit denied"))
                .when(rateLimit)
                .enforceResend(
                        TENANT_ID,
                        VERIFICATION_ID
                );

        assertThrows(
                IllegalStateException.class,
                () -> service.resend(
                        SLUG,
                        VERIFICATION_ID
                )
        );

        verifyNoInteractions(repository);
        verifyNoInteractions(transactionalService);
    }
}
