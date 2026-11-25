package com.spaflow.customer.adapter.out.notification.email;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OtpEmailTemplateTest {

    private final OtpEmailTemplate template =
            new OtpEmailTemplate();

    @Test
    void shouldGenerateSubject() {

        assertThat(template.subject())
                .isEqualTo("SpaFlow - Código de verificação");
    }

    @Test
    void shouldIncludeOtpAndSecurityInstructions() {

        String body = template.body("123456");

        assertThat(body)
                .contains("123456")
                .contains("SpaFlow")
                .contains("Não compartilhe")
                .contains("ignore esta mensagem");
    }

    @Test
    void shouldPreserveLeadingZeros() {

        assertThat(template.body("000123"))
                .contains("000123");
    }

    @Test
    void shouldRejectInvalidOtp() {

        assertThatThrownBy(
                () -> template.body("12345")
        ).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldRejectNullOtp() {

        assertThatThrownBy(
                () -> template.body(null)
        ).isInstanceOf(IllegalArgumentException.class);
    }
}
