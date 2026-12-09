package com.spaflow.dashboard.application.port.out;

import com.spaflow.dashboard.domain.model.PaymentMethodsDashboard;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface PaymentMethodsDashboardQueryPort {

    List<PaymentMethodsDashboard.Item> summarize(

            UUID tenantId,

            Instant fromInclusive,

            Instant toExclusive
    );
}
