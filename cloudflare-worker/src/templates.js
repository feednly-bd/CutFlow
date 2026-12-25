// Template feed API (D1 + R2). Needs bindings: MEDIA_STORAGE (D1) and MEDIA_BUCKET (R2).
//
//   GET    /templates?limit=10&cursor=...    public feed (published only), newest first
//   GET    /templates/:id                    one template (metadata only: NO edit data)
//   POST   /templates                  [auth] create draft {title, description, aspect, durationMs, videoWidth, videoHeight}
//   PUT    /templates/:id/file         [auth, owner] raw .cftpl body (the template file, see tplfile.js)
//   PUT    /templates/:id/asset/:n     [auth, owner] raw body of ONE stored file the template file refers to as "tplasset:N"
//                                      (a Disabled clip, a sticker picture, a picture background)
//   PUT    /templates/:id/video        [auth, owner] raw mp4 body
//   PUT    /templates/:id/thumb        [auth, owner] raw jpeg body
//   POST   /templates/:id/publish      [auth, owner]  (needs the template file AND the video)
//   GET    /templates/:id/file         the template file. The app calls this ONLY when the user taps "Use template".
//   POST   /templates/:id/use                count a use (public)
//   POST   /templates/:id/like         [auth] toggle like      -> {liked, likes}
//   POST   /templates/:id/save         [auth] toggle bookmark  -> {saved, saves}
//   POST   /templates/:id/follow       [auth] toggle following the author -> {following}
//   POST   /templates/:id/share              count a share (public) -> {shares}
//   GET    /templates/:id/comments           public comment list -> {comments, count}
//   POST   /templates/:id/comments     [auth] {id?, body} post a comment
//   POST   /templates/:id/report       [auth] {reason}   (3 different reporters hide it)
//   DELETE /templates/:id              [auth, owner]
//   GET    /media/templates/:id/video|thumb|asset/:n  stream from R2 (supports Range for seeking)
//
// WHAT IS STORED per template: (1) the complete exported MP4 (plus a small cover JPEG taken from that same video),
// (2) ONE template file (.cftpl, not a ZIP): only code/data describing how the video was edited, never any media, and
// (3) the files that must stay with the template: every clip the creator set to Disabled (users can't replace it),
// sticker pictures and picture backgrounds. They sit in R2 as asset_N and the template file refers to them as
// "tplasset:N". Enabled clips are never stored: the user brings their own.
// The user never sees the template file; it is uploaded together with the MP4 and downloaded only on "Use template".
// On upload the server opens the file, validates it and derives `info_json` (counts, effects, every element) itself,
// so the summary shown in the feed can't be faked.
import { sessionFromRequest } from "./auth.js";
import { buildEditInfo, validateRecipe, summaryOf, collectAssetRefs, MAX_ASSETS } from "./editinfo.js";
import { encodeTemplateFile, decodeTemplateFile, MAX_FILE_BYTES } from "./tplfile.js";
import {
  etagFor, ifNoneMatchHits, publicCacheGet, publicCachePut, publicCacheInvalidate,
} from "./httpcache.js";

const MAX_VIDEO = 60 * 1024 * 1024;   // 60 MB
const MAX_THUMB = 1 * 1024 * 1024;    // 1 MB
const MAX_ASSET = 25 * 1024 * 1024;   // 25 MB per stored file (a Disabled clip, a sticker picture, a background)
const MAX_ASSET_TOTAL = 150 * 1024 * 1024;   // all stored files of one template together
const MIN_VIDEO = 10 * 1024;          // anything smaller than 10 KB is not a real exported video
const HIDE_AT_REPORTS = 3;
const PAGE_MAX = 20;

const now = () => Math.floor(Date.now() / 1000);
const json = (obj, status = 200) =>
  new Response(JSON.stringify(obj), {
    status, headers: { "Content-Type": "application/json", "Cache-Control": "no-store" } });
const err = (status, message) => json({ error: message }, status);
/** MP4 / MOV container: bytes 4-7 spell "ftyp". */
export const isMp4Header = (b) => b.length >= 12 && b[4] === 0x66 && b[5] === 0x74 && b[6] === 0x79 && b[7] === 0x70;
const keyOf = (id, kind) =>
  `cutflow/templates/${id}/${kind === "video" ? "video.mp4" : kind === "thumb" ? "thumb.jpg" : kind === "file" ? "template.cftpl" : kind}`;
const assetKey = (id, n) => `cutflow/templates/${id}/asset_${n}`;
const safeJson = (txt, fallback) => { try { return JSON.parse(txt); } catch (_) { return fallback; } };
const clean = (s, max) => String(s ?? "").replace(/[\u0000-\u001f]/g, " ").trim().slice(0, max);

/** JSON answer with a strong ETag: a client that already has it gets a bodiless 304. */
async function jsonEtag(request, obj, cacheControl) {
  const body = JSON.stringify(obj);
  const etag = await etagFor(body);
  if (ifNoneMatchHits(request, etag)) {
    return new Response(null, { status: 304, headers: { ETag: etag, "Cache-Control": cacheControl } });
  }
  return new Response(body, {
    status: 200,
    headers: { "Content-Type": "application/json", ETag: etag, "Cache-Control": cacheControl },
  });
}

// Published/hidden status per template, remembered in this isolate so the
// many Range requests of one video playback do not each hit the database.
// Mutations in this isolate invalidate it; the TTL bounds staleness from
// other isolates.
const statusByEnv = new WeakMap();
function statusCache(env) {
  let m = statusByEnv.get(env);
  if (!m) { m = new Map(); statusByEnv.set(env, m); }
  return m;
}
async function templateStatus(env, db, id) {
  const cache = statusCache(env);
  const hit = cache.get(id);
  if (hit && hit.expiresAt > Date.now()) return hit.status;
  const row = await db.prepare("SELECT status FROM templates WHERE id = ?").bind(id).first();
  const status = row ? row.status : null;
  cache.set(id, { status, expiresAt: Date.now() + 5 * 60 * 1000 });
  return status;
}
function forgetTemplateStatus(env, id) { statusCache(env).delete(id); }

/** After a mutation, public answers that could show it are dropped from the isolate cache. */
function invalidatePublic(env, id) {
  publicCacheInvalidate(env, "templates:feed:");
  if (id) {
    publicCacheInvalidate(env, `templates:item:${id}`);
    publicCacheInvalidate(env, `templates:comments:${id}`);
  }
}

export function publicItem(r, origin, viewerId, social = {}) {
  const num = (v) => Math.max(0, parseInt(v, 10) || 0);
  return {
    id: r.id,
    title: r.title,
    description: r.description,
    authorName: r.author_name,
    authorPicture: r.author_picture,
    aspect: r.aspect_label,
    durationMs: r.duration_ms,
    slotCount: r.slot_count,
    uses: r.uses_count,
    authorId: r.author_id || "",
    // Only ever true when set in the database by hand; the app never assumes verification.
    authorVerified: !!r.author_verified,
    likes: num(r.likes_count),
    comments: num(r.comments_count),
    saves: num(r.saves_count),
    shares: num(r.shares_count),
    likedByMe: !!social.liked,
    savedByMe: !!social.saved,
    followingAuthor: !!social.following,
    videoUrl: `${origin}/media/templates/${r.id}/video`,
    thumbUrl: r.has_thumb ? `${origin}/media/templates/${r.id}/thumb` : null,
    mine: !!viewerId && viewerId === r.author_id,
    // Exactly what the creator exported: same picture size. (The clip slots live in the template file.)
    videoWidth: r.video_w || 0,
    videoHeight: r.video_h || 0,
    // how the video was edited: counts + which effects (the full element list stays in the template file)
    info: summaryOf(safeJson(r.info_json, { counts: {}, effects: [] })),
  };
}

async function viewerId(request, env) {
  if (!request.headers.get("Authorization")) return null;
  const s = await sessionFromRequest(request, env);
  return s ? s.userId : null;
}

async function streamR2(request, env, key, contentType) {
  // A published template's media never changes under its id, so clients and
  // caches may keep it forever; the app's own media cache means a loaded
  // part of a video is never requested again at all.
  const cacheControl = "public, max-age=31536000, immutable";
  const rangeHeader = request.headers.get("Range");
  if (!rangeHeader && request.headers.get("If-None-Match")) {
    const head = await env.MEDIA_BUCKET.head(key);
    if (!head) return new Response("Not found", { status: 404 });
    if (head.httpEtag && ifNoneMatchHits(request, head.httpEtag)) {
      return new Response(null, {
        status: 304, headers: { ETag: head.httpEtag, "Cache-Control": cacheControl } });
    }
  }
  const obj = await env.MEDIA_BUCKET.get(key, { range: request.headers });
  if (!obj) return new Response("Not found", { status: 404 });
  const h = new Headers({
    "Content-Type": contentType,
    "Accept-Ranges": "bytes",
    "Cache-Control": cacheControl,
  });
  if (obj.httpEtag) h.set("ETag", obj.httpEtag);
  let status = 200;
  if (obj.range) {
    const start = obj.range.offset ?? (obj.size - obj.range.length);
    const end = start + obj.range.length - 1;
    h.set("Content-Range", `bytes ${start}-${end}/${obj.size}`);
    h.set("Content-Length", String(obj.range.length));
    status = 206;
  } else {
    h.set("Content-Length", String(obj.size));
  }
  return new Response(request.method === "HEAD" ? null : obj.body, { status, headers: h });
}

/** The stored-file numbers ("tplasset:N") that a template's own file refers to; null when the file can't be read. */
async function refsOfStoredFile(env, id) {
  try {
    const obj = await env.MEDIA_BUCKET.get(keyOf(id, "file"));
    if (!obj) return null;
    const doc = await decodeTemplateFile(new Uint8Array(await obj.arrayBuffer()));
    return collectAssetRefs(doc.recipe);
  } catch (_) {
    return null;
  }
}


/** Comment body as stored: trimmed, control characters removed, at most 300 chars; "" = not a comment. */
export const cleanComment = (s) => clean(s, 300);

let socialSchemaReady = null;
/**
 * Creates the social tables/columns once per isolate, so an existing database gains them on the
 * first request after redeploy (no manual migration). Column adds fail harmlessly when present.
 */
function ensureSocialSchema(db) {
  if (!socialSchemaReady) {
    socialSchemaReady = (async () => {
      const stmts = [
        `CREATE TABLE IF NOT EXISTS template_likes (
           template_id TEXT NOT NULL, user_id TEXT NOT NULL, created_at INTEGER NOT NULL,
           PRIMARY KEY (template_id, user_id))`,
        `CREATE TABLE IF NOT EXISTS template_saves (
           template_id TEXT NOT NULL, user_id TEXT NOT NULL, created_at INTEGER NOT NULL,
           PRIMARY KEY (template_id, user_id))`,
        `CREATE TABLE IF NOT EXISTS template_follows (
           follower_id TEXT NOT NULL, author_id TEXT NOT NULL, created_at INTEGER NOT NULL,
           PRIMARY KEY (follower_id, author_id))`,
        `CREATE TABLE IF NOT EXISTS template_comments (
           id TEXT PRIMARY KEY, template_id TEXT NOT NULL, user_id TEXT NOT NULL,
           author_name TEXT NOT NULL DEFAULT '', body TEXT NOT NULL, created_at INTEGER NOT NULL)`,
        `CREATE INDEX IF NOT EXISTS idx_template_comments ON template_comments(template_id, created_at)`,
        `CREATE INDEX IF NOT EXISTS idx_template_likes_user ON template_likes(user_id, template_id)`,
        `CREATE INDEX IF NOT EXISTS idx_template_saves_user ON template_saves(user_id, template_id)`,
        `CREATE INDEX IF NOT EXISTS idx_templates_feed_video ON templates(status, has_video, published_at DESC, id DESC)`,
      ];
      for (const sql of stmts) await db.prepare(sql).run();
      for (const col of ["likes_count", "comments_count", "saves_count", "shares_count", "author_verified"]) {
        try { await db.prepare(`ALTER TABLE templates ADD COLUMN ${col} INTEGER NOT NULL DEFAULT 0`).run(); }
        catch (_) { /* column already exists */ }
      }
    })().catch(() => { socialSchemaReady = null; });
  }
  return socialSchemaReady;
}

/** The viewer's own like/save/follow flags for a page of templates, keyed by template id. */
async function socialFlags(db, viewer, rows) {
  const flags = {};
  if (!viewer || !rows.length) return flags;
  const ids = rows.map((r) => r.id);
  const marks = ids.map(() => "?").join(",");
  const [likes, saves, follows] = await Promise.all([
    db.prepare(`SELECT template_id FROM template_likes WHERE user_id = ? AND template_id IN (${marks})`)
      .bind(viewer, ...ids).all(),
    db.prepare(`SELECT template_id FROM template_saves WHERE user_id = ? AND template_id IN (${marks})`)
      .bind(viewer, ...ids).all(),
    db.prepare(`SELECT author_id FROM template_follows WHERE follower_id = ?`).bind(viewer).all(),
  ]);
  const followed = new Set((follows.results || []).map((r) => r.author_id));
  for (const r of rows) flags[r.id] = { following: followed.has(r.author_id) };
  for (const r of likes.results || []) (flags[r.template_id] ||= {}).liked = true;
  for (const r of saves.results || []) (flags[r.template_id] ||= {}).saved = true;
  return flags;
}

export async function handleTemplates(request, env, ctx) {
  const url = new URL(request.url);
  const path = url.pathname;
  if (!path.startsWith("/templates") && !path.startsWith("/media/templates/")) return null;
  const origin = url.origin;
  const db = env.MEDIA_STORAGE;
  await ensureSocialSchema(db);

  try {
    // ---------- media streaming ----------
    let m = /^\/media\/templates\/([\w-]+)\/(video|thumb|asset\/\d{1,2})$/.exec(path);
    if (m && (request.method === "GET" || request.method === "HEAD")) {
      const status = await templateStatus(env, db, m[1]);
      // drafts are not public, only published templates stream
      if (status !== "published") return new Response("Not found", { status: 404 });
      if (m[2].startsWith("asset/")) {
        const n = parseInt(m[2].slice(6), 10);
        if (!(n >= 0 && n < MAX_ASSETS)) return new Response("Not found", { status: 404 });
        return streamR2(request, env, assetKey(m[1], n), "application/octet-stream");
      }
      return streamR2(request, env, keyOf(m[1], m[2]),
        m[2] === "video" ? "video/mp4" : "image/jpeg");
    }

    // ---------- list ----------
    if (path === "/templates" && request.method === "GET") {
      const limit = Math.min(Math.max(parseInt(url.searchParams.get("limit") || "10", 10) || 10, 1), PAGE_MAX);
      const cursor = url.searchParams.get("cursor");
      const signedIn = !!request.headers.get("Authorization");
      // Guest feed is the same for everyone: answered from the isolate cache
      // after the first request, database untouched. A signed-in feed carries
      // the viewer's own flags, so it is private — but still ETag-revalidatable.
      const cacheKey = `templates:feed:${origin}:${limit}:${cursor || ""}`;
      if (!signedIn) {
        const hit = publicCacheGet(env, request, cacheKey);
        if (hit) return hit;
      }
      let sql = `SELECT id, author_id, author_name, author_picture, title, description, aspect_label,
                    duration_ms, slot_count, has_thumb, uses_count, published_at, video_w, video_h,
                    info_json, likes_count, comments_count, saves_count, shares_count, author_verified
                   FROM templates WHERE status = 'published' AND has_video = 1`;
      const binds = [];
      if (cursor) {
        const [ts, cid] = cursor.split("_");
        sql += ` AND (published_at < ? OR (published_at = ? AND id < ?))`;
        binds.push(parseInt(ts, 10) || 0, parseInt(ts, 10) || 0, cid || "");
      }
      sql += ` ORDER BY published_at DESC, id DESC LIMIT ?`;
      binds.push(limit + 1);
      const { results } = await db.prepare(sql).bind(...binds).all();
      const rows = results || [];
      const page = rows.slice(0, limit);
      const vid = signedIn ? await viewerId(request, env) : null;
      const flags = await socialFlags(db, vid, page);
      const last = page[page.length - 1];
      const body = {
        items: page.map((r) => publicItem(r, origin, vid, flags[r.id] || {})),
        nextCursor: rows.length > limit && last ? `${last.published_at}_${last.id}` : null,
      };
      if (!signedIn) return publicCachePut(env, request, cacheKey, body, "public, max-age=60");
      return jsonEtag(request, body, "private, no-cache");
    }

    // ---------- create draft ----------
    if (path === "/templates" && request.method === "POST") {
      const s = await sessionFromRequest(request, env);
      if (!s) return err(401, "Sign in to publish templates");
      const body = await request.json().catch(() => null);
      if (!body) return err(400, "Invalid request");
      const title = clean(body.title, 60);
      if (title.length < 2) return err(400, "Title is too short");
      const id = crypto.randomUUID();
      // slot_count, slots_json and info_json are filled in when the template file arrives (PUT .../file)
      await db.prepare(
        `INSERT INTO templates (id, author_id, author_name, author_picture, title, description,
           aspect_label, duration_ms, slot_count, status, created_at,
           video_w, video_h, slots_json, info_json, has_file)
         VALUES (?, ?, ?, ?, ?, ?, ?, ?, 0, 'draft', ?, ?, ?, '[]', '{}', 0)`
      ).bind(id, s.userId, s.user.username, null, title,
             clean(body.description, 300), clean(body.aspect, 8) || "9:16",
             Math.max(0, parseInt(body.durationMs, 10) || 0), now(),
             Math.max(0, Math.min(parseInt(body.videoWidth, 10) || 0, 8192)),
             Math.max(0, Math.min(parseInt(body.videoHeight, 10) || 0, 8192))).run();
      return json({ id });
    }

    m = /^\/templates\/([\w-]+)(?:\/(file|video|thumb|publish|use|report|like|save|follow|share|comments|asset\/\d{1,2}))?$/.exec(path);
    if (!m) return err(404, "Not found");
    const [, id, action] = m;

    // ---------- single template (metadata only) ----------
    if (!action && request.method === "GET") {
      const signedIn = !!request.headers.get("Authorization");
      const cacheKey = `templates:item:${id}:${origin}`;
      if (!signedIn) {
        const hit = publicCacheGet(env, request, cacheKey);
        if (hit) return hit;
      }
      const r = await db.prepare("SELECT * FROM templates WHERE id = ? AND status = 'published'").bind(id).first();
      if (!r) return err(404, "Template not found");
      const vid = signedIn ? await viewerId(request, env) : null;
      const flags = await socialFlags(db, vid, [r]);
      const body = publicItem(r, origin, vid, flags[r.id] || {});
      if (!signedIn) return publicCachePut(env, request, cacheKey, body, "public, max-age=60");
      return jsonEtag(request, body, "private, no-cache");
    }

    // ---------- the template file (only requested when the user taps "Use template") ----------
    if (action === "file" && request.method === "GET") {
      const r = await db.prepare("SELECT * FROM templates WHERE id = ? AND status = 'published'").bind(id).first();
      if (!r) return err(404, "Template not found");
      if (!r.has_file) return err(404, "Template data not found");
      // Streamed (not loaded into memory) and immutable under this id: the
      // app keeps its copy, so this is normally requested once per device.
      return streamR2(request, env, keyOf(id, "file"), "application/octet-stream");
    }

    // ---------- count a use ----------
    if (action === "use" && request.method === "POST") {
      await db.prepare("UPDATE templates SET uses_count = uses_count + 1 WHERE id = ? AND status = 'published'").bind(id).run();
      invalidatePublic(env, id);
      return json({ ok: true });
    }

    // ---------- count a share (public, like "use") ----------
    if (action === "share" && request.method === "POST") {
      const { results } = await db.prepare(
        "UPDATE templates SET shares_count = shares_count + 1 WHERE id = ? AND status = 'published' RETURNING shares_count"
      ).bind(id).all();
      invalidatePublic(env, id);
      return json({ ok: true, shares: results && results[0] ? results[0].shares_count : 0 });
    }

    // ---------- comments (public list) ----------
    if (action === "comments" && request.method === "GET") {
      const cacheKey = `templates:comments:${id}`;
      const hit = publicCacheGet(env, request, cacheKey);
      if (hit) return hit;
      // One query: the comment rows plus the template's count, and existence.
      const { results } = await db.prepare(
        `SELECT c.id, c.author_name, c.body, c.created_at, t.comments_count AS total
           FROM templates t LEFT JOIN template_comments c ON c.template_id = t.id
          WHERE t.id = ? AND t.status = 'published'
          ORDER BY c.created_at ASC, c.id ASC LIMIT 200`
      ).bind(id).all();
      const rows = results || [];
      if (!rows.length) return err(404, "Template not found");
      return publicCachePut(env, request, cacheKey, {
        comments: rows.filter((c) => c.id != null).map((c) => ({
          id: c.id, authorName: c.author_name, body: c.body, createdAt: c.created_at })),
        count: rows[0].total || 0,
      }, "public, max-age=60");
    }

    // everything below needs a signed-in user
    const s = await sessionFromRequest(request, env);
    if (!s) return err(401, "Not signed in");
    const row = await db.prepare("SELECT * FROM templates WHERE id = ?").bind(id).first();
    if (!row) return err(404, "Template not found");

    // ---------- like / save / follow toggles + posting a comment (any signed-in user) ----------
    if ((action === "like" || action === "save") && request.method === "POST") {
      if (row.status !== "published") return err(404, "Template not found");
      const table = action === "like" ? "template_likes" : "template_saves";
      const col = action === "like" ? "likes_count" : "saves_count";
      const existing = await db.prepare(
        `SELECT 1 AS x FROM ${table} WHERE template_id = ? AND user_id = ?`).bind(id, s.userId).first();
      let on;
      if (existing) {
        await db.batch([
          db.prepare(`DELETE FROM ${table} WHERE template_id = ? AND user_id = ?`).bind(id, s.userId),
          db.prepare(`UPDATE templates SET ${col} = MAX(0, ${col} - 1) WHERE id = ?`).bind(id),
        ]);
        on = false;
      } else {
        await db.batch([
          db.prepare(`INSERT OR IGNORE INTO ${table} (template_id, user_id, created_at) VALUES (?, ?, ?)`)
            .bind(id, s.userId, now()),
          db.prepare(`UPDATE templates SET ${col} = ${col} + 1 WHERE id = ?`).bind(id),
        ]);
        on = true;
      }
      const r = await db.prepare(`SELECT ${col} AS c FROM templates WHERE id = ?`).bind(id).first();
      invalidatePublic(env, id);
      return json(action === "like" ? { ok: true, liked: on, likes: r.c } : { ok: true, saved: on, saves: r.c });
    }

    if (action === "follow" && request.method === "POST") {
      if (row.author_id === s.userId) return err(400, "You cannot follow yourself");
      const existing = await db.prepare(
        "SELECT 1 AS x FROM template_follows WHERE follower_id = ? AND author_id = ?")
        .bind(s.userId, row.author_id).first();
      if (existing) {
        await db.prepare("DELETE FROM template_follows WHERE follower_id = ? AND author_id = ?")
          .bind(s.userId, row.author_id).run();
        return json({ ok: true, following: false });
      }
      await db.prepare(
        "INSERT OR IGNORE INTO template_follows (follower_id, author_id, created_at) VALUES (?, ?, ?)")
        .bind(s.userId, row.author_id, now()).run();
      return json({ ok: true, following: true });
    }

    if (action === "comments" && request.method === "POST") {
      if (row.status !== "published") return err(404, "Template not found");
      const body = await request.json().catch(() => null);
      const text = cleanComment(body && body.body);
      if (!text) return err(400, "Comment is empty");
      // The app sends its own id so its local copy and the server copy are the same comment.
      const cid = /^[\w-]{8,64}$/.test(String((body && body.id) || "")) ? String(body.id) : crypto.randomUUID();
      const inserted = await db.prepare(
        "INSERT OR IGNORE INTO template_comments (id, template_id, user_id, author_name, body, created_at) VALUES (?, ?, ?, ?, ?, ?)"
      ).bind(cid, id, s.userId, s.user.username, text, now()).run();
      let count = row.comments_count || 0;
      if (inserted && inserted.meta && inserted.meta.changes > 0) {
        const { results } = await db.prepare(
          "UPDATE templates SET comments_count = comments_count + 1 WHERE id = ? RETURNING comments_count"
        ).bind(id).all();
        if (results && results[0]) count = results[0].comments_count;
        invalidatePublic(env, id);
      }
      return json({ ok: true, id: cid, count });
    }

    if (action === "report" && request.method === "POST") {
      if (row.author_id === s.userId) return err(400, "You cannot report your own template");
      const body = await request.json().catch(() => ({}));
      await db.prepare(
        "INSERT OR IGNORE INTO template_reports (template_id, reporter_id, reason, created_at) VALUES (?, ?, ?, ?)"
      ).bind(id, s.userId, clean(body.reason, 200), now()).run();
      const c = await db.prepare("SELECT COUNT(*) AS c FROM template_reports WHERE template_id = ?").bind(id).first();
      await db.prepare("UPDATE templates SET report_count = ?, status = CASE WHEN ? >= ? AND status = 'published' THEN 'hidden' ELSE status END WHERE id = ?")
        .bind(c.c, c.c, HIDE_AT_REPORTS, id).run();
      forgetTemplateStatus(env, id);
      invalidatePublic(env, id);
      return json({ ok: true });
    }

    // owner-only from here
    if (row.author_id !== s.userId) return err(403, "Not your template");

    if (action === "file" && request.method === "PUT") {
      if (row.status !== "draft") return err(409, "Already published");
      const len = parseInt(request.headers.get("Content-Length") || "0", 10);
      if (!len) return err(411, "Content-Length required");
      if (len > MAX_FILE_BYTES) return err(413, "Template file is too large");
      const bytes = new Uint8Array(await request.arrayBuffer());
      let doc;
      try { doc = await decodeTemplateFile(bytes); } catch (e) { return err(400, e.message); }
      // The file may only DESCRIBE media (no uri, no picture). Counts and the element list are derived here, from the
      // recipe itself; nothing the client claims about them is trusted.
      const invalid = validateRecipe(doc.recipe);
      if (invalid) return err(400, invalid);
      const mainClips = Array.isArray(doc.recipe.clips) ? doc.recipe.clips.length : 0;
      const overlays = Array.isArray(doc.recipe.pipLayers) ? doc.recipe.pipLayers.length : 0;
      const slotCount = mainClips + overlays;
      if (mainClips < 1) return err(400, "The template needs at least one main-timeline clip");
      if (slotCount > 30) return err(400, "A template can have at most 30 clips in total");
      const slots = doc.slots.map((x) => ({
        ms: Math.max(0, Math.min(parseInt(x && x.ms, 10) || 0, 10 * 60 * 1000)),
        video: !!(x && x.video),
        overlay: !!(x && x.overlay),
        locked: !!(x && x.locked),       // true = Disabled: the user can't replace it, its file is stored with the template
      }));
      if (slots.length !== slotCount) return err(400, "Slot list does not match the template");
      // the slot list and the recipe must agree on which clips are Disabled
      const flags = [...doc.recipe.clips, ...(Array.isArray(doc.recipe.pipLayers) ? doc.recipe.pipLayers : [])]
        .map((c) => !!(c && c.templateLocked));
      if (flags.some((f, i) => f !== slots[i].locked)) return err(400, "Slot list does not match the template");
      // users must have at least one clip to fill
      const userSlots = slots.filter((x) => !x.locked).length;
      if (userSlots < 1) return err(400, "At least one clip must stay Enabled");
      const info = buildEditInfo(doc.recipe, slots);
      await env.MEDIA_BUCKET.put(keyOf(id, "file"), bytes, { httpMetadata: { contentType: "application/octet-stream" } });
      // slot_count = what a user has to supply (Enabled clips only); slots_json lists every slot incl. Disabled ones
      await db.prepare(
        "UPDATE templates SET has_file = 1, slot_count = ?, slots_json = ?, info_json = ? WHERE id = ?"
      ).bind(userSlots, JSON.stringify(slots), JSON.stringify(info), id).run();
      return json({ ok: true });
    }

    // ---------- stored files of the template (Disabled clips, sticker pictures, picture backgrounds) ----------
    if (action && action.startsWith("asset/") && request.method === "PUT") {
      if (row.status !== "draft") return err(409, "Already published");
      const n = parseInt(action.slice(6), 10);
      if (!(n >= 0 && n < MAX_ASSETS)) return err(400, "Invalid file number");
      if (!row.has_file) return err(409, "Upload the template file first");
      // only files that the template file really refers to are accepted
      const refs = await refsOfStoredFile(env, id);
      if (!refs || !refs.includes(n)) return err(400, "The template file does not use this file");
      const len = parseInt(request.headers.get("Content-Length") || "0", 10);
      if (!len) return err(411, "Content-Length required");
      if (len > MAX_ASSET) return err(413, "A stored clip or picture is larger than 25 MB");
      let total = len;
      for (const k of refs) {
        if (k === n) continue;
        const h = await env.MEDIA_BUCKET.head(assetKey(id, k));
        if (h) total += h.size;
      }
      if (total > MAX_ASSET_TOTAL) return err(413, "The fixed clips of this template are larger than 150 MB together");
      await env.MEDIA_BUCKET.put(assetKey(id, n), request.body, { httpMetadata: { contentType: "application/octet-stream" } });
      const head = await env.MEDIA_BUCKET.head(assetKey(id, n));
      if (!head || head.size < 1) {
        await env.MEDIA_BUCKET.delete(assetKey(id, n));
        return err(400, "The file is empty");
      }
      return json({ ok: true });
    }

    if ((action === "video" || action === "thumb") && request.method === "PUT") {
      if (row.status !== "draft") return err(409, "Already published");
      const max = action === "video" ? MAX_VIDEO : MAX_THUMB;
      const len = parseInt(request.headers.get("Content-Length") || "0", 10);
      if (!len) return err(411, "Content-Length required");
      if (len > max) return err(413, action === "video" ? "Video is larger than 60 MB" : "Thumbnail too large");
      await env.MEDIA_BUCKET.put(keyOf(id, action), request.body, {
        httpMetadata: { contentType: action === "video" ? "video/mp4" : "image/jpeg" } });
      // Only a complete exported MP4 is accepted: it must be an MP4 container (an "ftyp" box at the start) and have
      // a believable size. Anything else is deleted again.
      if (action === "video") {
        const head = await env.MEDIA_BUCKET.head(keyOf(id, "video"));
        const first = await env.MEDIA_BUCKET.get(keyOf(id, "video"), { range: { offset: 0, length: 12 } });
        const bytes = first ? new Uint8Array(await first.arrayBuffer()) : new Uint8Array(0);
        if (!isMp4Header(bytes) || !head || head.size < MIN_VIDEO) {
          await env.MEDIA_BUCKET.delete(keyOf(id, "video"));
          await db.prepare("UPDATE templates SET has_video = 0 WHERE id = ?").bind(id).run();
          return err(400, "Only a complete exported MP4 video can be uploaded");
        }
      }
      await db.prepare(`UPDATE templates SET ${action === "video" ? "has_video" : "has_thumb"} = 1 WHERE id = ?`).bind(id).run();
      return json({ ok: true });
    }

    if (action === "publish" && request.method === "POST") {
      if (!row.has_video) return err(400, "Upload the video first");
      if (!row.has_file) return err(400, "The template file is missing. Update the app and publish again");
      // every file the template file refers to must be stored, otherwise a Disabled clip would be missing for users
      const refs = await refsOfStoredFile(env, id);
      if (!refs) return err(400, "The template file is missing. Update the app and publish again");
      for (const n of refs) {
        if (!(await env.MEDIA_BUCKET.head(assetKey(id, n)))) return err(400, "A fixed clip or picture of the template was not uploaded. Publish again");
      }
      await db.prepare("UPDATE templates SET status = 'published', published_at = ? WHERE id = ? AND status = 'draft'")
        .bind(now(), id).run();
      forgetTemplateStatus(env, id);
      invalidatePublic(env, id);
      return json({ ok: true, id });
    }

    if (!action && request.method === "DELETE") {
      const keys = [keyOf(id, "video"), keyOf(id, "thumb"), keyOf(id, "file")];
      for (let n = 0; n < MAX_ASSETS; n++) keys.push(assetKey(id, n));
      await env.MEDIA_BUCKET.delete(keys);
      await db.batch([
        db.prepare("DELETE FROM template_reports WHERE template_id = ?").bind(id),
        db.prepare("DELETE FROM template_likes WHERE template_id = ?").bind(id),
        db.prepare("DELETE FROM template_saves WHERE template_id = ?").bind(id),
        db.prepare("DELETE FROM template_comments WHERE template_id = ?").bind(id),
        db.prepare("DELETE FROM templates WHERE id = ?").bind(id),
      ]);
      forgetTemplateStatus(env, id);
      invalidatePublic(env, id);
      return json({ ok: true });
    }

    return err(405, "Method not allowed");
  } catch (e) {
    return err(500, "Server error");
  }
}
