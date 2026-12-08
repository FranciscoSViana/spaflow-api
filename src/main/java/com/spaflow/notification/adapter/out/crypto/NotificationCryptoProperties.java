package com.spaflow.notification.adapter.out.crypto;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.Map;

@ConfigurationProperties(
        prefix = "spaflow.notification.crypto"
)
public record NotificationCryptoProperties(

        String activeKeyVersion,

        Map<String, String> keys

) {

    public NotificationCryptoProperties {

        keys = keys == null
                ? Map.of()
                : Map.copyOf(keys);
    }

    @Override
    public String toString() {

        return "NotificationCryptoProperties["
                + "activeKeyVersion=" + activeKeyVersion
                + ", keys=REDACTED"
                + "]";
    }
}
