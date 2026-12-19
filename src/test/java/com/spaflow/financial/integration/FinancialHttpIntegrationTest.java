package com.spaflow.financial.integration;

import com.spaflow.financial.application.port.in.FinancialUseCase;
import com.spaflow.financial.domain.model.FinancialReceivable;
import com.spaflow.shared.support.CatalogVisibilityHttpIntegrationTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class FinancialHttpIntegrationTest
        extends CatalogVisibilityHttpIntegrationTestSupport {

    private static final String BASE =
            "/api/v1/financial";

    @Autowired
    private FinancialUseCase financial;

    @BeforeEach
    void configureFinancialPermissions() {

        grantFinancialPermissions(
                managerA,
                tenantA.tenantId()
        );

        grantFinancialPermissions(
                managerB,
                tenantB.tenantId()
        );
    }

    private void grantFinancialPermissions(
            UUID userId,
            UUID tenantId
    ) {

        grantPermission(
                userId,
                tenantId,
                "tenant.finance.read"
        );

        grantPermission(
                userId,
                tenantId,
                "tenant.finance.manage"
        );

        grantPermission(
                userId,
                tenantId,
                "tenant.finance.discount.manage"
        );

        grantPermission(
                userId,
                tenantId,
                "tenant.finance.payment.execute"
        );

        grantPermission(
                userId,
                tenantId,
                "tenant.finance.refund.execute"
        );
    }

    private UUID confirmedBooking()
            throws Exception {

        var booking = createPublicBooking(tenantA);

        int updated = jdbc.update(
                """
                        UPDATE appointments
                        SET status = 'CONFIRMED',
                            updated_at = NOW()
                        WHERE tenant_id = ?
                          AND id = ?
                          AND status = 'PENDING_CONFIRMATION'
                        """,
                tenantA.tenantId(),
                booking.bookingId()
        );

        assertThat(updated).isEqualTo(1);

        return booking.bookingId();
    }

    private FinancialReceivable createReceivable()
            throws Exception {

        return financial.createReceivable(
                tenantA.tenantId(),
                confirmedBooking()
        ).value();
    }

    private String key() {

        return UUID.randomUUID().toString();
    }

    private String receivablePath(UUID id) {

        return BASE + "/receivables/" + id;
    }

    private String paymentBody(String amount) {

        return """
                {
                    "amount": %s,
                    "method": "PIX"
                }
                """.formatted(amount);
    }

    private String refundBody(String amount) {

        return """
                {
                    "amount": %s,
                    "reason": "Estorno de homologação"
                }
                """.formatted(amount);
    }

    private UUID registerPayment(
            UUID receivableId,
            String amount
    ) throws Exception {

        var result = mvc.perform(
                        post(
                                receivablePath(receivableId)
                                        + "/payments"
                        )
                                .with(identity(
                                        managerA,
                                        tenantA.tenantId()
                                ))
                                .header("Idempotency-Key", key())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(paymentBody(amount))
                )
                .andExpect(status().isCreated())
                .andReturn();

        var json = mapper.readTree(
                result.getResponse().getContentAsString()
        );

        return UUID.fromString(
                json.get("id").asString()
        );
    }

    @Test
    void shouldRejectAnonymousFinancialRequest()
            throws Exception {

        mvc.perform(
                        get(BASE + "/receivables")
                )
                .andExpect(status().isUnauthorized());
    }

    @Test
    void shouldRejectUserWithoutFinancialReadPermission()
            throws Exception {

        mvc.perform(
                        get(BASE + "/receivables")
                                .with(identity(
                                        readerA,
                                        tenantA.tenantId()
                                ))
                )
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldCreateReceivableThroughHttp()
            throws Exception {

        UUID bookingId = confirmedBooking();

        mvc.perform(
                        post(BASE + "/receivables")
                                .with(identity(
                                        managerA,
                                        tenantA.tenantId()
                                ))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {
                                            "appointmentId": "%s"
                                        }
                                        """.formatted(bookingId))
                )
                .andExpect(status().isCreated())
                .andExpect(header().string(
                        "Idempotency-Replayed",
                        "false"
                ))
                .andExpect(jsonPath("$.recordNumber").isString())
                .andExpect(jsonPath("$.appointmentRecordNumber").value(
                        jdbc.queryForObject("SELECT CAST(record_number AS text) FROM appointments WHERE tenant_id = ? AND id = ?",
                                String.class, tenantA.tenantId(), bookingId)))
                .andExpect(jsonPath("$.appointmentId")
                        .value(bookingId.toString()))
                .andExpect(jsonPath("$.originalAmount")
                        .value(150.0))
                .andExpect(jsonPath("$.status")
                        .value("OPEN"));
    }

    @Test
    void shouldReplayReceivableCreationThroughHttp()
            throws Exception {

        var receivable = createReceivable();

        mvc.perform(
                        post(BASE + "/receivables")
                                .with(identity(
                                        managerA,
                                        tenantA.tenantId()
                                ))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {
                                            "appointmentId": "%s"
                                        }
                                        """.formatted(
                                        receivable.appointmentId()
                                ))
                )
                .andExpect(status().isOk())
                .andExpect(header().string(
                        "Idempotency-Replayed",
                        "true"
                ))
                .andExpect(jsonPath("$.id")
                        .value(receivable.id().toString()));
    }

    @Test
    void shouldReadReceivableDetails()
            throws Exception {

        var receivable = createReceivable();

        mvc.perform(
                        get(receivablePath(receivable.id()))
                                .with(identity(
                                        managerA,
                                        tenantA.tenantId()
                                ))
                )
                .andExpect(status().isOk())
                .andExpect(header().string(
                        "Cache-Control",
                        "no-store"
                ))
                .andExpect(jsonPath("$.netAmount")
                        .value(150.0))
                .andExpect(jsonPath("$.collectibleAmount")
                        .value(150.0))
                .andExpect(jsonPath("$.netPaid")
                        .value(0.0));
    }

    @Test
    void shouldListReceivablesWithPagination()
            throws Exception {

        var receivable = createReceivable();

        mvc.perform(
                        get(BASE + "/receivables")
                                .param("page", "0")
                                .param("size", "1")
                                .with(identity(
                                        managerA,
                                        tenantA.tenantId()
                                ))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()")
                        .value(1))
                .andExpect(jsonPath("$.content[0].id")
                        .value(receivable.id().toString()))
                .andExpect(jsonPath("$.page")
                        .value(0))
                .andExpect(jsonPath("$.size")
                        .value(1));
    }

    @Test
    void shouldFilterReceivablesByAppointmentAndStatus()
            throws Exception {

        var receivable = createReceivable();

        mvc.perform(
                        get(BASE + "/receivables")
                                .param(
                                        "appointmentId",
                                        receivable.appointmentId()
                                                .toString()
                                )
                                .param("status", "OPEN")
                                .with(identity(
                                        managerA,
                                        tenantA.tenantId()
                                ))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()")
                        .value(1))
                .andExpect(jsonPath("$.content[0].id")
                        .value(receivable.id().toString()));
    }

    @Test
    void shouldRejectInvalidPageSize()
            throws Exception {

        mvc.perform(
                        get(BASE + "/receivables")
                                .param("size", "101")
                                .with(identity(
                                        managerA,
                                        tenantA.tenantId()
                                ))
                )
                .andExpect(status().isBadRequest());
    }

    @Test
    void shouldRejectNegativePage()
            throws Exception {

        mvc.perform(
                        get(BASE + "/receivables")
                                .param("page", "-1")
                                .with(identity(
                                        managerA,
                                        tenantA.tenantId()
                                ))
                )
                .andExpect(status().isBadRequest());
    }

    @Test
    void shouldRegisterPaymentThroughHttp()
            throws Exception {

        var receivable = createReceivable();

        mvc.perform(
                        post(
                                receivablePath(receivable.id())
                                        + "/payments"
                        )
                                .with(identity(
                                        managerA,
                                        tenantA.tenantId()
                                ))
                                .header("Idempotency-Key", key())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(paymentBody("50.00"))
                )
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.amount")
                        .value(50.0))
                .andExpect(jsonPath("$.method")
                        .value("PIX"))
                .andExpect(jsonPath("$.recordNumber").isString())
                .andExpect(jsonPath("$.receivableRecordNumber").isString())
                .andExpect(jsonPath("$.createdByActor.recordNumber").value(actorNumber()))
                .andExpect(jsonPath("$.createdByActor.fullName").value(actorName()))
                .andExpect(jsonPath("$.createdBy")
                        .value(managerA.toString()))
                .andExpect(jsonPath("$.requestFingerprint")
                        .doesNotExist())
                .andExpect(jsonPath("$.idempotencyKey")
                        .doesNotExist());
    }

    @Test
    void shouldReplayPaymentThroughHttp()
            throws Exception {

        var receivable = createReceivable();

        String key = key();

        String path =
                receivablePath(receivable.id()) + "/payments";

        mvc.perform(
                        post(path)
                                .with(identity(
                                        managerA,
                                        tenantA.tenantId()
                                ))
                                .header("Idempotency-Key", key)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(paymentBody("50.00"))
                )
                .andExpect(status().isCreated());

        mvc.perform(
                        post(path)
                                .with(identity(
                                        managerA,
                                        tenantA.tenantId()
                                ))
                                .header("Idempotency-Key", key)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(paymentBody("50.00"))
                )
                .andExpect(status().isOk())
                .andExpect(header().string(
                        "Idempotency-Replayed",
                        "true"
                ));
    }

    @Test
    void shouldRejectPaymentIdempotencyConflict()
            throws Exception {

        var receivable = createReceivable();

        String key = key();

        String path =
                receivablePath(receivable.id()) + "/payments";

        mvc.perform(
                        post(path)
                                .with(identity(
                                        managerA,
                                        tenantA.tenantId()
                                ))
                                .header("Idempotency-Key", key)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(paymentBody("50.00"))
                )
                .andExpect(status().isCreated());

        mvc.perform(
                        post(path)
                                .with(identity(
                                        managerA,
                                        tenantA.tenantId()
                                ))
                                .header("Idempotency-Key", key)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(paymentBody("60.00"))
                )
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code")
                        .value("IDEMPOTENCY_CONFLICT"));
    }

    @Test
    void shouldRejectPaymentWithoutIdempotencyKey()
            throws Exception {

        var receivable = createReceivable();

        mvc.perform(
                        post(
                                receivablePath(receivable.id())
                                        + "/payments"
                        )
                                .with(identity(
                                        managerA,
                                        tenantA.tenantId()
                                ))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(paymentBody("50.00"))
                )
                .andExpect(status().isBadRequest());
    }

    @Test
    void shouldRejectNegativePayment()
            throws Exception {

        var receivable = createReceivable();

        mvc.perform(
                        post(
                                receivablePath(receivable.id())
                                        + "/payments"
                        )
                                .with(identity(
                                        managerA,
                                        tenantA.tenantId()
                                ))
                                .header("Idempotency-Key", key())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(paymentBody("-1.00"))
                )
                .andExpect(status().isBadRequest());
    }

    @Test
    void shouldRejectPaymentWithInvalidScale()
            throws Exception {

        var receivable = createReceivable();

        mvc.perform(
                        post(
                                receivablePath(receivable.id())
                                        + "/payments"
                        )
                                .with(identity(
                                        managerA,
                                        tenantA.tenantId()
                                ))
                                .header("Idempotency-Key", key())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(paymentBody("10.001"))
                )
                .andExpect(status().isBadRequest());
    }

    @Test
    void shouldRejectPaymentWithoutExecutionPermission()
            throws Exception {

        var receivable = createReceivable();

        grantPermission(
                readerA,
                tenantA.tenantId(),
                "tenant.finance.read"
        );

        mvc.perform(
                        post(
                                receivablePath(receivable.id())
                                        + "/payments"
                        )
                                .with(identity(
                                        readerA,
                                        tenantA.tenantId()
                                ))
                                .header("Idempotency-Key", key())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(paymentBody("50.00"))
                )
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldApplyDiscountThroughHttp()
            throws Exception {

        var receivable = createReceivable();

        mvc.perform(
                        post(
                                receivablePath(receivable.id())
                                        + "/discounts"
                        )
                                .with(identity(
                                        managerA,
                                        tenantA.tenantId()
                                ))
                                .header("Idempotency-Key", key())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {
                                            "discount": 20.00,
                                            "reason": "Desconto autorizado"
                                        }
                                        """)
                )
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.previousDiscount")
                        .value(0.0))
                .andExpect(jsonPath("$.newDiscount")
                        .value(20.0))
                .andExpect(jsonPath("$.receivableRecordNumber").isString())
                .andExpect(jsonPath("$.createdByActor.recordNumber").value(actorNumber()))
                .andExpect(jsonPath("$.createdByActor.fullName").value(actorName()))
                .andExpect(jsonPath("$.createdBy")
                        .value(managerA.toString()));
    }

    @Test
    void shouldRejectDiscountWithoutPermission()
            throws Exception {

        var receivable = createReceivable();

        mvc.perform(
                        post(
                                receivablePath(receivable.id())
                                        + "/discounts"
                        )
                                .with(identity(
                                        readerA,
                                        tenantA.tenantId()
                                ))
                                .header("Idempotency-Key", key())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {
                                            "discount": 20.00,
                                            "reason": "Desconto indevido"
                                        }
                                        """)
                )
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldRegisterRefundThroughHttp()
            throws Exception {

        var receivable = createReceivable();

        UUID paymentId = registerPayment(
                receivable.id(),
                "50.00"
        );

        mvc.perform(
                        post(
                                BASE + "/payments/"
                                        + paymentId
                                        + "/refunds"
                        )
                                .with(identity(
                                        managerA,
                                        tenantA.tenantId()
                                ))
                                .header("Idempotency-Key", key())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(refundBody("20.00"))
                )
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.amount")
                        .value(20.0))
                .andExpect(jsonPath("$.paymentId")
                        .value(paymentId.toString()))
                .andExpect(jsonPath("$.recordNumber").isString())
                .andExpect(jsonPath("$.paymentRecordNumber").isString())
                .andExpect(jsonPath("$.createdByActor.recordNumber").value(actorNumber()))
                .andExpect(jsonPath("$.createdByActor.fullName").value(actorName()))
                .andExpect(jsonPath("$.createdBy")
                        .value(managerA.toString()));
    }

    @Test
    void shouldRejectRefundWithOnlyPaymentPermission()
            throws Exception {

        var receivable = createReceivable();

        UUID paymentId = registerPayment(
                receivable.id(),
                "50.00"
        );

        grantPermission(
                readerA,
                tenantA.tenantId(),
                "tenant.finance.payment.execute"
        );

        mvc.perform(
                        post(
                                BASE + "/payments/"
                                        + paymentId
                                        + "/refunds"
                        )
                                .with(identity(
                                        readerA,
                                        tenantA.tenantId()
                                ))
                                .header("Idempotency-Key", key())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(refundBody("20.00"))
                )
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldListPaymentHistory()
            throws Exception {

        var receivable = createReceivable();

        registerPayment(
                receivable.id(),
                "50.00"
        );

        mvc.perform(
                        get(
                                receivablePath(receivable.id())
                                        + "/payments"
                        )
                                .with(identity(
                                        managerA,
                                        tenantA.tenantId()
                                ))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()")
                        .value(1))
                .andExpect(jsonPath("$.content[0].amount")
                        .value(50.0))
                .andExpect(jsonPath(
                        "$.content[0].requestFingerprint"
                ).doesNotExist());
    }

    @Test
    void shouldListRefundHistory()
            throws Exception {

        var receivable = createReceivable();

        UUID paymentId = registerPayment(
                receivable.id(),
                "50.00"
        );

        mvc.perform(
                        post(
                                BASE + "/payments/"
                                        + paymentId
                                        + "/refunds"
                        )
                                .with(identity(
                                        managerA,
                                        tenantA.tenantId()
                                ))
                                .header("Idempotency-Key", key())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(refundBody("20.00"))
                )
                .andExpect(status().isCreated());

        mvc.perform(
                        get(
                                receivablePath(receivable.id())
                                        + "/refunds"
                        )
                                .with(identity(
                                        managerA,
                                        tenantA.tenantId()
                                ))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()")
                        .value(1))
                .andExpect(jsonPath("$.content[0].amount")
                        .value(20.0));
    }

    @Test
    void shouldListDiscountHistory()
            throws Exception {

        var receivable = createReceivable();

        mvc.perform(
                        post(
                                receivablePath(receivable.id())
                                        + "/discounts"
                        )
                                .with(identity(
                                        managerA,
                                        tenantA.tenantId()
                                ))
                                .header("Idempotency-Key", key())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {
                                            "discount": 20.00,
                                            "reason": "Desconto autorizado"
                                        }
                                        """)
                )
                .andExpect(status().isCreated());

        mvc.perform(
                        get(
                                receivablePath(receivable.id())
                                        + "/discounts"
                        )
                                .with(identity(
                                        managerA,
                                        tenantA.tenantId()
                                ))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()")
                        .value(1))
                .andExpect(jsonPath("$.content[0].newDiscount")
                        .value(20.0));
    }

    @Test
    void shouldRejectCrossTenantReceivableRead()
            throws Exception {

        var receivable = createReceivable();

        mvc.perform(
                        get(receivablePath(receivable.id()))
                                .with(identity(
                                        managerB,
                                        tenantB.tenantId()
                                ))
                )
                .andExpect(status().isNotFound());
    }

    @Test
    void shouldNotListAnotherTenantReceivables()
            throws Exception {

        var receivable = createReceivable();

        mvc.perform(
                        get(BASE + "/receivables")
                                .param(
                                        "appointmentId",
                                        receivable.appointmentId()
                                                .toString()
                                )
                                .with(identity(
                                        managerB,
                                        tenantB.tenantId()
                                ))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()")
                        .value(0));
    }

    @Test
    void shouldRejectCrossTenantHistories()
            throws Exception {

        var receivable = createReceivable();

        for (String history : new String[]{
                "payments",
                "refunds",
                "discounts"
        }) {

            mvc.perform(
                            get(
                                    receivablePath(receivable.id())
                                            + "/" + history
                            )
                                    .with(identity(
                                            managerB,
                                            tenantB.tenantId()
                                    ))
                    )
                    .andExpect(status().isNotFound());
        }
    }

    @Test
    void shouldRejectCrossTenantPayment()
            throws Exception {

        var receivable = createReceivable();

        mvc.perform(
                        post(
                                receivablePath(receivable.id())
                                        + "/payments"
                        )
                                .with(identity(
                                        managerB,
                                        tenantB.tenantId()
                                ))
                                .header("Idempotency-Key", key())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(paymentBody("50.00"))
                )
                .andExpect(status().isNotFound());
    }

    @Test
    void shouldRejectCrossTenantDiscount()
            throws Exception {

        var receivable = createReceivable();

        mvc.perform(
                        post(
                                receivablePath(receivable.id())
                                        + "/discounts"
                        )
                                .with(identity(
                                        managerB,
                                        tenantB.tenantId()
                                ))
                                .header("Idempotency-Key", key())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {
                                            "discount": 20.00,
                                            "reason": "Desconto indevido"
                                        }
                                        """)
                )
                .andExpect(status().isNotFound());
    }

    @Test
    void shouldRejectCrossTenantRefund()
            throws Exception {

        var receivable = createReceivable();

        UUID paymentId = registerPayment(
                receivable.id(),
                "50.00"
        );

        mvc.perform(
                        post(
                                BASE + "/payments/"
                                        + paymentId
                                        + "/refunds"
                        )
                                .with(identity(
                                        managerB,
                                        tenantB.tenantId()
                                ))
                                .header("Idempotency-Key", key())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(refundBody("20.00"))
                )
                .andExpect(status().isNotFound());
    }

    @Test
    void shouldRejectCrossTenantReceivableCreation()
            throws Exception {

        UUID bookingId = confirmedBooking();

        mvc.perform(
                        post(BASE + "/receivables")
                                .with(identity(
                                        managerB,
                                        tenantB.tenantId()
                                ))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {
                                            "appointmentId": "%s"
                                        }
                                        """.formatted(bookingId))
                )
                .andExpect(status().isNotFound());
    }

    private String actorNumber() {
        return jdbc.queryForObject("""
                SELECT CAST(record_number AS text) FROM tenant_memberships
                WHERE tenant_id = ? AND user_id = ?
                """, String.class, tenantA.tenantId(), managerA);
    }

    private String actorName() {
        return jdbc.queryForObject("SELECT full_name FROM users WHERE id = ?", String.class, managerA);
    }
}
