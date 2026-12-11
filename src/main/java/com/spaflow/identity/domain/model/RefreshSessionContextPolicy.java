package com.spaflow.identity.domain.model;

import java.util.Objects;

public final class RefreshSessionContextPolicy {

    private RefreshSessionContextPolicy() {
    }

    public static boolean permits(
            RefreshSessionFamily family,
            RefreshSession session,
            AuthenticationContext requestedContext
    ) {

        if (family == null
                || session == null
                || requestedContext == null) {

            return false;
        }

        if (!family.isActive()) {
            return false;
        }

        if (!family.belongsToContext(requestedContext)) {
            return false;
        }

        if (!Objects.equals(
                family.id(),
                session.familyId()
        )) {
            return false;
        }

        if (!Objects.equals(
                family.userId(),
                session.userId()
        )) {
            return false;
        }

        if (!Objects.equals(
                family.tenantId(),
                session.tenantId()
        )) {
            return false;
        }

        return requestedContext == AuthenticationContext.TENANT
                ? family.tenantId() != null
                : family.tenantId() == null;
    }
}
