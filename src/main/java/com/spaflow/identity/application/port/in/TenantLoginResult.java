package com.spaflow.identity.application.port.in;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

public sealed interface TenantLoginResult
        permits TenantLoginResult.Authenticated,
        TenantLoginResult.SelectionRequired {

    record Authenticated(
            IssuedLoginSession session
    ) implements TenantLoginResult {

        public Authenticated {

            Objects.requireNonNull(session);
        }
    }

    record SelectionRequired(
            String selectionToken,
            Instant expiresAt,
            List<EligibleTenant> tenants
    ) implements TenantLoginResult {

        public SelectionRequired {

            Objects.requireNonNull(selectionToken);
            Objects.requireNonNull(expiresAt);
            Objects.requireNonNull(tenants);

            tenants = List.copyOf(tenants);

            if (selectionToken.isBlank()
                    || tenants.size() < 2) {

                throw new IllegalArgumentException(
                        "Resultado de seleção inválido."
                );
            }
        }

        @Override
        public String toString() {

            return "SelectionRequired["
                    + "selectionToken=REDACTED"
                    + ", expiresAt=" + expiresAt
                    + ", tenants=" + tenants
                    + "]";
        }
    }
}
