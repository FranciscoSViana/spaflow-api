package com.spaflow.identity.application.usecase;

import com.spaflow.identity.application.port.out.SecurityAuditOutboxRepositoryPort;
import com.spaflow.identity.domain.model.SecurityAuditOutboxPolicy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Objects;

@Service
public class SecurityAuditOutboxWorker {

    private final SecurityAuditOutboxRepositoryPort repository;

    private final SecurityAuditOutboxPolicy policy;

    private final TransactionTemplate transactionTemplate;

    public SecurityAuditOutboxWorker(
            SecurityAuditOutboxRepositoryPort repository,
            SecurityAuditOutboxPolicy policy,
            PlatformTransactionManager transactionManager
    ) {

        this.repository = Objects.requireNonNull(repository);

        this.policy = Objects.requireNonNull(policy);

        this.transactionTemplate =
                new TransactionTemplate(
                        transactionManager
                );

        this.transactionTemplate.setPropagationBehavior(
                TransactionDefinition.PROPAGATION_REQUIRES_NEW
        );

        this.transactionTemplate.setTimeout(15);
    }

    public int process() {

        int handled = 0;

        for (int i = 0; i < policy.batchSize(); i++) {

            Boolean processed =
                    transactionTemplate.execute(
                            status ->
                                    repository.processNext(
                                            policy
                                    )
                    );

            if (processed == null) {

                throw new IllegalStateException(
                        "Resultado de processamento inválido."
                );
            }

            if (!processed) {

                break;
            }

            handled++;
        }

        return handled;
    }
}
