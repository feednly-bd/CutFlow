import { test } from "node:test";
import assert from "node:assert/strict";
import { DatabaseSync } from "node:sqlite";
import { readFileSync } from "node:fs";
import { handleAuth } from "../src/auth.js";
import { handleTemplates } from "../src/templates.js";
import { handleCatalog } from "../src/catalog.js";
import { etagFor, ifNoneMatchHits, publicCacheGet, publicCachePut, publicCacheInvalidate } from "../src/httpcache.js";

// Real SQLite behind the D1-shaped interface, counting every statement the
// Worker issues so "no extra database requests" is measured, not assumed.
function makeEnv() {
  const db = new DatabaseSync(":memory:");
  db.exec(readFileSync(new URL("../schema.sql", import.meta.url), "utf8"));
  // schema.sql already carries shader/shader_entry/size_label/style columns.
  let queries = 0;
  const stmt = (sql, params = []) => ({
    bind: (...p) => stmt(sql, p),
    first: async () => { queries++; return db.prepare(sql).get(...params) ?? null; },
    all: async () => { queries++; return { results: db.prepare(sql).all(...params) }; },
    run: async () => {
      queries++;
      const r = db.prepare(sql).run(...params);
      return { success: true, meta: { changes: Number(r.changes) } };
    },
    _run: () => { queries++; db.prepare(sql).run(...params); },
  });
  const store = new Map();
  const bucket = {
    put: async (k, body) => { store.set(k, new Uint8Array(await new Response(body).arrayBuffer())); },
    get: async (k, opts) => {
      const v = store.get(k); if (!v) return null;
      const range = opts && opts.range && typeof opts.range === "object" && opts.range.length != null
        ? { offset: opts.range.offset || 0, length: opts.range.length } : null;
      const r = range ? v.slice(range.offset, range.offset + range.length) : v;
      return {
        body: r, size: v.length, range: range || undefined, httpEtag: `"etag-${k}-${v.length}"`,
        arrayBuffer: async () => r.buffer.slice(r.byteOffset, r.byteOffset + r.byteLength),
      };
    },
    head: async (k) => (store.has(k)
      ? { size: store.get(k).length, httpEtag: `"etag-${k}-${store.get(k).length}"` } : null),
    delete: async (k) => { for (const x of [].concat(k)) store.delete(x); },
  };
  const env = {
    MEDIA_STORAGE: { prepare: (s) => stmt(s), batch: async (l) => { for (const s of l) s._run(); } },
    MEDIA_BUCKET: bucket,
    CATALOG_ADMIN_KEY: "0123456789abcdef-secret",
  };
  return { db, store, env, queries: () => queries, resetQueries: () => { queries = 0; } };
}

const req = (env, method, path, { body, token, headers = {} } = {}) => {
  const h = { "CF-Connecting-IP": "1.1.1.1", ...headers, ...(token ? { Authorization: `Bearer ${token}` } : {}) };
  let b;
  if (body) { b = JSON.stringify(body); h["Content-Type"] = "application/json"; }
  const r = new Request("https://w.test" + path, { method, headers: h, body: b });
  if (path.startsWith("/auth")) return handleAuth(r, env, {});
  if (path.startsWith("/catalog")) return handleCatalog(r, env, {});
  return handleTemplates(r, env, {});
};

function seedTemplate(db, store, id = "tpl1") {
  db.prepare(`INSERT INTO templates (id, author_id, author_name, title, description, aspect_label,
      duration_ms, slot_count, has_video, has_thumb, status, created_at, published_at, has_file)
    VALUES (?, 'author1', 'Faisal Ahmed', 'Beat', 'cap', '9:16', 5000, 1, 1, 1, 'published', 100, 200, 1)`)
    .run(id);
  store.set(`cutflow/templates/${id}/video.mp4`, new Uint8Array(20000));
  store.set(`cutflow/templates/${id}/thumb.jpg`, new Uint8Array([0xff, 0xd8, 0xff, 1, 2, 3]));
}

test("etag helpers: strong etag, weak comparison, invalidation", async () => {
  const env = {};
  const etag = await etagFor("hello");
  assert.match(etag, /^"[0-9a-f]{64}"$/);
  const r = new Request("https://w.test/x", { headers: { "If-None-Match": `W/${etag}` } });
  assert.equal(ifNoneMatchHits(r, etag), true);
  assert.equal(ifNoneMatchHits(r, '"other"'), false);

  const put = await publicCachePut(env, new Request("https://w.test/a"), "k:1", { a: 1 }, "public, max-age=60");
  assert.equal(put.status, 200);
  const hit = publicCacheGet(env, new Request("https://w.test/a"), "k:1");
  assert.deepEqual(await hit.json(), { a: 1 });
  const notModified = publicCacheGet(env,
    new Request("https://w.test/a", { headers: { "If-None-Match": put.headers.get("ETag") } }), "k:1");
  assert.equal(notModified.status, 304);
  publicCacheInvalidate(env, "k:");
  assert.equal(publicCacheGet(env, new Request("https://w.test/a"), "k:1"), null);
});

test("guest feed: second request and ETag revalidation never touch the database", async () => {
  const { db, store, env, queries, resetQueries } = makeEnv();
  seedTemplate(db, store);

  const first = await req(env, "GET", "/templates?limit=8");
  assert.equal(first.status, 200);
  assert.equal((await first.clone().json()).items.length, 1);
  const etag = first.headers.get("ETag");
  assert.ok(etag);

  resetQueries();
  const second = await req(env, "GET", "/templates?limit=8");
  assert.equal(second.status, 200);
  assert.equal((await second.json()).items.length, 1);
  assert.equal(queries(), 0, "repeat guest feed request issued no database query");

  const revalidated = await req(env, "GET", "/templates?limit=8", { headers: { "If-None-Match": etag } });
  assert.equal(revalidated.status, 304);
  assert.equal(await revalidated.text(), "");
  assert.equal(queries(), 0, "304 revalidation issued no database query");
});

test("a mutation invalidates the cached guest feed; counts stay correct", async () => {
  const { db, store, env } = makeEnv();
  seedTemplate(db, store);
  await req(env, "GET", "/templates?limit=8");            // fills the cache
  const share = await req(env, "POST", "/templates/tpl1/share");
  assert.equal((await share.json()).shares, 1);
  const feed = await (await req(env, "GET", "/templates?limit=8")).json();
  assert.equal(feed.items[0].shares, 1, "feed after share shows the new count, not the cached one");
});

test("comments: list cached, posting invalidates and count is exact", async () => {
  const { db, store, env, queries, resetQueries } = makeEnv();
  seedTemplate(db, store);
  const reg = await req(env, "POST", "/auth/register", { body: { username: "viewer_1", password: "secret-pass-1" } });
  const token = (await reg.json()).token;

  const empty = await (await req(env, "GET", "/templates/tpl1/comments")).json();
  assert.deepEqual(empty, { comments: [], count: 0 });
  resetQueries();
  await req(env, "GET", "/templates/tpl1/comments");
  assert.equal(queries(), 0, "repeat comments request issued no database query");

  const posted = await req(env, "POST", "/templates/tpl1/comments",
    { token, body: { id: "comment-1", body: "Nice template" } });
  assert.equal((await posted.json()).count, 1);
  const list = await (await req(env, "GET", "/templates/tpl1/comments")).json();
  assert.equal(list.count, 1);
  assert.equal(list.comments[0].body, "Nice template");
});

test("media: status lookup cached across range requests; immutable + 304", async () => {
  const { db, store, env, queries, resetQueries } = makeEnv();
  seedTemplate(db, store);

  const first = await req(env, "GET", "/media/templates/tpl1/video",
    { headers: { Range: "bytes=0-99" } });
  assert.match(first.headers.get("Cache-Control"), /immutable/);
  resetQueries();
  const again = await req(env, "GET", "/media/templates/tpl1/video",
    { headers: { Range: "bytes=100-199" } });
  assert.equal(queries(), 0, "second range request issued no database query");

  const etag = again.headers.get("ETag");
  assert.ok(etag);
  const notModified = await req(env, "GET", "/media/templates/tpl1/video",
    { headers: { "If-None-Match": etag } });
  assert.equal(notModified.status, 304);
  assert.equal(queries(), 0);
});

test("catalog list: second request from cache, admin change invalidates", async () => {
  const { db, env, queries, resetQueries } = makeEnv();
  db.prepare(`INSERT INTO cutflow_catalog (id, kind, title, category, glyph, asset_type, base_effect,
      power, speed, size, blend, sort_order, status, has_preview, has_file, created_at)
    VALUES ('fx1', 'effect', 'Wave', 'More', '', 'definition', 'WAVY', 0.7, 1, 1, 1, 0, 'published', 0, 0, 1)`).run();

  const first = await req(env, "GET", "/catalog?kind=effect&limit=50");
  assert.equal((await first.clone().json()).items.length, 1);
  resetQueries();
  const second = await req(env, "GET", "/catalog?kind=effect&limit=50",
    { headers: { "If-None-Match": first.headers.get("ETag") } });
  assert.equal(second.status, 304);
  assert.equal(queries(), 0, "repeat catalog request issued no database query");

  await req(env, "POST", "/catalog", {
    headers: { "X-Admin-Key": "0123456789abcdef-secret" },
    body: { id: "fx2", kind: "effect", title: "Glow", baseEffect: "DREAMY_GLOW" },
  });
  const after = await (await req(env, "GET", "/catalog?kind=effect&limit=50")).json();
  assert.equal(after.items.length, 2, "admin change is visible, cache was invalidated");
});

test("session lookup is cached in the isolate; logout drops it at once", async () => {
  const { env, queries, resetQueries } = makeEnv();
  const reg = await req(env, "POST", "/auth/register", { body: { username: "viewer_2", password: "secret-pass-1" } });
  const token = (await reg.json()).token;

  assert.equal((await req(env, "GET", "/auth/me", { token })).status, 200);
  resetQueries();
  assert.equal((await req(env, "GET", "/auth/me", { token })).status, 200);
  assert.equal(queries(), 0, "second session lookup issued no database query");

  await req(env, "POST", "/auth/logout", { token });
  assert.equal((await req(env, "GET", "/auth/me", { token })).status, 401,
    "after logout the cached session is gone");
});
