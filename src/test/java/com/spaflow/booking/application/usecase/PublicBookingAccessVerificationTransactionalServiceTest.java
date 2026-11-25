package com.spaflow.booking.application.usecase;

import com.spaflow.booking.application.port.out.PublicBookingAccessTokenRepositoryPort;
import com.spaflow.booking.application.port.out.PublicBookingAccessVerificationRepositoryPort;
import com.spaflow.booking.application.port.out.PublicBookingVerifiedContactRepositoryPort;
import com.spaflow.booking.application.port.out.PublicBookingVerifiedContactRepositoryPort.VerifiedContact;
import com.spaflow.booking.domain.model.PublicBookingAccessToken;
import com.spaflow.booking.domain.model.PublicBookingAccessVerification;
import com.spaflow.customer.application.port.out.OtpNotificationOutboxRepositoryPort;
import com.spaflow.customer.application.usecase.OtpCryptoService;
import com.spaflow.customer.application.usecase.OtpPayloadCryptoService;
import com.spaflow.customer.domain.model.VerificationChannel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PublicBookingAccessVerificationTransactionalServiceTest {

    private static final Instant NOW =
            Instant.parse("2026-11-25T18:00:00Z");

    private static final UUID TENANT_ID =
            UUID.randomUUID();

    private static final UUID BOOKING_ID =
            UUID.randomUUID();

    private static final UUID VERIFICATION_ID =
            UUID.randomUUID();

    private static final String CODE = "123456";

    private static final String CODE_HASH = "a".repeat(64);

    private static final String TOKEN = "A".repeat(43);

    private static final String TOKEN_HASH = "b".repeat(64);

    private static final String EMAIL =
            "cliente@example.test";

    @Mock
    private PublicBookingAccessVerificationRepositoryPort
            verifications;

    @Mock
    private PublicBookingVerifiedContactRepositoryPort contacts;

    @Mock
    private MatchPublicBookingVerifiedContactUseCase matchContact;

    @Mock
    private PublicBookingAccessTokenRepositoryPort tokens;

    @Mock
    private OtpNotificationOutboxRepositoryPort outbox;

    @Mock
    private OtpCryptoService otpCrypto;

    @Mock
    private OtpPayloadCryptoService payloadCrypto;

    @Mock
    private PublicBookingAccessTokenCryptoService tokenCrypto;

    private PublicBookingAccessVerificationTransactionalService
            service;

    @BeforeEach
    void setUp() {

        service =
                new PublicBookingAccessVerificationTransactionalService(
                        verifications,
                        contacts,
                        matchContact,
                        tokens,
                        outbox,
                        otpCrypto,
                        payloadCrypto,
                        tokenCrypto,
                        Clock.fixed(NOW, ZoneOffset.UTC),
                        Duration.ofMinutes(5),
                        Duration.ofMinutes(30),
                        Duration.ofSeconds(60)
                );
    }

    @Test
    void shouldCreateChallengeAndEnqueueEncryptedOtp() {

        VerifiedContact contact = contact();

        when(matchContact.execute(
                TENANT_ID,
                BOOKING_ID,
                EMAIL
        )).thenReturn(Optional.of(contact));

        when(otpCrypto.generateCode())
                .thenReturn(CODE);

        when(otpCrypto.hashCode(
                eq(TENANT_ID),
                any(UUID.class),
                eq("EMAIL"),
                eq(CODE)
        )).thenReturn(CODE_HASH);

        stubEncryption();

        var result = service.start(
                TENANT_ID,
                BOOKING_ID,
                EMAIL
        );

        assertThat(result.verificationId()).isNotNull();

        assertThat(result.expiresAt())
                .isEqualTo(NOW.plusSeconds(300));

        verify(verifications).create(
                result.verificationId(),
                contact,
                CODE_HASH,
                NOW,
                result.expiresAt()
        );

        verify(payloadCrypto).encrypt(
                eq(TENANT_ID),
                any(UUID.class),
                eq(CODE + "\n" + EMAIL)
        );

        verify(outbox).enqueue(
                any(UUID.class),
                eq(TENANT_ID),
                eq(result.verificationId()),
                eq(VerificationChannel.EMAIL),
                eq("encrypted-payload"),
                eq("v1"),
                eq(result.expiresAt())
        );

        verifyNoInteractions(tokens);
    }

    @Test
    void shouldReturnGenericResponseForUnmatchedContact() {

        when(matchContact.execute(
                TENANT_ID,
                BOOKING_ID,
                "wrong@example.test"
        )).thenReturn(Optional.empty());

        var result = service.start(
                TENANT_ID,
                BOOKING_ID,
                "wrong@example.test"
        );

        assertThat(result.verificationId()).isNotNull();

        assertThat(result.expiresAt())
                .isEqualTo(NOW.plusSeconds(300));

        verifyNoInteractions(
                verifications,
                outbox,
                otpCrypto,
                tokens
        );
    }

    @Test
    void shouldIssueAccessTokenForValidOtp() {

        stubActiveVerification();

        stubValidCode();

        when(verifications.markVerifiedAndConsumed(
                TENANT_ID,
                BOOKING_ID,
                VERIFICATION_ID,
                NOW
        )).thenReturn(true);

        var result = service.verify(
                TENANT_ID,
                BOOKING_ID,
                VERIFICATION_ID,
                CODE
        );

        assertThat(result.verified()).isTrue();

        assertThat(result.accessToken())
                .isEqualTo(TOKEN);

        assertThat(result.expiresAt())
                .isEqualTo(NOW.plusSeconds(1800));

        ArgumentCaptor<PublicBookingAccessToken> captor =
                ArgumentCaptor.forClass(
                        PublicBookingAccessToken.class
                );

        verify(tokens).save(captor.capture());

        PublicBookingAccessToken persisted =
                captor.getValue();

        assertThat(persisted.tenantId())
                .isEqualTo(TENANT_ID);

        assertThat(persisted.bookingId())
                .isEqualTo(BOOKING_ID);

        assertThat(persisted.tokenHash())
                .isEqualTo(TOKEN_HASH)
                .isNotEqualTo(TOKEN);

        verify(outbox).cancelPending(
                TENANT_ID,
                VERIFICATION_ID
        );
    }

    @Test
    void shouldRegisterFailedAttemptForInvalidCode() {

        stubActiveVerification();

        when(otpCrypto.matchesCode(
                TENANT_ID,
                VERIFICATION_ID,
                "EMAIL",
                "000000",
                CODE_HASH
        )).thenReturn(false);

        var result = service.verify(
                TENANT_ID,
                BOOKING_ID,
                VERIFICATION_ID,
                "000000"
        );

        assertThat(result.verified()).isFalse();

        assertThat(result.accessToken()).isNull();

        verify(verifications).registerFailedAttempt(
                TENANT_ID,
                BOOKING_ID,
                VERIFICATION_ID,
                NOW
        );

        verifyNoInteractions(tokens, tokenCrypto, outbox);
    }

    @Test
    void shouldRejectUnknownVerification() {

        when(verifications.findForUpdate(
                TENANT_ID,
                BOOKING_ID,
                VERIFICATION_ID
        )).thenReturn(Optional.empty());

        var result = service.verify(
                TENANT_ID,
                BOOKING_ID,
                VERIFICATION_ID,
                CODE
        );

        assertThat(result.verified()).isFalse();

        verifyNoInteractions(
                otpCrypto,
                tokenCrypto,
                tokens,
                outbox
        );
    }

    @Test
    void shouldRejectExpiredVerification() {

        stubVerification(
                verification(
                        0,
                        0,
                        NOW.minusSeconds(1),
                        NOW.minusSeconds(120),
                        null
                )
        );

        var result = service.verify(
                TENANT_ID,
                BOOKING_ID,
                VERIFICATION_ID,
                CODE
        );

        assertThat(result.verified()).isFalse();

        verifyNoInteractions(otpCrypto, tokens);
    }

    @Test
    void shouldRejectVerificationWithMaximumAttempts() {

        stubVerification(
                verification(
                        5,
                        0,
                        NOW.plusSeconds(300),
                        NOW.minusSeconds(120),
                        null
                )
        );

        var result = service.verify(
                TENANT_ID,
                BOOKING_ID,
                VERIFICATION_ID,
                CODE
        );

        assertThat(result.verified()).isFalse();

        verifyNoInteractions(otpCrypto, tokens);
    }

    @Test
    void shouldRejectConsumedVerification() {

        stubVerification(
                verification(
                        0,
                        0,
                        NOW.plusSeconds(300),
                        NOW.minusSeconds(120),
                        NOW.minusSeconds(10)
                )
        );

        var result = service.verify(
                TENANT_ID,
                BOOKING_ID,
                VERIFICATION_ID,
                CODE
        );

        assertThat(result.verified()).isFalse();

        verifyNoInteractions(otpCrypto, tokens);
    }

    @Test
    void shouldNotPersistTokenWhenConsumptionFails() {

        stubActiveVerification();

        stubValidCode();

        when(verifications.markVerifiedAndConsumed(
                TENANT_ID,
                BOOKING_ID,
                VERIFICATION_ID,
                NOW
        )).thenReturn(false);

        var result = service.verify(
                TENANT_ID,
                BOOKING_ID,
                VERIFICATION_ID,
                CODE
        );

        assertThat(result.verified()).isFalse();

        verifyNoInteractions(tokens, outbox);
    }

    @Test
    void shouldPropagateTokenPersistenceFailure() {

        stubActiveVerification();

        stubValidCode();

        when(verifications.markVerifiedAndConsumed(
                TENANT_ID,
                BOOKING_ID,
                VERIFICATION_ID,
                NOW
        )).thenReturn(true);

        doThrow(new IllegalStateException(
                "Persistence failure"
        )).when(tokens).save(any());

        assertThatThrownBy(() ->
                service.verify(
                        TENANT_ID,
                        BOOKING_ID,
                        VERIFICATION_ID,
                        CODE
                )
        ).isInstanceOf(IllegalStateException.class);

        verifyNoInteractions(outbox);
    }

    @Test
    void shouldResendUsingOriginalVerifiedContact() {

        stubActiveVerification();

        when(contacts.find(
                TENANT_ID,
                BOOKING_ID
        )).thenReturn(Optional.of(contact()));

        when(otpCrypto.generateCode())
                .thenReturn("654321");

        when(otpCrypto.hashCode(
                TENANT_ID,
                VERIFICATION_ID,
                "EMAIL",
                "654321"
        )).thenReturn("c".repeat(64));

        when(verifications.replaceCode(
                TENANT_ID,
                BOOKING_ID,
                VERIFICATION_ID,
                "c".repeat(64),
                NOW.plusSeconds(300),
                NOW,
                NOW.minusSeconds(60)
        )).thenReturn(true);

        stubEncryption();

        boolean result = service.resend(
                TENANT_ID,
                BOOKING_ID,
                VERIFICATION_ID
        );

        assertThat(result).isTrue();

        verify(outbox).cancelPending(
                TENANT_ID,
                VERIFICATION_ID
        );

        verify(payloadCrypto).encrypt(
                eq(TENANT_ID),
                any(UUID.class),
                eq("654321\n" + EMAIL)
        );

        verify(outbox).enqueue(
                any(UUID.class),
                eq(TENANT_ID),
                eq(VERIFICATION_ID),
                eq(VerificationChannel.EMAIL),
                eq("encrypted-payload"),
                eq("v1"),
                eq(NOW.plusSeconds(300))
        );
    }

    @Test
    void shouldRejectResendBeforeCooldown() {

        stubVerification(
                verification(
                        0,
                        0,
                        NOW.plusSeconds(300),
                        NOW.minusSeconds(59),
                        null
                )
        );

        assertThat(service.resend(
                TENANT_ID,
                BOOKING_ID,
                VERIFICATION_ID
        )).isFalse();

        verifyNoInteractions(contacts, otpCrypto, outbox);
    }

    @Test
    void shouldRejectResendAfterMaximumResends() {

        stubVerification(
                verification(
                        0,
                        3,
                        NOW.plusSeconds(300),
                        NOW.minusSeconds(120),
                        null
                )
        );

        assertThat(service.resend(
                TENANT_ID,
                BOOKING_ID,
                VERIFICATION_ID
        )).isFalse();

        verifyNoInteractions(contacts, otpCrypto, outbox);
    }

    @Test
    void shouldRejectResendWhenOriginalContactIsMissing() {

        stubActiveVerification();

        when(contacts.find(
                TENANT_ID,
                BOOKING_ID
        )).thenReturn(Optional.empty());

        assertThat(service.resend(
                TENANT_ID,
                BOOKING_ID,
                VERIFICATION_ID
        )).isFalse();

        verifyNoInteractions(otpCrypto, outbox);
    }

    @Test
    void shouldNotExposeRawAccessTokenInToString() {

        var result =
                new PublicBookingAccessVerificationTransactionalService
                        .VerifyResult(
                        true,
                        TOKEN,
                        NOW.plusSeconds(1800)
                );

        assertThat(result.toString())
                .doesNotContain(TOKEN)
                .contains("[REDACTED]");
    }

    private VerifiedContact contact() {

        return new VerifiedContact(
                TENANT_ID,
                BOOKING_ID,
                UUID.randomUUID(),
                "Cliente Teste",
                EMAIL,
                "+5511999999999",
                VerificationChannel.EMAIL
        );
    }

    private void stubEncryption() {

        when(payloadCrypto.encrypt(
                eq(TENANT_ID),
                any(UUID.class),
                anyString()
        )).thenReturn("encrypted-payload");

        when(payloadCrypto.keyVersion())
                .thenReturn("v1");
    }

    private void stubActiveVerification() {

        stubVerification(
                verification(
                        0,
                        0,
                        NOW.plusSeconds(300),
                        NOW.minusSeconds(120),
                        null
                )
        );
    }

    private void stubVerification(
            PublicBookingAccessVerification verification
    ) {

        when(verifications.findForUpdate(
                TENANT_ID,
                BOOKING_ID,
                VERIFICATION_ID
        )).thenReturn(Optional.of(verification));
    }

    private void stubValidCode() {

        when(otpCrypto.matchesCode(
                TENANT_ID,
                VERIFICATION_ID,
                "EMAIL",
                CODE,
                CODE_HASH
        )).thenReturn(true);

        when(tokenCrypto.generateToken())
                .thenReturn(TOKEN);

        when(tokenCrypto.hashToken(TOKEN))
                .thenReturn(TOKEN_HASH);
    }

    private PublicBookingAccessVerification verification(
            int attempts,
            int resends,
            Instant expiresAt,
            Instant lastSentAt,
            Instant consumedAt
    ) {

        return new PublicBookingAccessVerification(
                VERIFICATION_ID,
                TENANT_ID,
                BOOKING_ID,
                VerificationChannel.EMAIL,
                CODE_HASH,
                attempts,
                resends,
                NOW.minusSeconds(600),
                expiresAt,
                lastSentAt,
                consumedAt,
                consumedAt
        );
    }
}
