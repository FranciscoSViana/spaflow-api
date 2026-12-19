package com.spaflow.financial.adapter.in.web;

import com.spaflow.financial.adapter.in.web.dto.CashFlowResponses.MovementResponse;
import com.spaflow.financial.adapter.in.web.dto.CashFlowResponses.SummaryResponse;
import com.spaflow.financial.adapter.in.web.dto.FinancialResponses.PageResponse;
import com.spaflow.financial.application.port.in.CashFlowMovementQueryUseCase;
import com.spaflow.financial.application.port.in.CashFlowQueryUseCase;
import com.spaflow.financial.domain.model.CashFlowMovementType;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;

import static com.spaflow.financial.adapter.in.web.FinancialWebSupport.*;

@RestController
@RequestMapping("/api/v1/financial/cash-flow")
public class CashFlowController {

    private final CashFlowQueryUseCase cashFlow;

    private final CashFlowMovementQueryUseCase movements;

    private final FinancialRecordResponseMapper mapper;

    public CashFlowController(
            CashFlowQueryUseCase cashFlow,
            CashFlowMovementQueryUseCase movements,
            FinancialRecordResponseMapper mapper
    ) {

        this.cashFlow = cashFlow;
        this.movements = movements;
        this.mapper = mapper;
    }

    @GetMapping
    @PreAuthorize(
            "@tenantPermissionGuard.can(authentication, " +
                    "'tenant.finance.read')"
    )
    public ResponseEntity<SummaryResponse> summarize(
            @AuthenticationPrincipal Jwt jwt,

            @RequestParam
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
            Instant from,

            @RequestParam
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
            Instant to
    ) {

        return ok(
                SummaryResponse.from(
                        cashFlow.summarize(
                                tenantId(jwt),
                                from,
                                to
                        )
                )
        );
    }

    @GetMapping("/movements")
    @PreAuthorize(
            "@tenantPermissionGuard.can(authentication, " +
                    "'tenant.finance.read')"
    )
    public ResponseEntity<PageResponse<MovementResponse>>
    findMovements(
            @AuthenticationPrincipal Jwt jwt,

            @RequestParam
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
            Instant from,

            @RequestParam
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
            Instant to,

            @RequestParam(required = false)
            CashFlowMovementType type,

            @RequestParam(defaultValue = "0") int page,

            @RequestParam(defaultValue = "20") int size
    ) {

        return ok(
                mapper.cashFlowMovementResponsePage(
                        tenantId(jwt),
                        movements.findMovements(
                                tenantId(jwt),
                                from,
                                to,
                                type,
                                page,
                                size
                        )
                )
        );
    }
}
