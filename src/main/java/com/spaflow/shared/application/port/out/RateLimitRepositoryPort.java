package com.spaflow.shared.application.port.out;

import com.spaflow.shared.domain.ratelimit.RateLimitDecision;
import com.spaflow.shared.domain.ratelimit.RateLimitPolicy;

public interface RateLimitRepositoryPort {

    RateLimitDecision consume(
            RateLimitPolicy policy,
            String subjectHash
    );

    int deleteExpired(int batchSize);
}
