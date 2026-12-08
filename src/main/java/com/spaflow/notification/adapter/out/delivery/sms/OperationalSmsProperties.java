package com.spaflow.notification.adapter.out.delivery.sms;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.net.URI;
import java.time.Duration;

@ConfigurationProperties(
        prefix = "spaflow.notification.delivery.sms"
)
public record OperationalSmsProperties(

        URI baseUrl,

        String messagesPath,

        String apiToken,

        Duration connectTimeout,

        Duration readTimeout

) {

    public OperationalSmsProperties {

        validateBaseUrl(baseUrl);

        messagesPath = messagesPath == null
                ? "/v1/messages"
                : messagesPath;

        if (!messagesPath.matches("/[a-zA-Z0-9/_-]+")
                || messagesPath.contains("//")) {

            throw new IllegalArgumentException(
                    "Invalid operational SMS messages path"
            );
        }

        if (apiToken == null
                || apiToken.isBlank()
                || apiToken.chars().anyMatch(
                character ->
                        character <= 32
                                || character >= 127
        )) {

            throw new IllegalArgumentException(
                    "Invalid operational SMS API token"
            );
        }

        connectTimeout = connectTimeout == null
                ? Duration.ofSeconds(3)
                : connectTimeout;

        readTimeout = readTimeout == null
                ? Duration.ofSeconds(5)
                : readTimeout;

        validateTimeout(connectTimeout);
        validateTimeout(readTimeout);
    }

    private static void validateBaseUrl(
            URI uri
    ) {

        if (uri == null
                || uri.getHost() == null
                || uri.getUserInfo() != null
                || uri.getQuery() != null
                || uri.getFragment() != null) {

            throw new IllegalArgumentException(
                    "Invalid operational SMS base URL"
            );
        }

        boolean https =
                "https".equalsIgnoreCase(uri.getScheme());

        boolean localHttp =
                "http".equalsIgnoreCase(uri.getScheme())
                        && (
                        "localhost".equalsIgnoreCase(uri.getHost())
                                || "127.0.0.1".equals(uri.getHost())
                );

        if (!https && !localHttp) {

            throw new IllegalArgumentException(
                    "Operational SMS provider requires HTTPS"
            );
        }

        String path = uri.getPath();

        if (path != null
                && !path.isEmpty()
                && !"/".equals(path)) {

            throw new IllegalArgumentException(
                    "Operational SMS base URL must not contain a path"
            );
        }
    }

    private static void validateTimeout(
            Duration timeout
    ) {

        if (timeout.compareTo(
                Duration.ofMillis(100)
        ) < 0
                || timeout.compareTo(
                Duration.ofSeconds(10)
        ) > 0) {

            throw new IllegalArgumentException(
                    "Invalid operational SMS timeout"
            );
        }
    }

    @Override
    public String toString() {

        return "OperationalSmsProperties["
                + "apiToken=REDACTED"
                + ", connectTimeout=" + connectTimeout
                + ", readTimeout=" + readTimeout
                + "]";
    }
}
