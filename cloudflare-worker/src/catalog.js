// Effects & stickers catalog (D1 + R2). Needs bindings: MEDIA_STORAGE (D1) and MEDIA_BUCKET (R2).
//
//   GET    /catalog?kind=sticker|effect|fonttemplate&limit=50&cursor=...   PREVIEW LIST ONLY: metadata + preview address, no asset data
//   GET    /catalog/:id                                      one item (metadata)
//   GET    /catalog/:id/preview                              small preview picture (only if one was uploaded)
//   GET    /catalog/:id/file                                 the item itself. The app calls this ONLY when the user taps
//                                                            the item: sticker -> picture file (or a tiny JSON for a glyph
//                                                            sticker), effect -> tiny JSON definition
//   --- admin (header  X-Admin-Key: <secret CATALOG_ADMIN_KEY>) ---
//   POST   /catalog                                          create / update an item (JSON body, see validateItem)
//   PUT    /catalog/:id/preview                              raw png / webp / jpeg body (<= 300 KB)
//   PUT    /catalog/:id/file                                 raw png / webp / jpeg body (<= 1 MB), picture stickers only
//   DELETE /catalog/:id
//
// A FONT TEMPLATE (kind "fonttemplate") is an animated text design (news title, lower third ...): a small JSON `style`
// (see fonttemplate.js) that the app maps onto its own text options. It travels in the list itself (a few hundred bytes),
// so every tile can show a live animated sample; nothing else is downloaded.
//
// An EFFECT is a data preset: one of the GPU shaders the app already contains (baseEffect) plus its start values
// (power / speed / size / blend). That keeps the preview and the exported video identical and means no downloaded
// code is ever run. A STICKER is either a glyph (emoji / text badge, no file) or a picture (png / webp / jpeg in R2).
import { parseEffectFile } from "./effectfile.js";
import { validateFontStyle } from "./fonttemplate.js";
import {
  ifNoneMatchHits, publicCacheGet, publicCachePut, publicCacheInvalidate,
} from "./httpcache.js";

const MAX_FILE = 1024 * 1024;
const MAX_PREVIEW = 300 * 1024;
const PAGE_MAX = 100;

// Effects the app can render (VideoEffectPreset names that map to a shader; see EffectShader.kt).
export const BASE_EFFECTS = new Set([
  "MONOCHROME_POP", "RIPPLE", "ASTRAL", "GLITCHY_DIGITS", "SHINY_BILLBOARD", "INTO_STARDUST", "STRANGE_WORLD",
  "CYBER_TRACKING", "RGB_SPLIT", "RETRO_VHS", "FILM_GRAIN", "DREAMY_GLOW", "PIXELATE", "KALEIDOSCOPE", "STROBE",
  "LIGHT_LEAK", "FISHEYE", "WAVY", "HEARTBEAT", "SNOWFALL", "SHAKE_PRO", "RETRO_TV", "MIRROR", "ZOOM_BURST",
  "NEON_OUTLINE", "RAINBOW",
  // an effect that brings its OWN shader code (uploaded effect file); see effectfile.js
  "CUSTOM",
]);

const now = () => Math.floor(Date.now() / 1000);
const json = (obj, status = 200, cache = "no-store") =>
  new Response(JSON.stringify(obj), { status, headers: { "Content-Type": "application/json", "Cache-Control": cache } });
const err = (status, message) => json({ error: message }, status);
const clean = (s, max) => String(s ?? "").replace(/[\u0000-\u001f]/g, " ").trim().slice(0, max);
const clampNum = (v, lo, hi, dflt) => {
  const n = Number(v);
  return Number.isFinite(n) ? Math.min(hi, Math.max(lo, n)) : dflt;
};
const keyOf = (id, kind) => `cutflow/catalog/${id}/${kind}`;

/** "png" | "webp" | "jpeg" from the first bytes, or null. The declared content type is never trusted. */
export function sniffImage(b) {
  if (b.length >= 8 && b[0] === 0x89 && b[1] === 0x50 && b[2] === 0x4e && b[3] === 0x47) return "png";
  if (b.length >= 3 && b[0] === 0xff && b[1] === 0xd8 && b[2] === 0xff) return "jpeg";
  if (b.length >= 12 && b[0] === 0x52 && b[1] === 0x49 && b[2] === 0x46 && b[3] === 0x46 &&
      b[8] === 0x57 && b[9] === 0x45 && b[10] === 0x42 && b[11] === 0x50) return "webp";
  return null;
}
const MIME = { png: "image/png", jpeg: "image/jpeg", webp: "image/webp" };

/** Checks an admin-supplied item and returns the clean row values, or { error }. */
export function validateItem(b) {
  if (!b || typeof b !== "object") return { error: "Invalid request" };
  const id = String(b.id ?? "");
  if (!/^[a-z0-9][a-z0-9_-]{1,39}$/.test(id)) return { error: "id: 2-40 chars of a-z 0-9 _ -" };
  const kind = b.kind;
  if (kind !== "sticker" && kind !== "effect" && kind !== "visualizer" && kind !== "fonttemplate") return { error: "kind must be sticker, effect, visualizer or fonttemplate" };
  const title = clean(b.title, 80);
  if (title.length < 1) return { error: "title is required" };
  const row = {
    id, kind, title, category: clean(b.category, 40) || "More",
    glyph: clean(b.glyph, 16), asset_type: "glyph", base_effect: "",
    power: 0.7, speed: 1, size: 1, blend: 1,
    sort_order: Math.round(clampNum(b.sortOrder, -100000, 100000, 0)),
    status: b.status === "hidden" ? "hidden" : "published",
  };
  row.style = "";
  if (kind === "fonttemplate") {
    // The design may be nested under style/design/template or be the body itself.
    const f = validateFontStyle(b.style ?? b.design ?? b.template ?? b);
    if (f.error) return { error: f.error };
    row.asset_type = "definition";
    row.style = JSON.stringify(f.style);
    row.glyph = clean(b.glyph, 16) || "Aa";
  } else if (kind === "effect" || kind === "visualizer") {
    row.shader = ""; row.shader_entry = ""; row.size_label = "";
    // A creator effect file was chosen in the admin panel (its name was sent) but its content
    // never arrived — refuse the save instead of publishing a broken effect with no shader.
    // (This is what happened when the panel's file-type list rejected .kt files after saving.)
    const declaredFile = clean(b.effectFileName ?? b.fileName ?? "", 120);
    if (declaredFile && /\.(kt|glsl|frag|fx|shader|txt|fs|json)$/i.test(declaredFile) && !b.effectFile) {
      return { error: "ইফেক্ট ফাইলের বিষয়বস্তু পাঠানো হয়নি — ফাইলটি আবার বেছে সেভ করুন (ফাইল ছাড়া ইফেক্ট প্রকাশ করা যাবে না)" };
    }
    if (b.effectFile) {
      // The creator's own effect file: its shader IS the effect (no built-in look is substituted for it).
      const f = parseEffectFile(b.effectFile.name, b.effectFile.text);
      if (f.error) return { error: f.error };
      row.base_effect = "CUSTOM";
      row.shader = f.shader; row.shader_entry = f.entry; row.size_label = f.sizeLabel;
      b = { ...b, power: f.power ?? b.power, speed: f.speed ?? b.speed, size: f.size ?? b.size, blend: f.blend ?? b.blend };
    } else {
      if (b.baseEffect === "CUSTOM") return { error: "a custom effect needs its effect file (effectFile: {name, text})" };
      if (!BASE_EFFECTS.has(b.baseEffect)) return { error: "baseEffect must be one of: " + [...BASE_EFFECTS].join(", ") };
      row.base_effect = b.baseEffect;
    }
    row.asset_type = "definition";
    row.power = clampNum(b.power, 0.1, 1, 0.7);
    row.speed = clampNum(b.speed, 0.25, 3, 1);
    row.size = clampNum(b.size, 0.5, 2, 1);
    row.blend = clampNum(b.blend, 0, 1, 1);
  } else if (b.assetType === "image") {
    row.asset_type = "image";
    // a picture sticker also carries a short glyph the app falls back to (timeline label, templates on other devices)
    if (!row.glyph) row.glyph = "🖼";
  } else if (!row.glyph) {
    return { error: "a glyph sticker needs a glyph (emoji or short text)" };
  }
  return { row };
}

function publicItem(r, origin, withShader = false) {
  const base = `${origin}/catalog/${r.id}`;
  const custom = r.base_effect === "CUSTOM";
  return {
    ...(custom ? { sizeLabel: r.size_label || "", entry: r.shader_entry || "" } : {}),
    // only the definition file (what the app downloads when the user taps the effect) carries the shader code
    ...(custom && withShader ? { shader: r.shader || "" } : {}),
    ...(r.kind === "fonttemplate" ? { style: r.style || "" } : {}),
    id: r.id, kind: r.kind, title: r.title, category: r.category, glyph: r.glyph,
    assetType: r.asset_type,
    baseEffect: r.base_effect, power: r.power, speed: r.speed, size: r.size, blend: r.blend,
    previewUrl: r.has_preview ? `${base}/preview` : null,
    fileUrl: `${base}/file`,
  };
}

function constantTimeEqual(a, b) {
  const x = new TextEncoder().encode(a), y = new TextEncoder().encode(b);
  let d = x.length ^ y.length;
  for (let i = 0; i < Math.max(x.length, y.length); i++) d |= (x[i] ?? 0) ^ (y[i] ?? 0);
  return d === 0;
}
function isAdmin(request, env) {
  const key = env.CATALOG_ADMIN_KEY;
  const given = request.headers.get("X-Admin-Key") || "";
  return !!key && key.length >= 16 && constantTimeEqual(given, key);
}

let catalogSchemaReady = null;
/** Adds the columns/index the catalog queries name, once per isolate. */
function ensureCatalogSchema(db) {
  if (!catalogSchemaReady) {
    catalogSchemaReady = (async () => {
      for (const [col, type] of [["shader", "TEXT NOT NULL DEFAULT ''"],
                                 ["shader_entry", "TEXT NOT NULL DEFAULT ''"],
                                 ["size_label", "TEXT NOT NULL DEFAULT ''"],
                                 ["style", "TEXT NOT NULL DEFAULT ''"]]) {
        try { await db.prepare(`ALTER TABLE cutflow_catalog ADD COLUMN ${col} ${type}`).run(); }
        catch (_) { /* column already exists */ }
      }
      await db.prepare(
        "CREATE INDEX IF NOT EXISTS idx_cutflow_catalog_list ON cutflow_catalog(kind, status, sort_order, created_at, id)"
      ).run();
    })().catch(() => { catalogSchemaReady = null; });
  }
  return catalogSchemaReady;
}

export async function handleCatalog(request, env, ctx) {
  const url = new URL(request.url);
  const path = url.pathname;
  if (path !== "/catalog" && !path.startsWith("/catalog/")) return null;
  const origin = url.origin;
  const db = env.MEDIA_STORAGE;
  await ensureCatalogSchema(db);
  try {
    // ---------- list: previews only ----------
    if (path === "/catalog" && request.method === "GET") {
      const kind = url.searchParams.get("kind");
      if (kind !== "sticker" && kind !== "effect" && kind !== "visualizer" && kind !== "fonttemplate") return err(400, "kind must be sticker, effect, visualizer or fonttemplate");
      const limit = Math.min(Math.max(parseInt(url.searchParams.get("limit") || "50", 10) || 50, 1), PAGE_MAX);
      const offset = Math.max(parseInt(url.searchParams.get("cursor") || "0", 10) || 0, 0);
      // The catalog list is public and the same for everyone: after the first
      // request it is answered from the isolate cache, database untouched,
      // and clients revalidate with the ETag (304, no body) after that.
      const cacheKey = `catalog:list:${origin}:${kind}:${limit}:${offset}`;
      const hit = publicCacheGet(env, request, cacheKey);
      if (hit) return hit;
      const { results } = await db.prepare(
        `SELECT id, kind, title, category, glyph, asset_type, base_effect, power, speed, size, blend,
                sort_order, status, has_preview, has_file, created_at, shader_entry, size_label, style
           FROM cutflow_catalog WHERE kind = ? AND status = 'published'
         ORDER BY sort_order ASC, created_at ASC, id ASC LIMIT ? OFFSET ?`
      ).bind(kind, limit + 1, offset).all();
      const rows = results || [];
      return publicCachePut(env, request, cacheKey, {
        items: rows.slice(0, limit).map((r) => publicItem(r, origin)),
        nextCursor: rows.length > limit ? String(offset + limit) : null,
      }, "public, max-age=60");
    }

    // ---------- create / update (admin) ----------
    if (path === "/catalog" && request.method === "POST") {
      if (!isAdmin(request, env)) return err(401, "Admin key required");
      const v = validateItem(await request.json().catch(() => null));
      if (v.error) return err(400, v.error);
      const r = v.row;
      await db.prepare(
        `INSERT INTO cutflow_catalog (id, kind, title, category, glyph, asset_type, base_effect, power, speed, size, blend,
           sort_order, status, has_preview, has_file, created_at, shader, shader_entry, size_label, style)
         VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, 0, ?, ?, ?, ?, ?)
         ON CONFLICT(id) DO UPDATE SET kind = excluded.kind, title = excluded.title, category = excluded.category,
           glyph = excluded.glyph, asset_type = excluded.asset_type, base_effect = excluded.base_effect,
           power = excluded.power, speed = excluded.speed, size = excluded.size, blend = excluded.blend,
           sort_order = excluded.sort_order, status = excluded.status,
           has_preview = CASE WHEN kind != excluded.kind THEN 0 ELSE has_preview END,
           has_file = CASE WHEN kind != excluded.kind THEN 0 ELSE has_file END,
           shader = excluded.shader, shader_entry = excluded.shader_entry, size_label = excluded.size_label,
           style = excluded.style`
      ).bind(r.id, r.kind, r.title, r.category, r.glyph, r.asset_type, r.base_effect, r.power, r.speed, r.size, r.blend,
             r.sort_order, r.status, now(), r.shader ?? "", r.shader_entry ?? "", r.size_label ?? "", r.style ?? "").run();
      publicCacheInvalidate(env, "catalog:");
      return json({ ok: true, id: r.id });
    }

    const m = /^\/catalog\/([a-z0-9][a-z0-9_-]{1,39})(?:\/(preview|file))?$/.exec(path);
    if (!m) return err(404, "Not found");
    const [, id, action] = m;

    // ---------- upload / delete (admin) ----------
    if ((action && request.method === "PUT") || (!action && request.method === "DELETE")) {
      if (!isAdmin(request, env)) return err(401, "Admin key required");
      const row = await db.prepare("SELECT * FROM cutflow_catalog WHERE id = ?").bind(id).first();
      if (!row) return err(404, "Create the item first (POST /catalog)");
      if (request.method === "DELETE") {
        await env.MEDIA_BUCKET.delete([keyOf(id, "preview"), keyOf(id, "file")]);
        await db.prepare("DELETE FROM cutflow_catalog WHERE id = ?").bind(id).run();
        publicCacheInvalidate(env, "catalog:");
        return json({ ok: true });
      }
      if (action === "file" && row.asset_type !== "image") return err(400, "Only picture stickers have a file");
      const max = action === "file" ? MAX_FILE : MAX_PREVIEW;
      const bytes = new Uint8Array(await request.arrayBuffer());
      if (!bytes.length) return err(400, "Empty body");
      if (bytes.length > max) return err(413, action === "file" ? "File larger than 1 MB" : "Preview larger than 300 KB");
      const type = sniffImage(bytes);
      if (!type) return err(400, "Only png, webp or jpeg pictures are accepted");
      await env.MEDIA_BUCKET.put(keyOf(id, action), bytes, { httpMetadata: { contentType: MIME[type] } });
      await db.prepare(`UPDATE cutflow_catalog SET ${action === "file" ? "has_file" : "has_preview"} = 1 WHERE id = ?`).bind(id).run();
      publicCacheInvalidate(env, "catalog:");
      return json({ ok: true });
    }

    if (request.method !== "GET" && request.method !== "HEAD") return err(405, "Method not allowed");

    // One item's metadata / definition: public, cached in the isolate after
    // the first request. Preview/file pictures carry their R2 ETag, so a
    // client that already has the picture gets a bodiless 304.
    if (!action || action === "file") {
      const cacheKey = `catalog:${action || "item"}:${id}:${origin}`;
      const hit = publicCacheGet(env, request, cacheKey);
      if (hit) return hit;
    }
    const row = await db.prepare("SELECT * FROM cutflow_catalog WHERE id = ? AND status = 'published'").bind(id).first();
    if (!row) return err(404, "Not found");

    if (!action) {
      return publicCachePut(env, request, `catalog:item:${id}:${origin}`,
        publicItem(row, origin), "public, max-age=60");
    }

    if (action === "preview") {
      if (!row.has_preview) return err(404, "No preview picture");
      return pictureResponse(request, env, keyOf(id, "preview"), "image/png");
    }

    // action === "file": the one and only place an item's data leaves the server
    if (row.asset_type === "image") {
      if (!row.has_file) return err(404, "Picture not uploaded yet");
      return pictureResponse(request, env, keyOf(id, "file"), "image/png");
    }
    return publicCachePut(env, request, `catalog:file:${id}:${origin}`,
      { v: 1, ...publicItem(row, origin, true) }, "public, max-age=300");
  } catch (e) {
    return err(500, "Server error");
  }
}

/** A stored picture with its ETag: repeat requests answer 304 with no body. */
async function pictureResponse(request, env, key, fallbackType) {
  const cacheControl = "public, max-age=86400";
  if (request.headers.get("If-None-Match")) {
    const head = await env.MEDIA_BUCKET.head(key);
    if (!head) return err(404, "Not found");
    if (head.httpEtag && ifNoneMatchHits(request, head.httpEtag)) {
      return new Response(null, {
        status: 304, headers: { ETag: head.httpEtag, "Cache-Control": cacheControl } });
    }
  }
  const obj = await env.MEDIA_BUCKET.get(key);
  if (!obj) return err(404, "Not found");
  const headers = {
    "Content-Type": obj.httpMetadata?.contentType || fallbackType,
    "Cache-Control": cacheControl,
  };
  if (obj.httpEtag) headers.ETag = obj.httpEtag;
  if (obj.size != null) headers["Content-Length"] = String(obj.size);
  return new Response(request.method === "HEAD" ? null : obj.body, { headers });
}
