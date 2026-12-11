package com.spaflow.customer.application.port.out;

import com.spaflow.customer.domain.model.CustomerAccountLinkAudit;

public interface CustomerAccountLinkAuditPort {

    void append(CustomerAccountLinkAudit event);
}
