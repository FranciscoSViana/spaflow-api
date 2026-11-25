package com.spaflow.customer.adapter.out.notification.sms;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.net.URI;
import java.time.Duration;

@ConfigurationProperties(
        prefix = "spaflow.public-booking.verification.notification.sms"
)
public record SmsNotificationProperties(

        URI baseUrl,

        String messagesPath,

        String apiToken,

        Duration connectTimeout,

        Duration readTimeout

) {

    public SmsNotificationProperties {

        validateBaseUrl(baseUrl);

        if (messagesPath == null ||
                !messagesPath.matches("/[a-zA-Z0-9/_-]+") ||
                messagesPath.contains("//")) {

            throw new IllegalArgumentException(
                    "Invalid SMS messages path"
            );
        }

        if (apiToken == null ||
                apiToken.isBlank() ||
                apiToken.chars().anyMatch(
                        c -> c <= 32 || c >= 127
                )) {

            throw new IllegalArgumentException(
                    "Invalid SMS API token"
            );
        }

        validateTimeout(
                connectTimeout,
                "connect timeout"
        );

        validateTimeout(
                readTimeout,
                "read timeout"
        );
    }

    private static void validateBaseUrl(URI uri) {

        if (uri == null ||
                uri.getHost() == null ||
                uri.getUserInfo() != null ||
                uri.getQuery() != null ||
                uri.getFragment() != null) {

            throw new IllegalArgumentException(
                    "Invalid SMS base URL"
            );
        }

        boolean https =
                "https".equalsIgnoreCase(uri.getScheme());

        boolean localHttp =
                "http".equalsIgnoreCase(uri.getScheme()) &&
                        (
                                "localhost".equalsIgnoreCase(uri.getHost()) ||
                                        "127.0.0.1".equals(uri.getHost())
                        );

        if (!https && !localHttp) {

            throw new IllegalArgumentException(
                    "SMS provider requires HTTPS"
            );
        }

        String path = uri.getPath();

        if (path != null &&
                !path.isEmpty() &&
                !"/".equals(path)) {

            throw new IllegalArgumentException(
                    "SMS base URL must not contain a path"
            );
        }
    }

    private static void validateTimeout(
            Duration timeout,
            String property
    ) {

        if (timeout == null ||
                timeout.compareTo(Duration.ofMillis(100)) < 0 ||
                timeout.compareTo(Duration.ofSeconds(10)) > 0) {

            throw new IllegalArgumentException(
                    "Invalid SMS " + property
            );
        }
    }

    @Override
    public String toString() {

        return "SmsNotificationProperties[" +
                "apiToken=REDACTED" +
                ", connectTimeout=" + connectTimeout +
                ", readTimeout=" + readTimeout +
                "]";
    }
}
