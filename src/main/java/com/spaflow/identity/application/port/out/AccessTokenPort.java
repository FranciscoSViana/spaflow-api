package com.spaflow.identity.application.port.out;

import com.spaflow.identity.application.port.in.AuthenticatedIdentity;

public interface AccessTokenPort {

    String issue(AuthenticatedIdentity identity);
}
