-- Run ONCE on an existing database (new installs get this column from schema.sql):
--   wrangler d1 execute MEDIA_STORAGE --remote --file=./migration_templates_v4.sql
-- Older templates (has_file = 0) keep working: the server builds their template file from the data it already has.
ALTER TABLE templates ADD COLUMN has_file INTEGER NOT NULL DEFAULT 0;
