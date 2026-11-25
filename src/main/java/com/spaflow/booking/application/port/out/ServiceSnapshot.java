package com.spaflow.booking.application.port.out;

import java.math.BigDecimal;
import java.util.UUID;

public record ServiceSnapshot(
        UUID serviceId,
        String name,
        int durationMinutes,
        int bufferBeforeMinutes,
        int bufferAfterMinutes,
        BigDecimal price
) {
}
