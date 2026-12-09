package com.spaflow.report.adapter.out.csv;

import com.spaflow.report.application.port.out.ReportCsvPort;
import com.spaflow.report.domain.model.BookingReportItem;
import com.spaflow.report.domain.model.FinancialReportItem;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;

import static com.spaflow.report.adapter.out.csv.CsvCellEncoder.*;

@Component
public class Utf8ReportCsvAdapter implements ReportCsvPort {

    private static final String BOM = "\uFEFF";

    private static final String LINE_ENDING = "\r\n";

    private static final DateTimeFormatter DATE_FORMAT =
            DateTimeFormatter.ISO_OFFSET_DATE_TIME;

    @Override
    public byte[] bookings(
            List<BookingReportItem> items,
            ZoneId timezone
    ) {

        var csv = new StringBuilder(BOM);

        append(
                csv,
                "booking_id",
                "customer_id",
                "service_id",
                "service_name",
                "professional_id",
                "professional_name",
                "status",
                "start_at",
                "end_at",
                "duration_minutes",
                "created_at"
        );

        for (var item : items) {

            append(
                    csv,
                    text(item.bookingId().toString()),
                    text(item.customerId().toString()),
                    text(item.serviceId().toString()),
                    text(item.serviceName()),
                    text(item.professionalId().toString()),
                    text(item.professionalName()),
                    text(item.status().name()),
                    text(format(item.startAt(), timezone)),
                    text(format(item.endAt(), timezone)),
                    integer(item.durationMinutes()),
                    text(format(item.createdAt(), timezone))
            );
        }

        return csv.toString().getBytes(StandardCharsets.UTF_8);
    }

    @Override
    public byte[] financial(
            List<FinancialReportItem> items,
            ZoneId timezone
    ) {

        var csv = new StringBuilder(BOM);

        append(
                csv,
                "movement_id",
                "movement_type",
                "reference_id",
                "original_payment_id",
                "occurred_at",
                "payment_method",
                "amount",
                "signed_amount",
                "currency"
        );

        for (var item : items) {

            append(
                    csv,
                    text(item.movementId().toString()),
                    text(item.movementType().name()),
                    text(item.referenceId().toString()),
                    text(
                            item.originalPaymentId() == null
                                    ? null
                                    : item.originalPaymentId()
                                    .toString()
                    ),
                    text(format(item.occurredAt(), timezone)),
                    text(item.paymentMethod()),
                    decimal(item.amount()),
                    decimal(item.signedAmount()),
                    text(item.currency())
            );
        }

        return csv.toString().getBytes(StandardCharsets.UTF_8);
    }

    private String format(
            Instant instant,
            ZoneId timezone
    ) {

        return DATE_FORMAT.format(
                instant.atZone(timezone)
        );
    }

    private void append(
            StringBuilder csv,
            String... cells
    ) {

        csv.append(String.join(";", cells));

        csv.append(LINE_ENDING);
    }
}
