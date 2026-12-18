-- Run ONCE (new installs get this table from schema.sql):
--   wrangler d1 execute MEDIA_STORAGE --remote --file=./migration_catalog_v1.sql
-- Then (optional) load the starter items:
--   wrangler d1 execute MEDIA_STORAGE --remote --file=./seed_catalog.sql
CREATE TABLE IF NOT EXISTS cutflow_catalog (
  id          TEXT PRIMARY KEY,                 -- a-z 0-9 _ -  (2-40 chars)
  kind        TEXT NOT NULL,                    -- 'sticker' | 'effect'
  title       TEXT NOT NULL,
  category    TEXT NOT NULL DEFAULT 'More',
  glyph       TEXT NOT NULL DEFAULT '',         -- sticker: emoji / short text (also the fallback of a picture sticker)
  asset_type  TEXT NOT NULL DEFAULT 'glyph',    -- 'glyph' | 'image' (stickers)  /  'definition' (effects)
  base_effect TEXT NOT NULL DEFAULT '',         -- effect: VideoEffectPreset name of the built-in shader (see src/catalog.js)
  power       REAL NOT NULL DEFAULT 0.7,        -- effect start values
  speed       REAL NOT NULL DEFAULT 1,
  size        REAL NOT NULL DEFAULT 1,
  blend       REAL NOT NULL DEFAULT 1,
  sort_order  INTEGER NOT NULL DEFAULT 0,
  status      TEXT NOT NULL DEFAULT 'published',-- published | hidden
  has_preview INTEGER NOT NULL DEFAULT 0,       -- 1 = a preview picture is in R2
  has_file    INTEGER NOT NULL DEFAULT 0,       -- 1 = the sticker picture is in R2
  created_at  INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_cutflow_catalog_list ON cutflow_catalog(kind, status, sort_order, created_at, id);
