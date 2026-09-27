UPDATE roles
SET name = '一般用户'
WHERE code = 'STRATEGY_USER'
  AND name <> '一般用户';

UPDATE member_categories
SET name = '一般用户'
WHERE code = 'STRATEGY_USER'
  AND name <> '一般用户';
