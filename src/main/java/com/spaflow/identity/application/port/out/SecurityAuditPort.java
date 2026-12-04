package com.spaflow.identity.application.port.out;

import com.spaflow.identity.domain.model.SecurityAuditEvent;

public interface SecurityAuditPort {

    void record(SecurityAuditEvent event);
}
