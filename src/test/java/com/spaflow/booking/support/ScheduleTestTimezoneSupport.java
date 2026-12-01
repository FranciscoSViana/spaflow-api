package com.spaflow.booking.support;

import com.spaflow.shared.domain.policy.TenantTimezonePolicy;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.Objects;

public final class ScheduleTestTimezoneSupport {

    private ScheduleTestTimezoneSupport() {
    }

    public static ZoneId resolveNoonTimezone(
            Instant referenceTime
    ) {

        Objects.requireNonNull(
                referenceTime,
                "Instante de referência obrigatório."
        );

        int utcHour = referenceTime
                .atOffset(ZoneOffset.UTC)
                .getHour();

        ZoneOffset desiredOffset =
                ZoneOffset.ofHours(12 - utcHour);

        return ZoneId.getAvailableZoneIds()
                .stream()
                .filter(TenantTimezonePolicy::isValid)
                .map(ZoneId::of)
                .filter(zone ->
                        zone.getRules().isFixedOffset()
                )
                .filter(zone ->
                        zone.getRules()
                                .getOffset(referenceTime)
                                .equals(desiredOffset)
                )
                .sorted(Comparator.comparing(ZoneId::getId))
                .findFirst()
                .orElseGet(() ->
                        resolveRegionalTimezone(
                                referenceTime,
                                desiredOffset
                        )
                );
    }

    private static ZoneId resolveRegionalTimezone(
            Instant referenceTime,
            ZoneOffset desiredOffset
    ) {

        Instant intervalStart =
                referenceTime.minusSeconds(86_400);

        Instant intervalEnd =
                referenceTime.plusSeconds(172_800);

        return ZoneId.getAvailableZoneIds()
                .stream()
                .filter(TenantTimezonePolicy::isValid)
                .map(ZoneId::of)
                .filter(zone ->
                        zone.getRules()
                                .getOffset(referenceTime)
                                .equals(desiredOffset)
                )
                .filter(zone -> {

                    var transition = zone.getRules()
                            .nextTransition(intervalStart);

                    return transition == null
                            || transition.getInstant()
                            .isAfter(intervalEnd);
                })
                .sorted(Comparator.comparing(ZoneId::getId))
                .findFirst()
                .orElseThrow(() ->
                        new IllegalStateException(
                                "Não foi encontrado um timezone "
                                        + "regional compatível com "
                                        + "o offset de teste: "
                                        + desiredOffset
                        )
                );
    }
}
