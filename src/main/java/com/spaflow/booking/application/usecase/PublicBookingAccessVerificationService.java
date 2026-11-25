package com.spaflow.booking.application.usecase;

import com.spaflow.booking.domain.model.PublicBookingAccessContact;
import com.spaflow.tenant.application.usecase.FindPublicTenantUseCase;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
@Transactional(propagation = Propagation.NEVER)
public class PublicBookingAccessVerificationService {

    private final FindPublicTenantUseCase tenantFinder;

    private final PublicBookingAccessRateLimitService rateLimit;

    private final MatchPublicBookingVerifiedContactUseCase
            matchContact;

    private final PublicBookingAccessVerificationTransactionalService
            transactionalService;

    public PublicBookingAccessVerificationService(
            FindPublicTenantUseCase tenantFinder,
            PublicBookingAccessRateLimitService rateLimit,
            MatchPublicBookingVerifiedContactUseCase matchContact,
            PublicBookingAccessVerificationTransactionalService
                    transactionalService
    ) {
        this.tenantFinder = tenantFinder;
        this.rateLimit = rateLimit;
        this.matchContact = matchContact;
        this.transactionalService = transactionalService;
    }

    public PublicBookingAccessVerificationTransactionalService
            .StartResult start(
            String slug,
            UUID bookingId,
            String submittedContact
    ) {

        UUID tenantId = tenantFinder.execute(slug).id();

        PublicBookingAccessContact contact =
                PublicBookingAccessContact.parse(
                        submittedContact
                );

        rateLimit.enforceStart(
                tenantId,
                bookingId
        );

        rateLimit.enforceSend(
                tenantId,
                contact.channel(),
                contact.destination()
        );

        return transactionalService.start(
                tenantId,
                bookingId,
                contact.destination()
        );
    }

    public PublicBookingAccessVerificationTransactionalService
            .VerifyResult verify(
            String slug,
            UUID bookingId,
            UUID verificationId,
            String code
    ) {

        UUID tenantId = tenantFinder.execute(slug).id();

        rateLimit.enforceVerify(
                tenantId,
                bookingId,
                verificationId
        );

        return transactionalService.verify(
                tenantId,
                bookingId,
                verificationId,
                code
        );
    }

    public void resend(
            String slug,
            UUID bookingId,
            UUID verificationId,
            String submittedContact
    ) {

        UUID tenantId = tenantFinder.execute(slug).id();

        PublicBookingAccessContact contact =
                PublicBookingAccessContact.parse(
                        submittedContact
                );

        rateLimit.enforceResend(
                tenantId,
                bookingId,
                verificationId
        );

        rateLimit.enforceSend(
                tenantId,
                contact.channel(),
                contact.destination()
        );

        var verifiedContact = matchContact.execute(
                tenantId,
                bookingId,
                contact.destination()
        );

        if (verifiedContact.isEmpty()) {
            return;
        }

        if (verifiedContact.get().channel()
                != contact.channel()) {
            return;
        }

        transactionalService.resend(
                tenantId,
                bookingId,
                verificationId
        );
    }
}
