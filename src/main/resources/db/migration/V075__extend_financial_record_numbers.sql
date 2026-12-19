-- F7.7.D.2 - Numeracao dos registros financeiros.
-- UUIDs permanecem como chaves primarias e estrangeiras.
-- Reutiliza a infraestrutura das migrations V073 e V074.

DO
$migration$
DECLARE
entity RECORD;
BEGIN
FOR entity IN
SELECT *
FROM (VALUES ('financial_receivables', 'financial_receivable'),
             ('financial_payments', 'financial_payment'),
             ('financial_refunds', 'financial_refund'),
             ('financial_expense_categories', 'financial_expense_category'),
             ('financial_expenses', 'financial_expense'),
             ('financial_expense_payments', 'financial_expense_payment'),
             ('financial_expense_reversals', 'financial_expense_reversal')) AS entities(table_name, record_type) LOOP
        -- Impede escritas concorrentes durante o backfill.
        EXECUTE format(
            'LOCK TABLE %I IN ACCESS EXCLUSIVE MODE',
            entity.table_name
        );

EXECUTE format(
        'ALTER TABLE %I ADD COLUMN record_number BIGINT',
        entity.table_name
        );

-- Numeracao deterministica dos registros existentes.
EXECUTE format(
        $sql$ WITH numbered AS (
                    SELECT
                        id,
                        tenant_id,
                        row_number() OVER (
                            PARTITION BY tenant_id
                            ORDER BY created_at, id
                        ) AS number
                    FROM %I
                )
                UPDATE %I AS target
                SET record_number = numbered.number
                FROM numbered
                WHERE target.id = numbered.id
                  AND target.tenant_id = numbered.tenant_id
            $sql$,
        entity.table_name,
        entity.table_name
        );

-- Inicializa o contador de cada estabelecimento.
EXECUTE format(
        $sql$ INSERT INTO tenant_record_counters (
                    tenant_id,
                    record_type,
                    last_number
                )
                SELECT
                    tenant_id,
    %L, MAX(record_number) FROM %I
                GROUP BY tenant_id
            $sql$,
        entity.record_type,
        entity.table_name
        );

-- Obrigatoriedade, positividade e unicidade.
EXECUTE format(
        $sql$ ALTER TABLE %I
                    ALTER COLUMN record_number SET NOT NULL,
    ADD CONSTRAINT %I
                        CHECK (record_number > 0), ADD CONSTRAINT %I
                        UNIQUE (tenant_id, record_number)
            $sql$, entity.table_name,
        'ck_' || entity.table_name || '_record_number_positive',
        'uk_' || entity.table_name || '_record_number'
        );

-- Geracao automatica e protecao da identidade.
EXECUTE format(
        $sql$ CREATE TRIGGER %I
                BEFORE INSERT OR UPDATE OF
                    record_number,
        id,
        tenant_id ON %I
                FOR EACH ROW
                EXECUTE FUNCTION
                    assign_tenant_business_record_number(%L)
            $sql$,
        'trg_' || entity.table_name || '_business_record_number',
        entity.table_name,
        entity.record_type
        );
END LOOP;
END;
$migration$;