package com.spaflow.dashboard.application.service;

public class DashboardTenantUnavailableException extends RuntimeException {

    public DashboardTenantUnavailableException() {

        super(
                "Estabelecimento indisponível para consulta."
        );
    }
}
