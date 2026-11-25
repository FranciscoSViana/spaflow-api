package com.spaflow.booking.application.port.out;

import java.util.UUID;

public interface BookingPolicyOverrideAuditPort {

    void record(
            UUID tenantId,
            UUID bookingId,
            UUID actorUserId,
            String operation,
            String reason
    );
}
