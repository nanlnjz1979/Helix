ALTER TABLE dataset_versions
    ADD COLUMN IF NOT EXISTS display_name VARCHAR(120);

UPDATE dataset_versions
SET display_name = 'A股日线'
WHERE id = 'V'
  AND (display_name IS NULL OR btrim(display_name) = '');
