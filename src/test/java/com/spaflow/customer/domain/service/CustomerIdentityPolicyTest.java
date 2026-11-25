package com.spaflow.customer.domain.service;

import com.spaflow.customer.domain.model.CustomerIdentityDecision;
import com.spaflow.customer.domain.model.VerificationChannel;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class CustomerIdentityPolicyTest {

    private final CustomerIdentityPolicy policy =
            new CustomerIdentityPolicy();

    private final UUID customerA = UUID.randomUUID();

    private final UUID customerB = UUID.randomUUID();

    @Test
    void shouldResolveExistingCustomerByVerifiedEmail() {

        var result = policy.resolve(
                VerificationChannel.EMAIL,
                Optional.of(customerA),
                Set.of(customerA)
        );

        assertEquals(
                CustomerIdentityDecision.Type.EXISTING_CUSTOMER,
                result.type()
        );

        assertEquals(customerA, result.customerId());
    }

    @Test
    void shouldResolveEmailWhenPhoneIsNotRegistered() {

        var result = policy.resolve(
                VerificationChannel.EMAIL,
                Optional.empty(),
                Set.of(customerA)
        );

        assertEquals(customerA, result.customerId());
    }

    @Test
    void shouldRejectUnverifiedPhoneOfExistingCustomer() {

        var result = policy.resolve(
                VerificationChannel.EMAIL,
                Optional.of(customerA),
                Set.of()
        );

        assertConflict(result);
    }

    @Test
    void shouldRejectEmailAndPhoneOfDifferentCustomers() {

        var result = policy.resolve(
                VerificationChannel.EMAIL,
                Optional.of(customerA),
                Set.of(customerB)
        );

        assertConflict(result);
    }

    @Test
    void shouldRejectAmbiguousEmail() {

        var result = policy.resolve(
                VerificationChannel.EMAIL,
                Optional.of(customerA),
                Set.of(customerA, customerB)
        );

        assertConflict(result);
    }

    @Test
    void shouldAllowNewCustomerWithVerifiedEmail() {

        var result = policy.resolve(
                VerificationChannel.EMAIL,
                Optional.empty(),
                Set.of()
        );

        assertNewCustomer(result);
    }

    @Test
    void shouldResolveExistingCustomerByVerifiedPhone() {

        var result = policy.resolve(
                VerificationChannel.SMS,
                Optional.of(customerA),
                Set.of(customerA)
        );

        assertEquals(
                CustomerIdentityDecision.Type.EXISTING_CUSTOMER,
                result.type()
        );

        assertEquals(customerA, result.customerId());
    }

    @Test
    void shouldResolveVerifiedPhoneWithUnknownEmail() {

        var result = policy.resolve(
                VerificationChannel.SMS,
                Optional.of(customerA),
                Set.of()
        );

        assertEquals(customerA, result.customerId());
    }

    @Test
    void shouldRejectUnverifiedEmailOfAnotherCustomer() {

        var result = policy.resolve(
                VerificationChannel.SMS,
                Optional.of(customerA),
                Set.of(customerB)
        );

        assertConflict(result);
    }

    @Test
    void shouldRejectNewPhoneWithExistingEmail() {

        var result = policy.resolve(
                VerificationChannel.SMS,
                Optional.empty(),
                Set.of(customerA)
        );

        assertConflict(result);
    }

    @Test
    void shouldAllowNewCustomerWithVerifiedPhone() {

        var result = policy.resolve(
                VerificationChannel.SMS,
                Optional.empty(),
                Set.of()
        );

        assertNewCustomer(result);
    }

    @Test
    void shouldRejectSharedEmailWithVerifiedPhone() {

        var result = policy.resolve(
                VerificationChannel.SMS,
                Optional.of(customerA),
                Set.of(customerA, customerB)
        );

        assertConflict(result);
    }

    @Test
    void shouldRejectNullVerificationChannel() {

        assertThrows(
                NullPointerException.class,
                () -> policy.resolve(
                        null,
                        Optional.empty(),
                        Set.of()
                )
        );
    }

    @Test
    void shouldRejectExistingDecisionWithoutCustomerId() {

        assertThrows(
                IllegalArgumentException.class,
                () -> CustomerIdentityDecision.existing(null)
        );
    }

    private void assertConflict(
            CustomerIdentityDecision result
    ) {

        assertEquals(
                CustomerIdentityDecision.Type.CONFLICT,
                result.type()
        );

        assertNull(result.customerId());
    }

    private void assertNewCustomer(
            CustomerIdentityDecision result
    ) {

        assertEquals(
                CustomerIdentityDecision.Type.NEW_CUSTOMER,
                result.type()
        );

        assertNull(result.customerId());
    }
}
