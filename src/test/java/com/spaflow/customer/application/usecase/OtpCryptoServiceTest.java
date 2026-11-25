package com.spaflow.customer.application.usecase;

import org.junit.jupiter.api.Test;

import java.util.Base64;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class OtpCryptoServiceTest {

    private final OtpCryptoService service =
            new OtpCryptoService(
                    Base64.getEncoder().encodeToString(
                            new byte[32]
                    )
            );

    @Test
    void shouldGenerateSixDigitCode() {
        String code = service.generateCode();

        assertTrue(code.matches("\\d{6}"));
    }

    @Test
    void shouldValidateCorrectCode() {
        UUID tenantId = UUID.randomUUID();
        UUID verificationId = UUID.randomUUID();

        String code = "123456";

        String hash = service.hashCode(
                tenantId,
                verificationId,
                "EMAIL",
                code
        );

        assertTrue(service.matchesCode(
                tenantId,
                verificationId,
                "EMAIL",
                code,
                hash
        ));

        assertFalse(service.matchesCode(
                tenantId,
                verificationId,
                "EMAIL",
                "654321",
                hash
        ));
    }

    @Test
    void shouldRejectCodeFromDifferentTenant() {
        UUID tenantId = UUID.randomUUID();
        UUID otherTenantId = UUID.randomUUID();
        UUID verificationId = UUID.randomUUID();

        String hash = service.hashCode(
                tenantId,
                verificationId,
                "SMS",
                "123456"
        );

        assertFalse(service.matchesCode(
                otherTenantId,
                verificationId,
                "SMS",
                "123456",
                hash
        ));
    }

    @Test
    void shouldGenerateDistinctTokens() {
        String first = service.generateToken();
        String second = service.generateToken();

        assertNotEquals(first, second);
        assertEquals(64, service.hashToken(first).length());
    }
}
