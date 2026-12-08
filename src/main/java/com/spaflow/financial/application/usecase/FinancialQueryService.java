package com.spaflow.financial.application.usecase;

import com.spaflow.financial.application.exception.FinancialApplicationException;
import com.spaflow.financial.application.model.FinancialPage;
import com.spaflow.financial.application.port.in.FinancialQueryUseCase;
import com.spaflow.financial.application.port.out.FinancialReadPort;
import com.spaflow.financial.application.port.out.FinancialReceivableRepositoryPort;
import com.spaflow.financial.domain.model.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static com.spaflow.financial.application.exception.FinancialApplicationException.Code.INVALID_OPERATION;
import static com.spaflow.financial.application.exception.FinancialApplicationException.Code.RECEIVABLE_NOT_FOUND;

@Service
@Transactional(
        readOnly = true,
        isolation = Isolation.REPEATABLE_READ
)
public class FinancialQueryService
        implements FinancialQueryUseCase {

    private static final int MAX_PAGE_SIZE = 100;

    private static final long MAX_OFFSET = 100_000L;

    private final FinancialReadPort reads;

    private final FinancialReceivableRepositoryPort receivables;

    public FinancialQueryService(
            FinancialReadPort reads,
            FinancialReceivableRepositoryPort receivables
    ) {

        this.reads = reads;
        this.receivables = receivables;
    }

    @Override
    public FinancialPage<FinancialReceivable> findReceivables(
            UUID tenantId,
            UUID appointmentId,
            ReceivableStatus status,
            int page,
            int size
    ) {

        requireTenant(tenantId);

        long offset = validatePage(page, size);

        var rows = reads.findReceivables(
                tenantId,
                appointmentId,
                status,
                size + 1,
                offset
        );

        return FinancialPage.from(
                rows,
                page,
                size
        );
    }

    @Override
    public FinancialPage<FinancialPayment> findPayments(
            UUID tenantId,
            UUID receivableId,
            int page,
            int size
    ) {

        long offset = validatePage(page, size);

        requireReceivable(
                tenantId,
                receivableId
        );

        return FinancialPage.from(
                reads.findPayments(
                        tenantId,
                        receivableId,
                        size + 1,
                        offset
                ),
                page,
                size
        );
    }

    @Override
    public FinancialPage<FinancialRefund> findRefunds(
            UUID tenantId,
            UUID receivableId,
            int page,
            int size
    ) {

        long offset = validatePage(page, size);

        requireReceivable(
                tenantId,
                receivableId
        );

        return FinancialPage.from(
                reads.findRefunds(
                        tenantId,
                        receivableId,
                        size + 1,
                        offset
                ),
                page,
                size
        );
    }

    @Override
    public FinancialPage<FinancialDiscountAudit> findDiscounts(
            UUID tenantId,
            UUID receivableId,
            int page,
            int size
    ) {

        long offset = validatePage(page, size);

        requireReceivable(
                tenantId,
                receivableId
        );

        return FinancialPage.from(
                reads.findDiscounts(
                        tenantId,
                        receivableId,
                        size + 1,
                        offset
                ),
                page,
                size
        );
    }

    private void requireReceivable(
            UUID tenantId,
            UUID receivableId
    ) {

        requireTenant(tenantId);

        if (receivableId == null) {

            throw new FinancialApplicationException(
                    INVALID_OPERATION,
                    "Recebível obrigatório."
            );
        }

        receivables.findById(
                        tenantId,
                        receivableId
                )
                .orElseThrow(() ->
                        new FinancialApplicationException(
                                RECEIVABLE_NOT_FOUND,
                                "Recebível não encontrado."
                        )
                );
    }

    private static void requireTenant(UUID tenantId) {

        if (tenantId == null) {

            throw new FinancialApplicationException(
                    INVALID_OPERATION,
                    "Tenant obrigatório."
            );
        }
    }

    private static long validatePage(
            int page,
            int size
    ) {

        if (page < 0
                || size < 1
                || size > MAX_PAGE_SIZE) {

            throw new FinancialApplicationException(
                    INVALID_OPERATION,
                    "Parâmetros de paginação inválidos."
            );
        }

        long offset = (long) page * size;

        if (offset > MAX_OFFSET) {

            throw new FinancialApplicationException(
                    INVALID_OPERATION,
                    "Limite de paginação excedido."
            );
        }

        return offset;
    }
}
