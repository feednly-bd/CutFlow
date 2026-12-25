// Username + password accounts and session management for Cloudflare Workers.
// Bindings used:  MEDIA_STORAGE (D1)
// MEDIA_BUCKET (R2) is only used to clean up templates when an account is deleted.
//
// Usage inside any existing Worker:
//   import { handleAuth } from "./auth.js";
//   const res = await handleAuth(request, env, ctx);
//   if (res) return res;            // it was an /auth/* request
//
// Routes
//   POST /auth/register      {username, password, device}  -> {token, user}   (creates the account and signs in)
//   POST /auth/login         {username, password, device}  -> {token, user}
//   GET  /auth/me            [Bearer]            -> {user}
//   POST /auth/logout        [Bearer]
//   POST /auth/logout-all    [Bearer]
//   POST /auth/delete        [Bearer]
//
// Passwords are stored only as salted PBKDF2-SHA256 hashes (never in plain text). Session tokens are random and
// only their SHA-256 hash is stored.

const SESSION_TTL = 30 * 24 * 3600;       // 30 days (sliding)
const USERNAME_RE = /^[a-z0-9_]{3,20}$/;
const PASSWORD_MIN = 8;
const PASSWORD_MAX = 128;
const PBKDF2_ITERATIONS = 100000;         // the maximum Cloudflare Workers allows
const LOGIN_FAILS_PER_IP = 30;            // failed logins per IP, per 15 minutes
const LOGIN_FAILS_PER_USER = 10;          // failed logins per username, per 15 minutes
const LOGIN_WINDOW = 15 * 60;
const REGISTER_PER_IP = 10;               // sign-ups per IP, per hour
const REGISTER_WINDOW = 60 * 60;

const now = () => Math.floor(Date.now() / 1000);
const json = (obj, status = 200) =>
  new Response(JSON.stringify(obj), {
    status,
    headers: { "Content-Type": "application/json", "Cache-Control": "no-store" },
  });
const err = (status, message) => json({ error: message }, status);

const b64url = (bytes) => {
  let s = "";
  for (const b of new Uint8Array(bytes)) s += String.fromCharCode(b);
  return btoa(s).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
};
const b64urlDecode = (s) => {
  s = s.replace(/-/g, "+").replace(/_/g, "/");
  while (s.length % 4) s += "=";
  return Uint8Array.from(atob(s), (c) => c.charCodeAt(0));
};
const randomToken = (n = 32) => b64url(crypto.getRandomValues(new Uint8Array(n)));
async function sha256Hex(text) {
  const buf = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(text));
  return [...new Uint8Array(buf)].map((b) => b.toString(16).padStart(2, "0")).join("");
}

// ---------- passwords ----------
async function pbkdf2(password, salt, iterations) {
  const key = await crypto.subtle.importKey("raw", new TextEncoder().encode(password), "PBKDF2", false, ["deriveBits"]);
  return new Uint8Array(await crypto.subtle.deriveBits(
    { name: "PBKDF2", hash: "SHA-256", salt, iterations }, key, 256));
}

async function hashPassword(password) {
  const salt = crypto.getRandomValues(new Uint8Array(16));
  const hash = await pbkdf2(password, salt, PBKDF2_ITERATIONS);
  return `pbkdf2-sha256$${PBKDF2_ITERATIONS}$${b64url(salt)}$${b64url(hash)}`;
}

function timingSafeEqual(a, b) {
  if (a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i++) diff |= a[i] ^ b[i];
  return diff === 0;
}

async function verifyPassword(password, stored) {
  const parts = String(stored || "").split("$");
  if (parts.length !== 4 || parts[0] !== "pbkdf2-sha256") return false;
  const iterations = Number(parts[1]);
  if (!Number.isInteger(iterations) || iterations < 1 || iterations > PBKDF2_ITERATIONS) return false;
  const actual = await pbkdf2(password, b64urlDecode(parts[2]), iterations);
  return timingSafeEqual(actual, b64urlDecode(parts[3]));
}

// Used when the username does not exist, so a wrong username costs the same time as a wrong password.
const DUMMY_HASH = "pbkdf2-sha256$100000$AAAAAAAAAAAAAAAAAAAAAA$AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA";

/** Returns an error message, or null when the credentials have a valid shape. */
function checkCredentials(username, password) {
  if (!USERNAME_RE.test(username))
    return "Username must be 3-20 characters: lowercase letters, digits or underscore";
  if (password.length < PASSWORD_MIN) return `Password must be at least ${PASSWORD_MIN} characters`;
  if (password.length > PASSWORD_MAX) return "Password is too long";
  return null;
}

const readCredentials = (body) => ({
  username: String(body?.username ?? "").trim().toLowerCase(),
  password: typeof body?.password === "string" ? body.password : "",
});

// ---------- rate limiting (stored in D1, survives across Worker instances) ----------
async function isLimited(env, key, max, windowSec) {
  const row = await env.MEDIA_STORAGE.prepare(
    "SELECT hits, window_start FROM cutflow_rate_limits WHERE key = ?").bind(key).first();
  if (!row || row.window_start + windowSec < now()) return false;
  return row.hits >= max;
}
async function addHit(env, key, windowSec) {
  const t = now();
  await env.MEDIA_STORAGE.prepare(
    `INSERT INTO cutflow_rate_limits (key, hits, window_start) VALUES (?, 1, ?)
     ON CONFLICT(key) DO UPDATE SET
       hits = CASE WHEN window_start + ? < ? THEN 1 ELSE hits + 1 END,
       window_start = CASE WHEN window_start + ? < ? THEN ? ELSE window_start END`
  ).bind(key, t, windowSec, t, windowSec, t, t).run();
}
const clientIp = (request) => request.headers.get("CF-Connecting-IP") || "unknown";

// ---------- helpers ----------
async function cleanup(env) {
  const t = now();
  await env.MEDIA_STORAGE.batch([
    env.MEDIA_STORAGE.prepare("DELETE FROM cutflow_sessions WHERE expires_at < ?").bind(t),
    env.MEDIA_STORAGE.prepare("DELETE FROM cutflow_rate_limits WHERE window_start < ?").bind(t - 24 * 3600),
  ]);
}

async function createSession(env, userId, device) {
  const t = now();
  const token = randomToken(32);
  await env.MEDIA_STORAGE.prepare(
    `INSERT INTO cutflow_sessions (token_hash, user_id, device, created_at, last_used_at, expires_at)
     VALUES (?, ?, ?, ?, ?, ?)`
  ).bind(await sha256Hex(token), userId, String(device || "").slice(0, 60), t, t, t + SESSION_TTL).run();
  return token;
}

// Session lookups remembered in this isolate for a minute, so a burst of
// authenticated requests (feed, like, comments) does not each query the
// database for the same session. Logout/delete in this isolate drop the
// entry at once; the TTL bounds how long another isolate can lag behind.
const SESSION_CACHE_MS = 60 * 1000;
const sessionsByEnv = new WeakMap();
function sessionCache(env) {
  let m = sessionsByEnv.get(env);
  if (!m) { m = new Map(); sessionsByEnv.set(env, m); }
  return m;
}
export function forgetSession(env, tokenHash) {
  if (tokenHash) sessionCache(env).delete(tokenHash);
}
function forgetUserSessions(env, userId) {
  const cache = sessionCache(env);
  for (const [hash, entry] of [...cache.entries()]) {
    if (entry.session.userId === userId) cache.delete(hash);
  }
}

export async function sessionFromRequest(request, env) {
  const h = request.headers.get("Authorization") || "";
  const m = /^Bearer\s+(.+)$/i.exec(h);
  if (!m) return null;
  const tokenHash = await sha256Hex(m[1]);
  const cached = sessionCache(env).get(tokenHash);
  if (cached && cached.expiresAt > Date.now()) return cached.session;
  const row = await env.MEDIA_STORAGE.prepare(
    `SELECT s.token_hash, s.user_id, s.last_used_at, a.username, a.name
       FROM cutflow_sessions s JOIN cutflow_accounts a ON a.id = s.user_id
      WHERE s.token_hash = ? AND s.expires_at > ?`
  ).bind(tokenHash, now()).first();
  if (!row) return null;
  // sliding expiry, written at most once per hour
  if (now() - row.last_used_at > 3600) {
    await env.MEDIA_STORAGE.prepare(
      "UPDATE cutflow_sessions SET last_used_at = ?, expires_at = ? WHERE token_hash = ?"
    ).bind(now(), now() + SESSION_TTL, tokenHash).run();
  }
  const session = {
    tokenHash,
    userId: row.user_id,
    user: { id: row.user_id, username: row.username, name: row.name },
  };
  sessionCache(env).set(tokenHash, { session, expiresAt: Date.now() + SESSION_CACHE_MS });
  return session;
}

// ---------- routes ----------
export async function handleAuth(request, env, ctx) {
  const url = new URL(request.url);
  if (!url.pathname.startsWith("/auth/")) return null;
  const route = `${request.method} ${url.pathname}`;

  try {
    switch (route) {
      case "POST /auth/register": {
        const body = await request.json().catch(() => null);
        const { username, password } = readCredentials(body);
        const invalid = checkCredentials(username, password);
        if (invalid) return err(400, invalid);

        const ipKey = `register-ip:${clientIp(request)}`;
        if (await isLimited(env, ipKey, REGISTER_PER_IP, REGISTER_WINDOW))
          return err(429, "Too many sign-ups from this network. Please try again later");
        await addHit(env, ipKey, REGISTER_WINDOW);

        const taken = await env.MEDIA_STORAGE.prepare(
          "SELECT 1 AS x FROM cutflow_accounts WHERE username = ?").bind(username).first();
        if (taken) return err(409, "This username is already taken");

        const id = crypto.randomUUID();
        const t = now();
        try {
          await env.MEDIA_STORAGE.prepare(
            `INSERT INTO cutflow_accounts (id, username, name, password_hash, created_at, last_login_at)
             VALUES (?, ?, ?, ?, ?, ?)`).bind(id, username, username, await hashPassword(password), t, t).run();
        } catch (e) {
          return err(409, "This username is already taken");   // lost a race with the UNIQUE constraint
        }
        const token = await createSession(env, id, body.device);
        if (ctx?.waitUntil) ctx.waitUntil(cleanup(env));
        return json({ token, user: { id, username, name: username } });
      }

      case "POST /auth/login": {
        const body = await request.json().catch(() => null);
        const { username, password } = readCredentials(body);
        if (!username || !password || username.length > 64 || password.length > PASSWORD_MAX)
          return err(401, "Wrong username or password");

        const ipKey = `login-ip:${clientIp(request)}`;
        const userKey = `login-user:${username}`;
        if (await isLimited(env, ipKey, LOGIN_FAILS_PER_IP, LOGIN_WINDOW) ||
            await isLimited(env, userKey, LOGIN_FAILS_PER_USER, LOGIN_WINDOW))
          return err(429, "Too many failed attempts. Please try again in 15 minutes");

        const row = await env.MEDIA_STORAGE.prepare(
          "SELECT id, username, name, password_hash FROM cutflow_accounts WHERE username = ?").bind(username).first();
        const ok = await verifyPassword(password, row ? row.password_hash : DUMMY_HASH);
        if (!row || !ok) {
          await addHit(env, ipKey, LOGIN_WINDOW);
          await addHit(env, userKey, LOGIN_WINDOW);
          return err(401, "Wrong username or password");
        }

        await env.MEDIA_STORAGE.prepare(
          "UPDATE cutflow_accounts SET last_login_at = ? WHERE id = ?").bind(now(), row.id).run();
        const token = await createSession(env, row.id, body.device);
        if (ctx?.waitUntil) ctx.waitUntil(cleanup(env));
        return json({ token, user: { id: row.id, username: row.username, name: row.name } });
      }

      case "GET /auth/me": {
        const s = await sessionFromRequest(request, env);
        return s ? json({ user: s.user }) : err(401, "Not signed in");
      }

      case "POST /auth/logout": {
        const s = await sessionFromRequest(request, env);
        if (s) {
          forgetSession(env, s.tokenHash);
          await env.MEDIA_STORAGE.prepare(
            "DELETE FROM cutflow_sessions WHERE token_hash = ?").bind(s.tokenHash).run();
        }
        return json({ ok: true });
      }

      case "POST /auth/logout-all": {
        const s = await sessionFromRequest(request, env);
        if (!s) return err(401, "Not signed in");
        forgetUserSessions(env, s.userId);
        await env.MEDIA_STORAGE.prepare(
          "DELETE FROM cutflow_sessions WHERE user_id = ?").bind(s.userId).run();
        return json({ ok: true });
      }

      case "POST /auth/delete": {
        const s = await sessionFromRequest(request, env);
        if (!s) return err(401, "Not signed in");
        // remove the user's published templates + their R2 files
        try {
          const { results } = await env.MEDIA_STORAGE.prepare(
            "SELECT id FROM templates WHERE author_id = ?").bind(s.userId).all();
          for (const t of results || []) {
            if (env.MEDIA_BUCKET) await env.MEDIA_BUCKET.delete([
              `cutflow/templates/${t.id}/video.mp4`, `cutflow/templates/${t.id}/thumb.jpg`]);
          }
          await env.MEDIA_STORAGE.prepare("DELETE FROM templates WHERE author_id = ?").bind(s.userId).run();
        } catch (_) { /* templates table may not exist yet */ }
        forgetUserSessions(env, s.userId);
        await env.MEDIA_STORAGE.batch([
          env.MEDIA_STORAGE.prepare("DELETE FROM cutflow_sessions WHERE user_id = ?").bind(s.userId),
          env.MEDIA_STORAGE.prepare("DELETE FROM cutflow_accounts WHERE id = ?").bind(s.userId),
        ]);
        return json({ ok: true });
      }

      default:
        return err(404, "Not found");
    }
  } catch (e) {
    return err(500, "Server error");
  }
}
