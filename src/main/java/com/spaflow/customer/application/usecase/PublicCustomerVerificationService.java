package com.spaflow.customer.application.usecase;

import com.spaflow.customer.application.port.out.CustomerVerificationRepositoryPort;
import com.spaflow.customer.domain.model.VerificationChannel;
import com.spaflow.tenant.application.usecase.FindPublicTenantUseCase;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

import static org.springframework.http.HttpStatus.BAD_REQUEST;

@Service
@Transactional(propagation = Propagation.NEVER)
public class PublicCustomerVerificationService {

    private final FindPublicTenantUseCase tenantFinder;

    private final CustomerVerificationRepositoryPort repository;

    private final PublicOtpRateLimitService rateLimit;

    private final CustomerVerificationTransactionalService transactionalService;

    public PublicCustomerVerificationService(
            FindPublicTenantUseCase tenantFinder,
            CustomerVerificationRepositoryPort repository,
            PublicOtpRateLimitService rateLimit,
            CustomerVerificationTransactionalService transactionalService
    ) {

        this.tenantFinder = tenantFinder;
        this.repository = repository;
        this.rateLimit = rateLimit;
        this.transactionalService = transactionalService;
    }

    public record StartCommand(
            String fullName,
            String email,
            String phone,
            VerificationChannel channel
    ) {
    }

    public record StartResult(
            UUID verificationId,
            VerificationChannel channel,
            Instant expiresAt
    ) {
    }

    public record VerifyResult(
            boolean verified,
            String verificationToken,
            Instant tokenExpiresAt
    ) {

        public static VerifyResult invalid() {

            return new VerifyResult(
                    false,
                    null,
                    null
            );
        }

        @Override
        public String toString() {

            return "VerifyResult[" +
                    "verified=" + verified +
                    ", verificationToken=[REDACTED]" +
                    ", tokenExpiresAt=" + tokenExpiresAt +
                    "]";
        }
    }

    public StartResult start(
            String slug,
            StartCommand command
    ) {

        UUID tenantId = tenantFinder.execute(slug).id();

        if (command == null || command.channel() == null) {

            throw new ResponseStatusException(
                    BAD_REQUEST,
                    "Canal de verificação obrigatório"
            );
        }

        String fullName = normalizeName(
                command.fullName()
        );

        String email = normalizeEmail(
                command.email()
        );

        String phone = normalizePhone(
                command.phone()
        );

        VerificationChannel channel = command.channel();

        String destination = destination(
                channel,
                email,
                phone
        );

        rateLimit.enforceSend(
                tenantId,
                channel,
                destination
        );

        return transactionalService.start(
                tenantId,
                fullName,
                email,
                phone,
                channel
        );
    }

    public VerifyResult verify(
            String slug,
            UUID verificationId,
            String submittedCode
    ) {

        UUID tenantId = tenantFinder.execute(slug).id();

        rateLimit.enforceVerify(
                tenantId,
                verificationId
        );

        return transactionalService.verify(
                tenantId,
                verificationId,
                submittedCode
        );
    }

    public boolean resend(
            String slug,
            UUID verificationId
    ) {

        UUID tenantId = tenantFinder.execute(slug).id();

        rateLimit.enforceResend(
                tenantId,
                verificationId
        );

        var optional = repository.find(
                tenantId,
                verificationId
        );

        if (optional.isEmpty()) {
            return false;
        }

        var verification = optional.get();

        if (!transactionalService.canResend(
                verification,
                Instant.now()
        )) {

            return false;
        }

        String destination = destination(
                verification.channel(),
                verification.email(),
                verification.phone()
        );

        rateLimit.enforceSend(
                tenantId,
                verification.channel(),
                destination
        );

        return transactionalService.resend(
                tenantId,
                verificationId
        );
    }

    private String destination(
            VerificationChannel channel,
            String email,
            String phone
    ) {

        return channel == VerificationChannel.EMAIL
                ? email
                : phone;
    }

    private String normalizeName(String value) {

        if (value == null
                || value.isBlank()
                || value.trim().length() > 150) {

            throw new ResponseStatusException(
                    BAD_REQUEST,
                    "Nome inválido"
            );
        }

        return value.trim();
    }

    private String normalizeEmail(String value) {

        if (value == null) {

            throw new ResponseStatusException(
                    BAD_REQUEST,
                    "E-mail obrigatório"
            );
        }

        String email = value.trim()
                .toLowerCase(Locale.ROOT);

        if (email.length() > 254
                || !email.matches(
                "^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$"
        )) {

            throw new ResponseStatusException(
                    BAD_REQUEST,
                    "E-mail inválido"
            );
        }

        return email;
    }

    private String normalizePhone(String value) {

        if (value == null) {

            throw new ResponseStatusException(
                    BAD_REQUEST,
                    "Telefone obrigatório"
            );
        }

        String phone = value.trim();

        if (!phone.matches("^\\+[1-9]\\d{7,14}$")) {

            throw new ResponseStatusException(
                    BAD_REQUEST,
                    "Telefone deve estar no formato E.164"
            );
        }

        return phone;
    }
}
