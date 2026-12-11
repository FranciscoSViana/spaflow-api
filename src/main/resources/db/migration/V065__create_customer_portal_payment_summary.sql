CREATE VIEW customer_portal_payment_summary AS
SELECT p.id,
       p.tenant_id,
       p.receivable_id,
       r.appointment_id,
       p.amount AS original_amount,
       COALESCE(refunds.total_refunded, 0.00)
                AS refunded_amount,
       p.amount - COALESCE(refunds.total_refunded, 0.00)
                AS net_amount,
       r.currency,
       p.method,
       p.source,
       p.received_at,
       COALESCE(refunds.refund_count, 0)
                AS refund_count,
       refunds.last_refunded_at,
       CASE
           WHEN COALESCE(refunds.total_refunded, 0.00) = 0
               THEN 'RECEIVED'
           WHEN refunds.total_refunded = p.amount
               THEN 'REFUNDED'
           WHEN refunds.total_refunded < p.amount
               THEN 'PARTIALLY_REFUNDED'
           ELSE 'INCONSISTENT'
           END  AS payment_status
FROM financial_payments p
         JOIN financial_receivables r
              ON r.tenant_id = p.tenant_id
                  AND r.id = p.receivable_id
         LEFT JOIN LATERAL (
    SELECT SUM(f.amount)      AS total_refunded,
           COUNT(*)           AS refund_count,
           MAX(f.refunded_at) AS last_refunded_at
    FROM financial_refunds f
    WHERE f.tenant_id = p.tenant_id
      AND f.payment_id = p.id
        ) refunds ON TRUE;
