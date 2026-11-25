package com.spaflow.shared.application.exception;

public class RateLimitUnavailableException
        extends RuntimeException {

    public RateLimitUnavailableException() {

        super(
                "Serviço temporariamente indisponível."
        );
    }
}
