-- Run ONCE on an existing database (new installs get this column from schema.sql):
--   wrangler d1 execute MEDIA_STORAGE --remote --file=./migration_templates_v3.sql
-- If it says "duplicate column name", the column already exists and can be ignored.
-- Templates published before this update have info_json = '{}' (no edit summary); they keep working.
ALTER TABLE templates ADD COLUMN info_json TEXT NOT NULL DEFAULT '{}';
