package com.spaflow.customer.application.usecase;

import com.spaflow.customer.application.exception.CustomerRelationshipRequiredException;
import com.spaflow.customer.application.port.in.ManageCustomersUseCase;
import com.spaflow.customer.application.port.in.ResolveAuthenticatedCustomerUseCase;
import com.spaflow.customer.application.port.out.CustomerAccountLinkAuditPort;
import com.spaflow.customer.application.port.out.CustomerAccountLinkRepositoryPort;
import com.spaflow.customer.application.port.out.CustomerContactConflictPort;
import com.spaflow.customer.application.port.out.CustomerLinkEligibilityPort;
import com.spaflow.customer.domain.model.Customer;
import com.spaflow.customer.domain.model.CustomerAccountLink;
import com.spaflow.customer.domain.model.CustomerAccountLinkAudit;
import com.spaflow.customer.domain.model.CustomerAccountLinkProof;
import com.spaflow.identity.application.port.out.UserRepositoryPort;
import com.spaflow.identity.domain.model.User;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Service
public class ResolveAuthenticatedCustomerApplicationService
        implements ResolveAuthenticatedCustomerUseCase {

    private final CustomerLinkEligibilityPort eligibility;

    private final UserRepositoryPort users;

    private final CustomerAccountLinkRepositoryPort links;

    private final CustomerAccountLinkAuditPort audit;

    private final CustomerContactConflictPort conflicts;

    private final ManageCustomersUseCase customers;

    private final Clock clock;

    public ResolveAuthenticatedCustomerApplicationService(
            CustomerLinkEligibilityPort eligibility,
            UserRepositoryPort users,
            CustomerAccountLinkRepositoryPort links,
            CustomerAccountLinkAuditPort audit,
            CustomerContactConflictPort conflicts,
            ManageCustomersUseCase customers,
            Clock clock
    ) {

        this.eligibility = eligibility;
        this.users = users;
        this.links = links;
        this.audit = audit;
        this.conflicts = conflicts;
        this.customers = customers;
        this.clock = clock;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public UUID resolve(
            UUID userId,
            UUID tenantId,
            String phone
    ) {

        Objects.requireNonNull(userId);
        Objects.requireNonNull(tenantId);

        // Serializar operações de relacionamento
        // pertencentes à mesma conta global.

        if (!eligibility.lockActiveAccount(userId)) {

            throw new AccessDeniedException(
                    "Conta CUSTOMER indisponível."
            );
        }

        User user = users.findById(userId)
                .filter(User::canAuthenticate)
                .filter(candidate ->
                        candidate.emailVerifiedAt() != null
                )
                .orElseThrow(() ->
                        new AccessDeniedException(
                                "Conta CUSTOMER indisponível."
                        )
                );

        // Um relacionamento existente sempre tem prioridade
        // sobre qualquer contato informado na requisição.

        var existing = links.findByUserIdAndTenantId(
                userId,
                tenantId
        );

        if (existing.isPresent()) {

            CustomerAccountLink link =
                    existing.orElseThrow();

            if (!link.belongsTo(userId, tenantId)) {

                throw new AccessDeniedException(
                        "Relacionamento inválido."
                );
            }

            if (!eligibility.lockEligibleCustomer(
                    tenantId,
                    link.customerId()
            )) {

                throw new CustomerRelationshipRequiredException();
            }

            return link.customerId();
        }

        // Primeiro relacionamento com o estabelecimento.
        // Reutilizar a normalização e as validações do domínio.

        Customer candidate = Customer.create(
                tenantId,
                user.fullName(),
                phone,
                user.email(),
                null
        );

        // Nunca apropriar automaticamente um cadastro histórico.

        if (conflicts.existsByContact(
                tenantId,
                candidate.getEmail(),
                candidate.getPhone()
        )) {

            throw new CustomerRelationshipRequiredException();
        }

        Customer customer = customers.create(
                tenantId,
                candidate.getFullName(),
                candidate.getPhone(),
                candidate.getEmail(),
                null
        );

        if (!tenantId.equals(customer.getTenantId())) {

            throw new IllegalStateException(
                    "Cadastro criado em estabelecimento incorreto."
            );
        }

        UUID customerId = customer.getId();

        // Utilizar o mesmo instante para o relacionamento
        // e o seu respectivo registro de auditoria.

        Instant now = clock.instant();

        CustomerAccountLink link =
                CustomerAccountLink.create(
                        userId,
                        tenantId,
                        customerId,
                        now
                );

        if (!links.insertIfAbsent(link)) {

            throw new CustomerRelationshipRequiredException();
        }

        // Registrar a criação do relacionamento utilizando
        // a assinatura existente do domínio de auditoria.

        audit.append(
                CustomerAccountLinkAudit.created(
                        userId,
                        tenantId,
                        customerId,
                        CustomerAccountLinkProof.AUTHENTICATED_BOOKING,
                        now
                )
        );

        return customerId;
    }
}
