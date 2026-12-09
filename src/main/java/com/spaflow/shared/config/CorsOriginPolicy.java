package com.spaflow.shared.config;

import java.net.URI;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class CorsOriginPolicy {

    private static final int MAXIMUM_ORIGINS = 20;

    private static final int MAXIMUM_ORIGIN_LENGTH = 512;

    private CorsOriginPolicy() {
    }

    public static List<String> validate(
            String configuredOrigins,
            boolean production
    ) {

        if (configuredOrigins == null
                || configuredOrigins.isBlank()) {

            throw invalid();
        }

        String[] entries = configuredOrigins.split(",", -1);

        if (entries.length > MAXIMUM_ORIGINS) {

            throw invalid();
        }

        Set<String> origins = new LinkedHashSet<>();

        for (String entry : entries) {

            String origin = entry.trim();

            validateOrigin(origin, production);

            origins.add(origin);
        }

        return List.copyOf(origins);
    }

    private static void validateOrigin(
            String origin,
            boolean production
    ) {

        if (origin.isBlank()
                || origin.length() > MAXIMUM_ORIGIN_LENGTH
                || origin.contains("*")
                || origin.contains("\\")) {

            throw invalid();
        }

        URI uri;

        try {

            uri = URI.create(origin);

        } catch (IllegalArgumentException exception) {

            throw invalid();
        }

        String scheme = uri.getScheme();

        String host = uri.getHost();

        if (scheme == null
                || host == null
                || uri.getUserInfo() != null
                || uri.getQuery() != null
                || uri.getFragment() != null
                || uri.getRawPath() == null
                || !uri.getRawPath().isEmpty()) {

            throw invalid();
        }

        int port = uri.getPort();

        if (port == 0 || port > 65535) {

            throw invalid();
        }

        String normalizedHost =
                host.toLowerCase(Locale.ROOT);

        boolean loopback =
                "localhost".equals(normalizedHost)
                        || "127.0.0.1".equals(normalizedHost)
                        || "[::1]".equals(normalizedHost)
                        || "::1".equals(normalizedHost);

        boolean localHost =
                loopback
                        || normalizedHost.endsWith(".localhost")
                        || normalizedHost.endsWith(".local");

        if ("https".equals(scheme)) {

            if (production && localHost) {

                throw invalid();
            }

            return;
        }

        if ("http".equals(scheme)
                && !production
                && loopback) {

            return;
        }

        throw invalid();
    }

    private static IllegalStateException invalid() {

        return new IllegalStateException(
                "Configuração de origens CORS inválida "
                        + "ou insegura."
        );
    }
}
