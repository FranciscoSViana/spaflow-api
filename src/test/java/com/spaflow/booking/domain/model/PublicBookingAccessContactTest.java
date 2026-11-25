package com.spaflow.booking.domain.model;

import com.spaflow.customer.domain.model.VerificationChannel;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PublicBookingAccessContactTest {

    @Test
    void shouldNormalizeEmail() {

        var contact = PublicBookingAccessContact.parse(
                "  CLIENTE@Example.com  "
        );

        assertThat(contact.channel())
                .isEqualTo(VerificationChannel.EMAIL);

        assertThat(contact.destination())
                .isEqualTo("cliente@example.com");
    }

    @Test
    void shouldNormalizePhone() {

        var contact = PublicBookingAccessContact.parse(
                " +5511999990000 "
        );

        assertThat(contact.channel())
                .isEqualTo(VerificationChannel.SMS);

        assertThat(contact.destination())
                .isEqualTo("+5511999990000");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
            " ",
            "cliente@",
            "cliente@example",
            "cliente @example.com",
            "11999990000",
            "(11) 99999-0000",
            "+011999990000",
            "+123"
    })
    void shouldRejectInvalidContact(String value) {

        assertThatThrownBy(() ->
                PublicBookingAccessContact.parse(value)
        ).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldRejectOversizedContact() {

        assertThatThrownBy(() ->
                PublicBookingAccessContact.parse(
                        "a".repeat(255)
                )
        ).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldRedactDestination() {

        var contact = PublicBookingAccessContact.parse(
                "cliente@example.com"
        );

        assertThat(contact.toString())
                .doesNotContain("cliente@example.com")
                .contains("REDACTED");
    }
}
