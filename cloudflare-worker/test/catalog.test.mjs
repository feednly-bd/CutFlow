import { test } from "node:test";
import assert from "node:assert/strict";
import { handleCatalog, validateItem, sniffImage } from "../src/catalog.js";

// Minimal in-memory stand-ins for D1 and R2 that understand only the statements catalog.js issues.
function fakeEnv() {
  const rows = new Map();
  const blobs = new Map();
  const db = {
    prepare(sql) {
      let args = [];
      const q = {
        bind(...a) { args = a; return q; },
        async all() {
          const [kind, lim, off] = args;
          const list = [...rows.values()].filter((r) => r.kind === kind && r.status === "published")
            .sort((a, b) => a.sort_order - b.sort_order || a.id.localeCompare(b.id));
          return { results: list.slice(off, off + lim) };
        },
        async first() {
          const r = rows.get(args[0]);
          if (!r) return null;
          return /status = 'published'/.test(sql) && r.status !== "published" ? null : r;
        },
        async run() {
          if (/^INSERT INTO cutflow_catalog/.test(sql)) {
            const [id, kind, title, category, glyph, asset_type, base_effect, power, speed, size, blend, sort_order, status, created_at] = args;
            const old = rows.get(id);
            rows.set(id, { id, kind, title, category, glyph, asset_type, base_effect, power, speed, size, blend, sort_order, status,
              has_preview: old?.has_preview || 0, has_file: old?.has_file || 0, created_at });
          } else if (/SET has_(preview|file) = 1/.test(sql)) {
            rows.get(args[0])[/has_preview/.test(sql) ? "has_preview" : "has_file"] = 1;
          } else if (/^DELETE/.test(sql)) rows.delete(args[0]);
          return {};
        },
      };
      return q;
    },
  };
  const bucket = {
    async put(k, v, o) { blobs.set(k, { bytes: v, httpMetadata: o.httpMetadata }); },
    async get(k) { const b = blobs.get(k); return b && { body: b.bytes, size: b.bytes.length, httpMetadata: b.httpMetadata }; },
    async delete(keys) { for (const k of [].concat(keys)) blobs.delete(k); },
  };
  return { MEDIA_STORAGE: db, MEDIA_BUCKET: bucket, CATALOG_ADMIN_KEY: "0123456789abcdef-secret", rows, blobs };
}
const req = (path, init = {}) => new Request("https://w.example" + path, init);
const admin = { "X-Admin-Key": "0123456789abcdef-secret", "Content-Type": "application/json" };
const PNG = new Uint8Array([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a, 1, 2, 3, 4]);

test("validateItem: effects need a known base shader, values are clamped", () => {
  assert.ok(validateItem({ id: "a1", kind: "effect", title: "X", baseEffect: "NOPE" }).error);
  const r = validateItem({ id: "a1", kind: "effect", title: "X", baseEffect: "RIPPLE", power: 5, speed: 0, size: 9, blend: -1 }).row;
  assert.deepEqual([r.power, r.speed, r.size, r.blend], [1, 0.25, 2, 0]);
  assert.ok(validateItem({ id: "Bad Id", kind: "sticker", title: "X", glyph: "x" }).error);
  assert.ok(validateItem({ id: "ok", kind: "sticker", title: "X" }).error, "glyph sticker without glyph");
  assert.equal(validateItem({ id: "pic", kind: "sticker", title: "X", assetType: "image" }).row.asset_type, "image");
});

test("sniffImage trusts the bytes only", () => {
  assert.equal(sniffImage(PNG), "png");
  assert.equal(sniffImage(new Uint8Array([0xff, 0xd8, 0xff, 0xe0])), "jpeg");
  assert.equal(sniffImage(new TextEncoder().encode("<svg onload=alert(1)>")), null);
});

test("admin routes need the key", async () => {
  const env = fakeEnv();
  const res = await handleCatalog(req("/catalog", { method: "POST", body: "{}", headers: { "Content-Type": "application/json" } }), env);
  assert.equal(res.status, 401);
  env.CATALOG_ADMIN_KEY = "";
  const res2 = await handleCatalog(req("/catalog", { method: "POST", body: "{}", headers: { "X-Admin-Key": "" } }), env);
  assert.equal(res2.status, 401, "an unset key never matches an empty header");
});

test("list gives previews only; the file route is the only one that returns data", async () => {
  const env = fakeEnv();
  const post = (b) => handleCatalog(req("/catalog", { method: "POST", headers: admin, body: JSON.stringify(b) }), env);
  assert.equal((await post({ id: "fire2", kind: "sticker", title: "Fire", glyph: "🔥", sortOrder: 2 })).status, 200);
  assert.equal((await post({ id: "pic1", kind: "sticker", title: "Pic", assetType: "image", sortOrder: 1 })).status, 200);
  assert.equal((await post({ id: "fx1", kind: "effect", title: "Fx", baseEffect: "WAVY", speed: 2 })).status, 200);

  // picture not uploaded yet
  assert.equal((await handleCatalog(req("/catalog/pic1/file"), env)).status, 404);
  // wrong bytes rejected, right bytes accepted
  const bad = await handleCatalog(req("/catalog/pic1/file", { method: "PUT", headers: admin, body: "not a picture" }), env);
  assert.equal(bad.status, 400);
  const ok = await handleCatalog(req("/catalog/pic1/file", { method: "PUT", headers: admin, body: PNG }), env);
  assert.equal(ok.status, 200);
  await handleCatalog(req("/catalog/pic1/preview", { method: "PUT", headers: admin, body: PNG }), env);

  const list = await (await handleCatalog(req("/catalog?kind=sticker"), env)).json();
  assert.deepEqual(list.items.map((i) => i.id), ["pic1", "fire2"], "sorted by sortOrder");
  assert.equal(list.nextCursor, null);
  assert.ok(list.items[0].previewUrl.endsWith("/catalog/pic1/preview"));
  assert.equal(list.items[1].previewUrl, null);
  assert.ok(!JSON.stringify(list).includes("base64"), "no asset bytes inside the list");

  const fx = await (await handleCatalog(req("/catalog?kind=effect"), env)).json();
  assert.equal(fx.items[0].baseEffect, "WAVY");
  assert.equal(fx.items[0].speed, 2);

  const file = await handleCatalog(req("/catalog/pic1/file"), env);
  assert.equal(file.headers.get("Content-Type"), "image/png");
  const def = await (await handleCatalog(req("/catalog/fx1/file"), env)).json();
  assert.equal(def.baseEffect, "WAVY");
  assert.equal((await handleCatalog(req("/catalog?kind=bogus"), env)).status, 400);
});

test("paging and hidden items", async () => {
  const env = fakeEnv();
  for (let i = 0; i < 5; i++) {
    await handleCatalog(req("/catalog", { method: "POST", headers: admin,
      body: JSON.stringify({ id: "s" + i, kind: "sticker", title: "S" + i, glyph: "x", sortOrder: i, status: i === 4 ? "hidden" : "published" }) }), env);
  }
  const p1 = await (await handleCatalog(req("/catalog?kind=sticker&limit=2"), env)).json();
  assert.equal(p1.items.length, 2);
  assert.equal(p1.nextCursor, "2");
  const p2 = await (await handleCatalog(req("/catalog?kind=sticker&limit=2&cursor=2"), env)).json();
  assert.deepEqual(p2.items.map((i) => i.id), ["s2", "s3"]);
  assert.equal(p2.nextCursor, null);
  assert.equal((await handleCatalog(req("/catalog/s4/file"), env)).status, 404, "hidden items are not served");
});

test("validateItem: a declared effect file without its content is refused, not published broken", () => {
  // The admin panel once saved/published the effect, then rejected the .kt file by type,
  // leaving a published effect with no shader. Sending the file name without the file
  // content must now fail the whole save.
  const r = validateItem({ id: "corner-wave", kind: "effect", title: "Corner Wave",
    category: "More", baseEffect: "RIPPLE", effectFileName: "CornerWaveEffect.kt" });
  assert.ok(r.error);
  // With the file content included, the same item is accepted as a custom shader effect.
  const ok = validateItem({ id: "corner-wave", kind: "effect", title: "Corner Wave",
    category: "More", effectFileName: "CornerWaveEffect.kt",
    effectFile: { name: "CornerWaveEffect.kt",
      text: 'object CornerWaveEffect { const val GLSL = """vec3 fxCornerWave(vec2 uv, float t, float pw) { return src(uv).rgb; }""" }' } });
  assert.equal(ok.error, undefined);
  assert.equal(ok.row.base_effect, "CUSTOM");
  assert.equal(ok.row.shader_entry, "fxCornerWave");
});
