package com.spaflow.shared.domain.policy;

import java.time.ZoneId;
import java.util.Set;

public final class TenantTimezonePolicy {

    public static final String UTC = "UTC";

    public static final int MAX_TIMEZONE_LENGTH = 60;

    private static final Set<String> AVAILABLE_ZONE_IDS =
            Set.copyOf(ZoneId.getAvailableZoneIds());

    private TenantTimezonePolicy() {
    }

    public static boolean isValid(String timezone) {

        if (timezone == null
                || timezone.isBlank()
                || timezone.length() > MAX_TIMEZONE_LENGTH) {

            return false;
        }

        if (!timezone.equals(timezone.strip())) {
            return false;
        }

        if (UTC.equals(timezone)) {
            return true;
        }

        if (!timezone.contains("/")) {
            return false;
        }

        if (timezone.startsWith("Etc/")) {
            return false;
        }

        return AVAILABLE_ZONE_IDS.contains(timezone);
    }

    public static ZoneId resolve(String timezone) {

        if (!isValid(timezone)) {

            throw new IllegalArgumentException(
                    validationMessage()
            );
        }

        return ZoneId.of(timezone);
    }

    public static String validationMessage() {

        return "O fuso horário deve ser um identificador "
                + "regional válido, como America/Sao_Paulo, "
                + "ou UTC.";
    }
}
