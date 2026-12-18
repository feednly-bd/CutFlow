import { test } from "node:test";
import assert from "node:assert/strict";
import { DatabaseSync } from "node:sqlite";
import { readFileSync } from "node:fs";
import { handleAuth } from "../src/auth.js";
import { handleTemplates } from "../src/templates.js";
import { encodeTemplateFile, decodeTemplateFile } from "../src/tplfile.js";

function makeEnv() {
  const db = new DatabaseSync(":memory:");
  db.exec(readFileSync(new URL("../schema.sql", import.meta.url), "utf8"));
  const stmt = (sql, params = []) => ({
    bind: (...p) => stmt(sql, p),
    first: async () => db.prepare(sql).get(...params) ?? null,
    all: async () => ({ results: db.prepare(sql).all(...params) }),
    run: async () => { db.prepare(sql).run(...params); return { success: true }; },
    _run: () => db.prepare(sql).run(...params),
  });
  const store = new Map();   // fake R2
  const bucket = {
    put: async (k, body) => { store.set(k, new Uint8Array(await new Response(body).arrayBuffer())); },
    get: async (k, opts) => {
      const v = store.get(k); if (!v) return null;
      const r = opts && opts.range && opts.range.length != null
        ? v.slice(opts.range.offset, opts.range.offset + opts.range.length) : v;
      return { body: r, size: v.length, arrayBuffer: async () => r.buffer.slice(r.byteOffset, r.byteOffset + r.byteLength) };
    },
    head: async (k) => (store.has(k) ? { size: store.get(k).length } : null),
    delete: async (k) => { for (const x of [].concat(k)) store.delete(x); },
  };
  return { db, store, env: { MEDIA_STORAGE: { prepare: (s) => stmt(s), batch: async (l) => { for (const s of l) s._run(); } }, MEDIA_BUCKET: bucket } };
}

const req = (env, method, path, { body, raw, token, len } = {}) => {
  const headers = { "CF-Connecting-IP": "1.1.1.1", ...(token ? { Authorization: `Bearer ${token}` } : {}) };
  let b;
  if (raw) { b = raw; headers["Content-Length"] = String(len ?? raw.length); }
  else if (body) { b = JSON.stringify(body); headers["Content-Type"] = "application/json"; }
  const r = new Request("https://w.test" + path, { method, headers, body: b });
  return (path.startsWith("/auth") ? handleAuth(r, env, {}) : handleTemplates(r, env, {}));
};

const anim = { inType: "NONE", outType: "NONE", durationMs: 0 };
const recipe = () => ({
  clips: [{ uri: "", type: "VIDEO", speed: 1, effect: "GLITCH", animation: anim, transition: { type: "NONE" }, keyframes: [] }],
  pipLayers: [{ id: "p", uri: "", isVideo: false, startTimeMs: 500, animation: anim }],
  textLayers: [], stickerLayers: [], audioLayers: [], effectLayers: [], details: [],
});
const slots = [{ ms: 3000, video: true, overlay: false }, { ms: 1000, video: false, overlay: true }];
const mp4 = () => { const b = new Uint8Array(20000); b.set([0, 0, 0, 24, 0x66, 0x74, 0x79, 0x70], 0); return b; };

async function signedIn(env) {
  const r = await req(env, "POST", "/auth/register", { body: { username: "creator_1", password: "secret-pass-1" } });
  return (await r.json()).token;
}
async function draft(env, token) {
  const r = await req(env, "POST", "/templates", { token, body: { title: "My template", durationMs: 4000, videoWidth: 1080, videoHeight: 1920 } });
  return (await r.json()).id;
}

test("template file: round trip, not a ZIP, tamper-proof", async () => {
  const bytes = await encodeTemplateFile({ recipe: recipe(), slots });
  assert.notDeepEqual([...bytes.slice(0, 2)], [0x50, 0x4b]);                 // not "PK"
  assert.equal(new TextDecoder().decode(bytes.slice(0, 5)), "CFTPL");
  const back = await decodeTemplateFile(bytes);
  assert.equal(back.recipe.clips.length, 1);
  assert.equal(back.slots.length, 2);
  const broken = bytes.slice(); broken[broken.length - 3] ^= 0xff;
  await assert.rejects(decodeTemplateFile(broken), /damaged/);
  await assert.rejects(decodeTemplateFile(new TextEncoder().encode("PK\x03\x04 a zip")), /not a CutFlow/);
});

test("publish flow: file + MP4 go up together, edit data stays out of the feed until Use", async () => {
  const { env, db, store } = makeEnv();
  const token = await signedIn(env);
  const id = await draft(env, token);
  const file = await encodeTemplateFile({ recipe: recipe(), slots });

  // cannot publish before both parts are there
  assert.equal((await req(env, "POST", `/templates/${id}/publish`, { token })).status, 400);
  assert.equal((await req(env, "PUT", `/templates/${id}/video`, { token, raw: mp4() })).status, 200);
  const early = await req(env, "POST", `/templates/${id}/publish`, { token });
  assert.equal(early.status, 400);
  assert.match((await early.json()).error, /template file/);

  assert.equal((await req(env, "PUT", `/templates/${id}/file`, { token, raw: file })).status, 200);
  assert.ok(store.has(`cutflow/templates/${id}/template.cftpl`));
  const row = db.prepare("SELECT slot_count, info_json, recipe_json FROM templates WHERE id = ?").get(id);
  assert.equal(row.slot_count, 2);
  assert.equal(row.recipe_json, "");                                          // the edit data is only in the file
  assert.equal(JSON.parse(row.info_json).counts.effects, 1);                  // derived by the server
  assert.equal((await req(env, "POST", `/templates/${id}/publish`, { token })).status, 200);

  // feed + single template: summary only, no edit data
  const feed = await (await req(env, "GET", "/templates")).json();
  assert.equal(feed.items.length, 1);
  assert.equal(feed.items[0].info.counts.clips, 1);
  assert.equal(feed.items[0].slots, undefined);
  const one = await (await req(env, "GET", `/templates/${id}`)).json();
  assert.equal(one.recipe, undefined);
  assert.equal(one.editInfo, undefined);

  // the file is only handed out by its own endpoint ("Use template")
  const got = await req(env, "GET", `/templates/${id}/file`);
  assert.equal(got.status, 200);
  const doc = await decodeTemplateFile(new Uint8Array(await got.arrayBuffer()));
  assert.equal(doc.recipe.pipLayers.length, 1);
  assert.equal(doc.slots[1].ms, 1000);
});

test("the server refuses template files that carry media, or are not template files", async () => {
  const { env } = makeEnv();
  const token = await signedIn(env);
  const id = await draft(env, token);
  const withMedia = recipe(); withMedia.clips[0].uri = "content://media/1";
  const bad = await req(env, "PUT", `/templates/${id}/file`, { token, raw: await encodeTemplateFile({ recipe: withMedia, slots }) });
  assert.equal(bad.status, 400);
  const zip = new TextEncoder().encode("PK\x03\x04 pretend zip with a video inside");
  assert.equal((await req(env, "PUT", `/templates/${id}/file`, { token, raw: zip })).status, 400);
  const wrongSlots = await encodeTemplateFile({ recipe: recipe(), slots: slots.slice(0, 1) });
  assert.equal((await req(env, "PUT", `/templates/${id}/file`, { token, raw: wrongSlots })).status, 400);
});

test("a template published by an older app still gives a template file on Use", async () => {
  const { env, db } = makeEnv();
  db.prepare(`INSERT INTO templates (id, author_id, title, recipe_json, status, created_at, has_video, slots_json, slot_count)
              VALUES ('old1','u','Old', ?, 'published', 1, 1, ?, 2)`).run(JSON.stringify(recipe()), JSON.stringify(slots));
  const got = await req(env, "GET", "/templates/old1/file");
  assert.equal(got.status, 200);
  assert.equal((await decodeTemplateFile(new Uint8Array(await got.arrayBuffer()))).slots.length, 2);
});

test("only the owner can upload, and drafts never hand out a file", async () => {
  const { env } = makeEnv();
  const token = await signedIn(env);
  const id = await draft(env, token);
  assert.equal((await req(env, "GET", `/templates/${id}/file`)).status, 404);   // draft: not public
  const file = await encodeTemplateFile({ recipe: recipe(), slots });
  assert.equal((await req(env, "PUT", `/templates/${id}/file`, { raw: file })).status, 401);
});

// ---------------------------------------------------------------- Disabled clips + stored files

const lockedRecipe = () => {
  const r = recipe();
  r.pipLayers[0].uri = "tplasset:0";            // Disabled overlay: its media is stored with the template
  r.pipLayers[0].templateLocked = true;
  return r;
};
const lockedSlots = [{ ms: 3000, video: true, overlay: false }, { ms: 1000, video: false, overlay: true, locked: true }];
const bytesOf = (n, fill = 7) => new Uint8Array(n).fill(fill);

test("Disabled clips are stored with the template and handed out after publishing", async () => {
  const { env, db, store } = makeEnv();
  const token = await signedIn(env);
  const id = await draft(env, token);
  const file = await encodeTemplateFile({ recipe: lockedRecipe(), slots: lockedSlots });

  // a stored file can only come after the template file that refers to it
  assert.equal((await req(env, "PUT", `/templates/${id}/asset/0`, { token, raw: bytesOf(50) })).status, 409);
  assert.equal((await req(env, "PUT", `/templates/${id}/file`, { token, raw: file })).status, 200);
  const row = db.prepare("SELECT slot_count, slots_json, info_json FROM templates WHERE id = ?").get(id);
  assert.equal(row.slot_count, 1);                                      // users only fill the Enabled clip
  assert.equal(JSON.parse(row.slots_json).length, 2);                   // ... but the Disabled one is still a slot
  assert.equal(JSON.parse(row.slots_json)[1].locked, true);
  assert.equal(JSON.parse(row.info_json).counts.lockedClips, 1);

  assert.equal((await req(env, "PUT", `/templates/${id}/video`, { token, raw: mp4() })).status, 200);
  // the Disabled clip was not uploaded yet: the template cannot be published
  const early = await req(env, "POST", `/templates/${id}/publish`, { token });
  assert.equal(early.status, 400);
  assert.match((await early.json()).error, /fixed clip/);

  // only files that the template file refers to are accepted
  assert.equal((await req(env, "PUT", `/templates/${id}/asset/5`, { token, raw: bytesOf(50) })).status, 400);
  assert.equal((await req(env, "PUT", `/templates/${id}/asset/0`, { token, raw: bytesOf(50) })).status, 200);
  assert.ok(store.has(`cutflow/templates/${id}/asset_0`));
  assert.equal((await req(env, "POST", `/templates/${id}/publish`, { token })).status, 200);

  // the stored clip is downloadable for users; a number that was never stored is not
  const got = await req(env, "GET", `/media/templates/${id}/asset/0`);
  assert.equal(got.status, 200);
  assert.equal((await got.arrayBuffer()).byteLength, 50);
  assert.equal((await req(env, "GET", `/media/templates/${id}/asset/1`)).status, 404);

  // deleting the template removes the stored files too
  assert.equal((await req(env, "DELETE", `/templates/${id}`, { token })).status, 200);
  assert.equal(store.has(`cutflow/templates/${id}/asset_0`), false);
});

test("a draft never streams its stored files", async () => {
  const { env } = makeEnv();
  const token = await signedIn(env);
  const id = await draft(env, token);
  await req(env, "PUT", `/templates/${id}/file`, { token, raw: await encodeTemplateFile({ recipe: lockedRecipe(), slots: lockedSlots }) });
  await req(env, "PUT", `/templates/${id}/asset/0`, { token, raw: bytesOf(50) });
  assert.equal((await req(env, "GET", `/media/templates/${id}/asset/0`)).status, 404);
});

test("Enabled / Disabled must agree between the slot list and the recipe, and one clip must stay Enabled", async () => {
  const { env } = makeEnv();
  const token = await signedIn(env);
  const id = await draft(env, token);
  const put = async (doc) => (await req(env, "PUT", `/templates/${id}/file`, { token, raw: await encodeTemplateFile(doc) })).status;

  // slot list says Disabled, recipe does not
  assert.equal(await put({ recipe: recipe(), slots: lockedSlots }), 400);
  // every clip Disabled: nothing left for a user to replace
  const all = lockedRecipe();
  all.clips[0].uri = "tplasset:1"; all.clips[0].templateLocked = true;
  assert.equal(await put({ recipe: all, slots: lockedSlots.map((s) => ({ ...s, locked: true })) }), 400);
  // an Enabled clip may not carry a file reference
  const enabledWithFile = recipe(); enabledWithFile.clips[0].uri = "tplasset:0";
  assert.equal(await put({ recipe: enabledWithFile, slots }), 400);
  // a Disabled clip must carry its stored file
  const lockedNoFile = recipe(); lockedNoFile.pipLayers[0].templateLocked = true;
  assert.equal(await put({ recipe: lockedNoFile, slots: lockedSlots }), 400);
  // the correct combination is accepted
  assert.equal(await put({ recipe: lockedRecipe(), slots: lockedSlots }), 200);
});

test("a stored file can be too big", async () => {
  const { env } = makeEnv();
  const token = await signedIn(env);
  const id = await draft(env, token);
  await req(env, "PUT", `/templates/${id}/file`, { token, raw: await encodeTemplateFile({ recipe: lockedRecipe(), slots: lockedSlots }) });
  const r = await req(env, "PUT", `/templates/${id}/asset/0`, { token, raw: bytesOf(10), len: 26 * 1024 * 1024 });
  assert.equal(r.status, 413);
});
