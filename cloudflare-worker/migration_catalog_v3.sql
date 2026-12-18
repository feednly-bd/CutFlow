-- Font templates (animated text designs). Run once:
--   wrangler d1 execute MEDIA_STORAGE --remote --file=./migration_catalog_v3.sql
-- (The admin site / catalog endpoint stores each template's design in this column as JSON.)
ALTER TABLE cutflow_catalog ADD COLUMN style TEXT NOT NULL DEFAULT '';
