package com.spaflow.notification.domain;

import com.spaflow.notification.domain.exception.NotificationDomainException;
import com.spaflow.notification.domain.model.NotificationChannel;
import com.spaflow.notification.domain.model.NotificationEventType;
import com.spaflow.notification.domain.model.NotificationPreference;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class NotificationPreferenceTest {

    private static final Instant NOW = Instant.parse("2026-12-07T15:00:00Z");

    private final UUID tenantId = UUID.randomUUID();

    @Test
    void shouldCreateDisabledPreference() {

        var preference = NotificationPreference.create(
                tenantId,
                NotificationEventType.BOOKING_CONFIRMED,
                NotificationChannel.EMAIL,
                false,
                null,
                NOW
        );

        assertThat(preference.enabled()).isFalse();

        assertThat(preference.version()).isZero();

        assertThat(preference.tenantId())
                .isEqualTo(tenantId);
    }

    @Test
    void shouldUseDefaultReminderOffset() {

        var preference = NotificationPreference.create(
                tenantId,
                NotificationEventType.BOOKING_REMINDER,
                NotificationChannel.EMAIL,
                true,
                null,
                NOW
        );

        assertThat(preference.reminderOffsetMinutes())
                .isEqualTo(1440);
    }

    @Test
    void shouldRejectReminderBelowMinimum() {

        assertThatThrownBy(() ->
                NotificationPreference.create(
                        tenantId,
                        NotificationEventType.BOOKING_REMINDER,
                        NotificationChannel.EMAIL,
                        true,
                        14,
                        NOW
                )
        ).isInstanceOf(NotificationDomainException.class);
    }

    @Test
    void shouldRejectReminderAboveMaximum() {

        assertThatThrownBy(() ->
                NotificationPreference.create(
                        tenantId,
                        NotificationEventType.BOOKING_REMINDER,
                        NotificationChannel.EMAIL,
                        true,
                        10081,
                        NOW
                )
        ).isInstanceOf(NotificationDomainException.class);
    }

    @Test
    void shouldRejectOffsetForNonReminderEvent() {

        assertThatThrownBy(() ->
                NotificationPreference.create(
                        tenantId,
                        NotificationEventType.PAYMENT_RECEIVED,
                        NotificationChannel.EMAIL,
                        true,
                        60,
                        NOW
                )
        ).isInstanceOf(NotificationDomainException.class);
    }

    @Test
    void shouldIncrementVersionWhenEnabled() {

        var preference = createPreference();

        var enabled = preference.enable(
                NOW.plusSeconds(1)
        );

        assertThat(enabled.enabled()).isTrue();

        assertThat(enabled.version()).isEqualTo(1);

        assertThat(enabled.id())
                .isEqualTo(preference.id());
    }

    @Test
    void shouldIncrementVersionWhenDisabled() {

        var preference = createPreference()
                .enable(NOW.plusSeconds(1));

        var disabled = preference.disable(
                NOW.plusSeconds(2)
        );

        assertThat(disabled.enabled()).isFalse();

        assertThat(disabled.version()).isEqualTo(2);
    }

    @Test
    void shouldPreserveVersionForNoOpUpdate() {

        var preference = createPreference();

        var updated = preference.disable(
                NOW.plusSeconds(1)
        );

        assertThat(updated).isSameAs(preference);
    }

    @Test
    void shouldRejectBackdatedUpdate() {

        var preference = createPreference();

        assertThatThrownBy(() ->
                preference.enable(NOW.minusSeconds(1))
        ).isInstanceOf(NotificationDomainException.class);
    }

    private NotificationPreference createPreference() {

        return NotificationPreference.create(
                tenantId,
                NotificationEventType.BOOKING_CONFIRMED,
                NotificationChannel.EMAIL,
                false,
                null,
                NOW
        );
    }
}
