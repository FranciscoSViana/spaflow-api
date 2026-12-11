package com.spaflow.identity.application.port.out;

public interface CustomerIdentityEmailSenderPort {

    void send(
            String destination,
            String subject,
            String body
    );
}
