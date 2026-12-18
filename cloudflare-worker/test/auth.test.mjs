// Run:  npm test   (Node 22+)  - uses an in-memory SQLite database as a stand-in for D1.
import { test } from "node:test";
import assert from "node:assert/strict";
import { DatabaseSync } from "node:sqlite";
import { readFileSync } from "node:fs";
import { handleAuth } from "../src/auth.js";

function makeEnv() {
  const db = new DatabaseSync(":memory:");
  db.exec("PRAGMA foreign_keys = ON");
  db.exec(readFileSync(new URL("../schema.sql", import.meta.url), "utf8"));
  const stmt = (sql, params = []) => ({
    bind: (...p) => stmt(sql, p),
    first: async () => db.prepare(sql).get(...params) ?? null,
    all: async () => ({ results: db.prepare(sql).all(...params) }),
    run: async () => { db.prepare(sql).run(...params); return { success: true }; },
    _run: () => db.prepare(sql).run(...params),
  });
  return {
    db,
    env: {
      MEDIA_STORAGE: {
        prepare: (sql) => stmt(sql),
        batch: async (list) => { for (const s of list) s._run(); return []; },
      },
    },
  };
}

const call = (env, method, path, body, token, ip = "1.1.1.1") =>
  handleAuth(new Request("https://w.test" + path, {
    method,
    headers: {
      "Content-Type": "application/json",
      "CF-Connecting-IP": ip,
      ...(token ? { Authorization: `Bearer ${token}` } : {}),
    },
    body: body ? JSON.stringify(body) : undefined,
  }), env, {}).then(async (r) => ({ status: r.status, body: await r.json() }));

const register = (env, username = "rahim_01", password = "secret-pass-1", ip) =>
  call(env, "POST", "/auth/register", { username, password, device: "Test" }, null, ip);
const login = (env, username = "rahim_01", password = "secret-pass-1", ip) =>
  call(env, "POST", "/auth/login", { username, password, device: "Test" }, null, ip);

test("register creates the account, signs in, and stores only a hash", async () => {
  const { env, db } = makeEnv();
  const r = await register(env, "Rahim_01");           // username is case-insensitive
  assert.equal(r.status, 200);
  assert.equal(r.body.user.username, "rahim_01");
  assert.equal((await call(env, "GET", "/auth/me", null, r.body.token)).body.user.id, r.body.user.id);
  const row = db.prepare("SELECT password_hash FROM cutflow_accounts").get();
  assert.match(row.password_hash, /^pbkdf2-sha256\$100000\$/);
  assert.ok(!row.password_hash.includes("secret-pass-1"));
});

test("login works with the right password only", async () => {
  const { env } = makeEnv();
  const r = await register(env);
  const ok = await login(env, "RAHIM_01");
  assert.equal(ok.status, 200);
  assert.equal(ok.body.user.id, r.body.user.id);
  assert.equal((await login(env, "rahim_01", "wrong-password")).status, 401);
  assert.equal((await login(env, "nobody_here", "secret-pass-1")).status, 401);
});

test("duplicate usernames are rejected", async () => {
  const { env } = makeEnv();
  await register(env);
  assert.equal((await register(env, "rahim_01", "another-pass-2")).status, 409);
});

test("bad username or password shape is rejected", async () => {
  const { env } = makeEnv();
  assert.equal((await register(env, "ab")).status, 400);
  assert.equal((await register(env, "has space")).status, 400);
  assert.equal((await register(env, "rahim_01", "short")).status, 400);
  assert.equal((await register(env, "rahim_01", "x".repeat(129))).status, 400);
});

test("old accounts with an empty password hash cannot log in", async () => {
  const { env, db } = makeEnv();
  db.prepare("INSERT INTO cutflow_accounts VALUES ('1','olduser','old','',1,1)").run();
  assert.equal((await login(env, "olduser", "")).status, 401);
  assert.equal((await login(env, "olduser", "anything-123")).status, 401);
});

test("repeated wrong passwords lock the username for a while", async () => {
  const { env } = makeEnv();
  await register(env);
  for (let i = 0; i < 10; i++) await login(env, "rahim_01", "wrong-password", "9.9.9." + i);
  assert.equal((await login(env, "rahim_01", "secret-pass-1", "8.8.8.8")).status, 429);
});

test("logout and delete account", async () => {
  const { env, db } = makeEnv();
  const t1 = (await register(env)).body.token;
  await call(env, "POST", "/auth/logout", null, t1);
  assert.equal((await call(env, "GET", "/auth/me", null, t1)).status, 401);
  const t2 = (await login(env)).body.token;
  assert.equal((await call(env, "POST", "/auth/delete", null, t2)).status, 200);
  assert.equal(db.prepare("SELECT COUNT(*) c FROM cutflow_accounts").get().c, 0);
  assert.equal((await login(env)).status, 401);
});

test("the old Google-account endpoint is gone", async () => {
  const { env } = makeEnv();
  const r = await call(env, "POST", "/auth/device", { email: "a@b.co", deviceKey: "a".repeat(64) });
  assert.equal(r.status, 404);
});
