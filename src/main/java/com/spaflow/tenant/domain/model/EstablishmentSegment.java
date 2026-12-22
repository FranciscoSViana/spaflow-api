package com.spaflow.tenant.domain.model;

public enum EstablishmentSegment {

    SPA("Spa"),

    AESTHETIC_CLINIC("Clínica de estética"),

    WELLNESS_CENTER("Centro de bem-estar"),

    MASSAGE_THERAPY("Massoterapia"),

    BEAUTY_SALON("Salão de beleza"),

    BARBERSHOP("Barbearia"),

    INDEPENDENT_PROFESSIONAL("Profissional autônomo"),

    OTHER("Outro segmento");

    private final String description;

    EstablishmentSegment(String description) {

        this.description = description;
    }

    public String getDescription() {

        return description;
    }
}
