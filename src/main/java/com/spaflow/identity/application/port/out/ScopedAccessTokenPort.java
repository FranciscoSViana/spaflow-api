package com.spaflow.identity.application.port.out;

import com.spaflow.identity.application.port.in.ScopedAuthenticatedIdentity;

public interface ScopedAccessTokenPort {

    String issueScoped(
            ScopedAuthenticatedIdentity identity
    );
}
