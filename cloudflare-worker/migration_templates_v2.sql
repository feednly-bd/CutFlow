-- Run ONCE on an existing database (new installs get these columns from schema.sql):
--   wrangler d1 execute MEDIA_STORAGE --remote --file=./migration_templates_v2.sql
-- If a statement says "duplicate column name", that column already exists and can be ignored.
ALTER TABLE templates ADD COLUMN video_w     INTEGER NOT NULL DEFAULT 0;
ALTER TABLE templates ADD COLUMN video_h     INTEGER NOT NULL DEFAULT 0;
ALTER TABLE templates ADD COLUMN slots_json  TEXT    NOT NULL DEFAULT '[]';
ALTER TABLE templates ADD COLUMN audio_count INTEGER NOT NULL DEFAULT 0;
