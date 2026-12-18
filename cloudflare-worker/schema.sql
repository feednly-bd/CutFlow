-- Run once:  wrangler d1 execute MEDIA_STORAGE --remote --file=./schema.sql
-- Only CutFlow's own tables are created; existing tables in MEDIA_STORAGE are untouched.

-- Accounts (username + password). password_hash = pbkdf2-sha256$iterations$salt$hash
-- Accounts created by the old "Google account on the phone" login have an empty password_hash and cannot log in.
CREATE TABLE IF NOT EXISTS cutflow_accounts (
  id            TEXT PRIMARY KEY,          -- random UUID (internal id)
  username      TEXT NOT NULL UNIQUE,      -- always lowercase, 3-20 chars [a-z0-9_]
  name          TEXT NOT NULL,             -- display name
  password_hash TEXT NOT NULL,             -- pbkdf2-sha256$iterations$salt$hash
  created_at    INTEGER NOT NULL,
  last_login_at INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS cutflow_sessions (
  token_hash   TEXT PRIMARY KEY,           -- SHA-256 of the session token (token itself is never stored)
  user_id      TEXT NOT NULL REFERENCES cutflow_accounts(id) ON DELETE CASCADE,
  device       TEXT NOT NULL DEFAULT '',
  created_at   INTEGER NOT NULL,
  last_used_at INTEGER NOT NULL,
  expires_at   INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_cutflow_sessions_user    ON cutflow_sessions(user_id);
CREATE INDEX IF NOT EXISTS idx_cutflow_sessions_expires ON cutflow_sessions(expires_at);

-- Brute-force protection (failed logins per username / IP, sign-ups per IP).
CREATE TABLE IF NOT EXISTS cutflow_rate_limits (
  key          TEXT PRIMARY KEY,
  hits         INTEGER NOT NULL,
  window_start INTEGER NOT NULL
);

-- ===================== Templates (TikTok-style feed) =====================
CREATE TABLE IF NOT EXISTS templates (
  id             TEXT PRIMARY KEY,
  author_id      TEXT NOT NULL,
  author_name    TEXT NOT NULL DEFAULT '',
  author_picture TEXT,
  title          TEXT NOT NULL,
  description    TEXT NOT NULL DEFAULT '',
  aspect_label   TEXT NOT NULL DEFAULT '9:16',
  duration_ms    INTEGER NOT NULL DEFAULT 0,
  slot_count     INTEGER NOT NULL DEFAULT 1,
  recipe_json    TEXT NOT NULL DEFAULT '',      -- legacy only (older app versions); new templates keep their data in the template file
  has_video      INTEGER NOT NULL DEFAULT 0,
  has_thumb      INTEGER NOT NULL DEFAULT 0,
  status         TEXT NOT NULL DEFAULT 'draft', -- draft | published | hidden
  uses_count     INTEGER NOT NULL DEFAULT 0,
  report_count   INTEGER NOT NULL DEFAULT 0,
  created_at     INTEGER NOT NULL,
  published_at   INTEGER,
  video_w        INTEGER NOT NULL DEFAULT 0,    -- pixel size of the exported preview video
  video_h        INTEGER NOT NULL DEFAULT 0,
  slots_json     TEXT NOT NULL DEFAULT '[]',    -- [{ms, video, overlay}] one entry per clip slot, in fill order
  audio_count    INTEGER NOT NULL DEFAULT 0,    -- legacy: old templates stored music files in R2; new ones store none
  info_json      TEXT NOT NULL DEFAULT '{}',    -- how the video was edited: counts, effects, every element (see src/editinfo.js)
  has_file       INTEGER NOT NULL DEFAULT 0     -- 1 = the template file (.cftpl, see src/tplfile.js) is stored in R2
);
CREATE INDEX IF NOT EXISTS idx_templates_feed   ON templates(status, published_at DESC, id);
CREATE INDEX IF NOT EXISTS idx_templates_author ON templates(author_id);

CREATE TABLE IF NOT EXISTS template_reports (
  template_id TEXT NOT NULL,
  reporter_id TEXT NOT NULL,
  reason      TEXT NOT NULL DEFAULT '',
  created_at  INTEGER NOT NULL,
  PRIMARY KEY (template_id, reporter_id)
);

-- ===================== Effects & stickers catalog =====================
-- (the same statements as migration_catalog_v1.sql)
CREATE TABLE IF NOT EXISTS cutflow_catalog (
  id          TEXT PRIMARY KEY,
  kind        TEXT NOT NULL,                    -- 'sticker' | 'effect'
  title       TEXT NOT NULL,
  category    TEXT NOT NULL DEFAULT 'More',
  glyph       TEXT NOT NULL DEFAULT '',
  asset_type  TEXT NOT NULL DEFAULT 'glyph',    -- 'glyph' | 'image' (stickers)  /  'definition' (effects)
  base_effect TEXT NOT NULL DEFAULT '',
  power       REAL NOT NULL DEFAULT 0.7,
  speed       REAL NOT NULL DEFAULT 1,
  size        REAL NOT NULL DEFAULT 1,
  blend       REAL NOT NULL DEFAULT 1,
  sort_order  INTEGER NOT NULL DEFAULT 0,
  status      TEXT NOT NULL DEFAULT 'published',
  has_preview INTEGER NOT NULL DEFAULT 0,
  has_file    INTEGER NOT NULL DEFAULT 0,
  created_at  INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_cutflow_catalog_list ON cutflow_catalog(kind, status, sort_order, created_at, id);
