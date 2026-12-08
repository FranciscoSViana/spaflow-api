package com.spaflow.financial.application.usecase;

import com.spaflow.financial.application.exception.FinancialApplicationException;
import com.spaflow.financial.application.port.out.FinancialOperationLockPort;
import org.springframework.stereotype.Service;

import java.util.UUID;

import static com.spaflow.financial.application.exception.FinancialApplicationException.Code.IDEMPOTENCY_CONFLICT;
import static com.spaflow.financial.application.exception.FinancialApplicationException.Code.INVALID_OPERATION;

@Service
public class FinancialIdempotencyService {

    private final FinancialOperationLockPort locks;

    public FinancialIdempotencyService(
            FinancialOperationLockPort locks
    ) {
        this.locks = locks;
    }

    public void acquire(
            UUID tenantId,
            String operation,
            String key
    ) {

        if (tenantId == null
                || key == null
                || key.isBlank()
                || key.length() > 128
                || !key.equals(key.trim())) {

            throw new FinancialApplicationException(
                    INVALID_OPERATION,
                    "Chave de idempotência inválida."
            );
        }

        locks.acquire(
                tenantId,
                operation,
                key
        );
    }

    public void validateReplay(
            String storedFingerprint,
            String requestFingerprint
    ) {

        if (!requestFingerprint.equals(storedFingerprint)) {

            throw new FinancialApplicationException(
                    IDEMPOTENCY_CONFLICT,
                    "Chave de idempotência utilizada com dados diferentes."
            );
        }
    }
}
