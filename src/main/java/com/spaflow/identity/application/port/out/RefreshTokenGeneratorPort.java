package com.spaflow.identity.application.port.out;

import java.time.Instant;
import java.util.UUID;

public interface RefreshTokenGeneratorPort {

    String generate();

    String hash(String rawToken);
}
