-- Starter items (glyph stickers and effect presets need no uploaded files). Safe to run more than once.
INSERT OR IGNORE INTO cutflow_catalog (id, kind, title, category, glyph, asset_type, created_at, sort_order) VALUES
 ('rocket',  'sticker', 'Rocket',   'Fun',       '🚀', 'glyph', strftime('%s','now'), 1),
 ('party',   'sticker', 'Party',    'Fun',       '🎉', 'glyph', strftime('%s','now'), 2),
 ('rainbow', 'sticker', 'Rainbow',  'Fun',       '🌈', 'glyph', strftime('%s','now'), 3),
 ('100',     'sticker', '100',      'Reactions', '💯', 'glyph', strftime('%s','now'), 4),
 ('wow',     'sticker', 'Wow',      'Reactions', '😮', 'glyph', strftime('%s','now'), 5),
 ('thumbs',  'sticker', 'Thumbs up','Reactions', '👍', 'glyph', strftime('%s','now'), 6),
 ('new',     'sticker', 'New',      'Social',    'NEW', 'glyph', strftime('%s','now'), 7),
 ('follow',  'sticker', 'Follow',   'Social',    'FOLLOW', 'glyph', strftime('%s','now'), 8);
INSERT OR IGNORE INTO cutflow_catalog (id, kind, title, category, asset_type, base_effect, power, speed, size, blend, created_at, sort_order) VALUES
 ('fx-soft-vhs',   'effect', 'Soft VHS',     'Retro',  'definition', 'RETRO_VHS',  0.45, 0.8, 0.7, 0.9, strftime('%s','now'), 1),
 ('fx-fast-glitch','effect', 'Fast Glitch',  'Retro',  'definition', 'RGB_SPLIT',  0.9,  2.0, 1.4, 1.0, strftime('%s','now'), 2),
 ('fx-slow-glow',  'effect', 'Slow Glow',    'Light',  'definition', 'DREAMY_GLOW',0.6,  0.5, 1.6, 0.8, strftime('%s','now'), 3),
 ('fx-big-pixels', 'effect', 'Big Pixels',   'Retro',  'definition', 'PIXELATE',   0.8,  1.0, 1.8, 1.0, strftime('%s','now'), 4),
 ('fx-wobble',     'effect', 'Wobble',       'Motion', 'definition', 'WAVY',       0.7,  1.6, 1.2, 1.0, strftime('%s','now'), 5),
 ('fx-quick-flash','effect', 'Quick Flash',  'Motion', 'definition', 'STROBE',     0.8,  1.5, 1.5, 0.9, strftime('%s','now'), 6);

-- Starter font templates (animated text designs). Needs migration_catalog_v3.sql first. Safe to run more than once.
INSERT OR IGNORE INTO cutflow_catalog (id, kind, title, category, glyph, asset_type, created_at, sort_order, style) VALUES
 ('ft-news-red', 'fonttemplate', 'News Red', 'News', 'Aa', 'definition', strftime('%s','now'), 1,
  '{"font":"bebas","color":"#FFFFFF","bold":true,"italic":false,"underline":false,"size":32,"align":"center","bg":{"style":"BOX","color":"#D50000","opacity":1,"padding":10,"corner":4},"shadow":{"color":"#000000","blur":6,"opacity":0.7,"dx":2,"dy":3},"anim":{"in":"SLIDE_LEFT","out":"FADE","durationMs":600},"sample":"BREAKING NEWS"}'),
 ('ft-gold-flash', 'fonttemplate', 'Gold Flash', 'Sports', 'Aa', 'definition', strftime('%s','now'), 2,
  '{"font":"bebas","color":"#FFD600","bold":true,"italic":false,"underline":false,"size":34,"align":"center","bg":{"style":"SQUARE","color":"#000000","opacity":0.85,"padding":10,"corner":0},"anim":{"in":"ZOOM_IN","out":"FADE","durationMs":500},"sample":"GOAL!"}');
