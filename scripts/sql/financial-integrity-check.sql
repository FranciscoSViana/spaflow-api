BEGIN
TRANSACTION ISOLATION LEVEL REPEATABLE READ READ ONLY;

WITH receivable_payments AS (SELECT tenant_id,
                                    receivable_id,
                                    SUM(amount) AS total_paid
                             FROM financial_payments
                             GROUP BY tenant_id, receivable_id),

     receivable_refunds AS (SELECT p.tenant_id,
                                   p.receivable_id,
                                   SUM(r.amount) AS total_refunded
                            FROM financial_refunds r
                                     JOIN financial_payments p
                                          ON p.tenant_id = r.tenant_id
                                              AND p.id = r.payment_id
                            GROUP BY p.tenant_id, p.receivable_id),

     receivable_balances AS (SELECT r.id,
                                    r.tenant_id,
                                    r.status,
                                    r.original_amount,
                                    r.discount_amount,

                                    r.original_amount
                                        - r.discount_amount             AS net_amount,

                                    COALESCE(p.total_paid, 0)           AS total_paid,

                                    COALESCE(f.total_refunded, 0)       AS total_refunded,

                                    COALESCE(p.total_paid, 0)
                                        - COALESCE(f.total_refunded, 0) AS net_paid

                             FROM financial_receivables r

                                      LEFT JOIN receivable_payments p
                                                ON p.tenant_id = r.tenant_id
                                                    AND p.receivable_id = r.id

                                      LEFT JOIN receivable_refunds f
                                                ON f.tenant_id = r.tenant_id
                                                    AND f.receivable_id = r.id),

     expense_payments AS (SELECT tenant_id,
                                 expense_id,
                                 SUM(amount) AS total_paid
                          FROM financial_expense_payments
                          GROUP BY tenant_id, expense_id),

     expense_reversals AS (SELECT p.tenant_id,
                                  p.expense_id,
                                  SUM(r.amount) AS total_reversed

                           FROM financial_expense_reversals r

                                    JOIN financial_expense_payments p
                                         ON p.tenant_id = r.tenant_id
                                             AND p.id = r.payment_id

                           GROUP BY p.tenant_id, p.expense_id),

     expense_balances AS (SELECT e.id,
                                 e.tenant_id,
                                 e.amount,
                                 e.status,
                                 e.version,

                                 COALESCE(p.total_paid, 0)           AS total_paid,

                                 COALESCE(r.total_reversed, 0)       AS total_reversed,

                                 COALESCE(p.total_paid, 0)
                                     - COALESCE(r.total_reversed, 0) AS net_paid

                          FROM financial_expenses e

                                   LEFT JOIN expense_payments p
                                             ON p.tenant_id = e.tenant_id
                                                 AND p.expense_id = e.id

                                   LEFT JOIN expense_reversals r
                                             ON r.tenant_id = e.tenant_id
                                                 AND r.expense_id = e.id),

     history_versions AS (SELECT tenant_id,
                                 expense_id,
                                 COUNT(*)             AS event_count,
                                 MIN(expense_version) AS first_version,
                                 MAX(expense_version) AS last_version

                          FROM financial_expense_history

                          GROUP BY tenant_id, expense_id),

     checks AS (SELECT 'F01_RECEIVABLE_INVALID_BALANCE' AS check_name,
                       COUNT(*)                         AS inconsistencies

                FROM receivable_balances

                WHERE net_paid < 0
                   OR net_paid > net_amount
                   OR discount_amount < 0
                   OR discount_amount > original_amount

                UNION ALL

                SELECT 'F02_CUSTOMER_PAYMENT_EXCESS_REFUND',
                       COUNT(*)

                FROM financial_payments p

                WHERE (SELECT COALESCE(SUM(r.amount), 0)
                       FROM financial_refunds r
                       WHERE r.tenant_id = p.tenant_id
                         AND r.payment_id = p.id) > p.amount

                UNION ALL

                SELECT 'F03_RECEIVABLE_STATUS_MISMATCH',
                       COUNT(*)

                FROM receivable_balances

                WHERE (
                    status = 'OPEN'
                        AND (
                        net_paid <> 0
                            OR net_amount = 0
                        )
                    )
                   OR (
                    status = 'PARTIALLY_PAID'
                        AND (
                        net_paid <= 0
                            OR net_paid >= net_amount
                        )
                    )
                   OR (
                    status = 'PAID'
                        AND net_paid <> net_amount
                    )
                   OR (
                    status = 'CANCELLED'
                        AND net_paid <> 0
                    )

                UNION ALL

                SELECT 'F04_EXPENSE_INVALID_BALANCE',
                       COUNT(*)

                FROM expense_balances

                WHERE net_paid < 0
                   OR net_paid > amount

                UNION ALL

                SELECT 'F05_EXPENSE_PAYMENT_EXCESS_REVERSAL',
                       COUNT(*)

                FROM financial_expense_payments p

                WHERE (SELECT COALESCE(SUM(r.amount), 0)
                       FROM financial_expense_reversals r
                       WHERE r.tenant_id = p.tenant_id
                         AND r.payment_id = p.id) > p.amount

                UNION ALL

                SELECT 'F06_EXPENSE_STATUS_MISMATCH',
                       COUNT(*)

                FROM expense_balances

                WHERE (
                    status IN (
                               'PENDING_APPROVAL',
                               'APPROVED',
                               'CANCELLED'
                        )
                        AND net_paid <> 0
                    )
                   OR (
                    status = 'PARTIALLY_PAID'
                        AND (
                        net_paid <= 0
                            OR net_paid >= amount
                        )
                    )
                   OR (
                    status = 'PAID'
                        AND net_paid <> amount
                    )

                UNION ALL

                SELECT 'F07_EXPENSE_HISTORY_VERSION_MISMATCH',
                       COUNT(*)

                FROM financial_expenses e

                         LEFT JOIN history_versions h
                                   ON h.tenant_id = e.tenant_id
                                       AND h.expense_id = e.id

                WHERE h.expense_id IS NULL
                   OR h.first_version <> 0
                   OR h.last_version <> e.version
                   OR h.event_count <> e.version + 1

                UNION ALL

                SELECT 'F08_EXPENSE_LATEST_HISTORY_STATUS_MISMATCH',
                       COUNT(*)

                FROM financial_expenses e

                         LEFT JOIN financial_expense_history h
                                   ON h.tenant_id = e.tenant_id
                                       AND h.expense_id = e.id
                                       AND h.expense_version = e.version

                WHERE h.id IS NULL
                   OR h.new_status <> e.status

                UNION ALL

                SELECT 'F09_EXPENSE_PAYMENT_WITHOUT_HISTORY',
                       COUNT(*)

                FROM financial_expense_payments p

                WHERE NOT EXISTS (SELECT 1
                                  FROM financial_expense_history h
                                  WHERE h.tenant_id = p.tenant_id
                                    AND h.expense_id = p.expense_id
                                    AND h.payment_id = p.id
                                    AND h.event_type = 'PAYMENT_REGISTERED')

                UNION ALL

                SELECT 'F10_EXPENSE_REVERSAL_WITHOUT_HISTORY',
                       COUNT(*)

                FROM financial_expense_reversals r

                WHERE NOT EXISTS (SELECT 1
                                  FROM financial_expense_history h
                                  WHERE h.tenant_id = r.tenant_id
                                    AND h.reversal_id = r.id
                                    AND h.payment_id = r.payment_id
                                    AND h.event_type = 'PAYMENT_REVERSED')

                UNION ALL

                SELECT 'F11_CUSTOMER_REFUND_BEFORE_PAYMENT',
                       COUNT(*)

                FROM financial_refunds r

                         JOIN financial_payments p
                              ON p.tenant_id = r.tenant_id
                                  AND p.id = r.payment_id

                WHERE r.refunded_at < p.received_at

                UNION ALL

                SELECT 'F12_EXPENSE_REVERSAL_BEFORE_PAYMENT',
                       COUNT(*)

                FROM financial_expense_reversals r

                         JOIN financial_expense_payments p
                              ON p.tenant_id = r.tenant_id
                                  AND p.id = r.payment_id

                WHERE r.reversed_at < p.paid_at

                UNION ALL

                SELECT 'F13_REVERSAL_PERMISSION_MISSING',

                       CASE
                           WHEN EXISTS (SELECT 1
                                        FROM access_permissions
                                        WHERE code =
                                              'tenant.finance.expense.reversal.execute'
                                          AND scope = 'TENANT')
                               THEN 0
                           ELSE 1
                           END::BIGINT

                UNION ALL

                SELECT 'F14_DEFAULT_ROLE_REVERSAL_PERMISSION',
                       COUNT(*)

                FROM access_roles r

                         JOIN access_role_permissions rp
                              ON rp.role_id = r.id

                WHERE r.system_role = TRUE
                  AND r.tenant_id IS NOT NULL
                  AND r.code IN (
                                 'TENANT_ADMIN',
                                 'TENANT_MANAGER',
                                 'TENANT_STAFF'
                    )
                  AND rp.permission_code =
                      'tenant.finance.expense.reversal.execute'

                UNION ALL

                SELECT 'F15_EXPENSE_HISTORY_CHAIN_MISMATCH',
                       COUNT(*)

                FROM financial_expense_history current_event

                         LEFT JOIN financial_expense_history previous_event
                                   ON previous_event.tenant_id =
                                      current_event.tenant_id
                                       AND previous_event.expense_id =
                                           current_event.expense_id
                                       AND previous_event.expense_version =
                                           current_event.expense_version - 1

                WHERE current_event.expense_version > 0

                  AND (
                    previous_event.id IS NULL
                        OR current_event.previous_status
                        IS DISTINCT FROM previous_event.new_status
                    ))

SELECT check_name,
       inconsistencies,

       CASE
           WHEN inconsistencies = 0 THEN 'PASS'
           ELSE 'FAIL'
           END AS result

FROM checks

UNION ALL

SELECT 'TOTAL',
       SUM(inconsistencies),

       CASE
           WHEN SUM(inconsistencies) = 0 THEN 'PASS'
           ELSE 'FAIL'
           END

FROM checks

ORDER BY check_name;

COMMIT;
