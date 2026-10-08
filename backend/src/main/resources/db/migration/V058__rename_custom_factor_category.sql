ALTER TABLE factor_definitions
    DROP CONSTRAINT ck_factor_definition_category;

UPDATE factor_definitions
SET category = 'other'
WHERE category = 'custom';

ALTER TABLE factor_definitions
    ADD CONSTRAINT ck_factor_definition_category
    CHECK (category IN ('trend', 'reversal', 'volatility', 'liquidity', 'size', 'other'));

ALTER TABLE factor_definitions
    ALTER COLUMN category SET DEFAULT 'other';
