-- Effects that bring their OWN shader code (uploaded effect file). Run once:
--   wrangler d1 execute MEDIA_STORAGE --remote --file=./migration_catalog_v2.sql
ALTER TABLE cutflow_catalog ADD COLUMN shader TEXT NOT NULL DEFAULT '';
ALTER TABLE cutflow_catalog ADD COLUMN shader_entry TEXT NOT NULL DEFAULT '';
ALTER TABLE cutflow_catalog ADD COLUMN size_label TEXT NOT NULL DEFAULT '';
