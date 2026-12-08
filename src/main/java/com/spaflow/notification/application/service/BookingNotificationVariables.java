package com.spaflow.notification.application.service;

import com.spaflow.notification.application.port.out.BookingNotificationContextPort.BookingContext;

import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

public final class BookingNotificationVariables {

    private static final DateTimeFormatter DATE_FORMAT =
            DateTimeFormatter.ofPattern(
                    "dd/MM/yyyy",
                    Locale.forLanguageTag("pt-BR")
            );

    private static final DateTimeFormatter TIME_FORMAT =
            DateTimeFormatter.ofPattern(
                    "HH:mm",
                    Locale.forLanguageTag("pt-BR")
            );

    private BookingNotificationVariables() {
    }

    public static Map<String, String> from(
            BookingContext context
    ) {

        Objects.requireNonNull(context);

        var start = context.start()
                .atZone(context.zoneId());

        var end = context.end()
                .atZone(context.zoneId());

        return Map.of(
                "tenantName",
                context.tenantName(),

                "customerName",
                context.customerName(),

                "serviceName",
                context.serviceName(),

                "professionalName",
                context.professionalName(),

                "bookingDate",
                DATE_FORMAT.format(start),

                "bookingTime",
                TIME_FORMAT.format(start),

                "bookingEndTime",
                TIME_FORMAT.format(end),

                "bookingReference",
                context.bookingId().toString()
        );
    }
}
