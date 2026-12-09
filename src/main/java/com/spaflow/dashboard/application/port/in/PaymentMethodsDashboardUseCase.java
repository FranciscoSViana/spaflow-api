package com.spaflow.dashboard.application.port.in;

import com.spaflow.dashboard.domain.model.DashboardPeriod;
import com.spaflow.dashboard.domain.model.PaymentMethodsDashboard;

import java.util.UUID;

public interface PaymentMethodsDashboardUseCase {

    PaymentMethodsDashboard summarize(

            UUID tenantId,

            DashboardPeriod period
    );
}
