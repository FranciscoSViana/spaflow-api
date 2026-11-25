package com.spaflow.customer.adapter.out.notification.sms;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OtpSmsTemplateTest {

    private final OtpSmsTemplate template =
            new OtpSmsTemplate();

    @Test
    void shouldGenerateOtpMessage() {

        assertThat(template.body("123456"))

                .contains("SpaFlow")

                .contains("123456")

                .contains("Nao compartilhe");
    }

    @Test
    void shouldPreserveLeadingZeros() {

        assertThat(template.body("000123"))

                .contains("000123");
    }

    @Test
    void shouldKeepMessageWithinSingleSegment() {

        String message = template.body("123456");

        assertThat(message.length())
                .isLessThanOrEqualTo(160);

        assertThat(message)
                .matches("[a-zA-Z0-9: .]+");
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
