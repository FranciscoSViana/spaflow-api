package com.spaflow.tenant.adapter.in.web;

import com.spaflow.shared.adapter.in.web.ClientIpResolver;
import com.spaflow.shared.application.usecase.RateLimitService;
import com.spaflow.tenant.application.port.in.RegistrationLookupUseCase;
import com.spaflow.tenant.application.port.in.RegistrationLookupUseCase.Address;
import com.spaflow.tenant.application.port.in.RegistrationLookupUseCase.Company;
import com.spaflow.tenant.application.port.in.RegistrationLookupUseCase.LookupException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/onboarding/lookups")
@ConditionalOnProperty(
        prefix = "spaflow.onboarding.lookups",
        name = "enabled",
        havingValue = "true"
)
public class RegistrationLookupController {

    private final RegistrationLookupUseCase service;

    private final RateLimitService rateLimit;

    private final ClientIpResolver clientIp;

    public RegistrationLookupController(
            RegistrationLookupUseCase service,
            RateLimitService rateLimit,
            ClientIpResolver clientIp
    ) {

        this.service = service;
        this.rateLimit = rateLimit;
        this.clientIp = clientIp;
    }

    @GetMapping("/cep/{cep}")
    public ResponseEntity<Address> findAddress(
            @PathVariable("cep") String cep,
            HttpServletRequest request
    ) {

        enforceRateLimit(request);

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(service.findAddress(cep));
    }

    @GetMapping("/cnpj/{cnpj}")
    public ResponseEntity<Company> findCompany(
            @PathVariable("cnpj") String cnpj,
            HttpServletRequest request
    ) {

        enforceRateLimit(request);

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(service.findCompany(cnpj));
    }

    private void enforceRateLimit(
            HttpServletRequest request
    ) {

        rateLimit.enforce(
                "ONBOARDING_LOOKUP_IP",
                clientIp.resolve(request)
        );

        rateLimit.enforce(
                "ONBOARDING_LOOKUP_GLOBAL",
                "GLOBAL"
        );
    }

    @ExceptionHandler(LookupException.class)
    public ResponseEntity<ProblemDetail> handleLookupException(
            LookupException exception
    ) {

        HttpStatus status = switch (exception.reason()) {

            case INVALID_INPUT -> HttpStatus.BAD_REQUEST;

            case NOT_FOUND -> HttpStatus.NOT_FOUND;

            case UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
        };

        return ResponseEntity.status(status)
                .cacheControl(CacheControl.noStore())
                .body(ProblemDetail.forStatusAndDetail(
                        status,
                        exception.getMessage()
                ));
    }
}
