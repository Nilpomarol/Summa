ALTER TABLE templates ADD COLUMN expected_refund_cents INTEGER CHECK (expected_refund_cents IS NULL OR (type = 'expense' AND expected_refund_cents > 0));
ALTER TABLE budgets ADD COLUMN saving_target_cents INTEGER CHECK (saving_target_cents IS NULL OR (scope = 'overall_month' AND saving_target_cents >= 0));
ALTER TABLE budget_versions ADD COLUMN saving_target_cents INTEGER CHECK (saving_target_cents IS NULL OR (category_id IS NULL AND limit_amount_cents IS NOT NULL AND saving_target_cents >= 0));
UPDATE meta SET value = '24' WHERE key = 'schema_version';
