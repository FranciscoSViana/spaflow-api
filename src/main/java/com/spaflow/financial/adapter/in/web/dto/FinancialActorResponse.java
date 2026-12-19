package com.spaflow.financial.adapter.in.web.dto;

import com.spaflow.shared.application.port.out.TenantMemberIdentityQueryPort.MemberIdentity;

/** Current display name and tenant membership number; no technical UUID. */
public record FinancialActorResponse(String recordNumber, String fullName) {

    public static FinancialActorResponse from(MemberIdentity identity) {
        return identity == null ? null
                : new FinancialActorResponse(identity.recordNumber(), identity.fullName());
    }
}
