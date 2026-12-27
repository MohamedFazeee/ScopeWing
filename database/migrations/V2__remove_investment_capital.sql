-- Remove the retired profile field from existing MySQL 8 installations.
SET @investment_capital_exists = (
    SELECT COUNT(*)
    FROM information_schema.columns
    WHERE table_schema = DATABASE()
      AND table_name = 'users'
      AND column_name = 'investment_capital'
);
SET @drop_investment_capital = IF(
    @investment_capital_exists > 0,
    'ALTER TABLE users DROP COLUMN investment_capital',
    'SELECT 1'
);
PREPARE migration_statement FROM @drop_investment_capital;
EXECUTE migration_statement;
DEALLOCATE PREPARE migration_statement;
