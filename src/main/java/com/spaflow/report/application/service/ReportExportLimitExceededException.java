package com.spaflow.report.application.service;

public class ReportExportLimitExceededException extends RuntimeException {

    private final int limit;

    public ReportExportLimitExceededException(int limit) {

        super("Limite de exportação excedido.");

        this.limit = limit;
    }

    public int limit() {

        return limit;
    }
}
