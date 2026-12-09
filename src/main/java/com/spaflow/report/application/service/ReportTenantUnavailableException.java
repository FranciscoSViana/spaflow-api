package com.spaflow.report.application.service;

public class ReportTenantUnavailableException extends RuntimeException {

    public ReportTenantUnavailableException() {

        super("Estabelecimento indisponível.");
    }
}
