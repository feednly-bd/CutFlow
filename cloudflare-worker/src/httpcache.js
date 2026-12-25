// Response caching for public GETs, so repeat requests never reach the database.
//
// Two layers:
//  1. An in-isolate cache (per env): a public GET answered once is answered
//     from memory until it expires or a mutation in this isolate invalidates
//     it. No D1 query, no R2 read.
//  2. ETag revalidation: every cacheable JSON answer carries a strong ETag
//     (SHA-256 of the body). A client that already has the answer sends
//     If-None-Match and gets a 304 with no body — from the in-isolate cache
//     when present, so the database is not touched at all.
//
// Personalized answers (anything that depends on the signed-in viewer) are
// never stored here; callers only cache guest/public responses.

const TTL_MS = 5 * 60 * 1000;
const MAX_ENTRIES = 200;

// env object -> Map(key -> {body, etag, expiresAt, cacheControl})
const cachesByEnv = new WeakMap();

function cacheFor(env) {
  let cache = cachesByEnv.get(env);
  if (!cache) {
    cache = new Map();
    cachesByEnv.set(env, cache);
  }
  return cache;
}

export async function etagFor(text) {
  const buf = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(text));
  const hex = [...new Uint8Array(buf)].map((b) => b.toString(16).padStart(2, "0")).join("");
  return `"${hex}"`;
}

/** True when the client's If-None-Match already matches [etag]. */
export function ifNoneMatchHits(request, etag) {
  if (!etag) return false;
  const header = request.headers.get("If-None-Match");
  if (!header) return false;
  return header.split(",").map((s) => s.trim().replace(/^W\//, "")).includes(etag);
}

function responseFrom(entry, request) {
  if (ifNoneMatchHits(request, entry.etag)) {
    return new Response(null, {
      status: 304,
      headers: { ETag: entry.etag, "Cache-Control": entry.cacheControl },
    });
  }
  return new Response(entry.body, {
    status: 200,
    headers: {
      "Content-Type": "application/json",
      ETag: entry.etag,
      "Cache-Control": entry.cacheControl,
    },
  });
}

/**
 * The cached public response for [key], or null when it must be produced.
 * A hit never touches the database.
 */
export function publicCacheGet(env, request, key) {
  const cache = cacheFor(env);
  const entry = cache.get(key);
  if (!entry) return null;
  if (entry.expiresAt < Date.now()) {
    cache.delete(key);
    return null;
  }
  return responseFrom(entry, request);
}

/**
 * Stores a public JSON answer under [key] and returns its Response
 * (304 when the client already has exactly this body).
 */
export async function publicCachePut(env, request, key, obj, cacheControl) {
  const body = JSON.stringify(obj);
  const entry = {
    body,
    etag: await etagFor(body),
    expiresAt: Date.now() + TTL_MS,
    cacheControl,
  };
  const cache = cacheFor(env);
  if (cache.size >= MAX_ENTRIES) {
    // Drop the oldest entries; this cache is a shortcut, never the truth.
    for (const old of [...cache.keys()].slice(0, cache.size - MAX_ENTRIES + 1)) cache.delete(old);
  }
  cache.set(key, entry);
  return responseFrom(entry, request);
}

/** Drops cached public answers whose key starts with [prefix] (after a mutation). */
export function publicCacheInvalidate(env, prefix) {
  const cache = cacheFor(env);
  for (const key of [...cache.keys()]) {
    if (key.startsWith(prefix)) cache.delete(key);
  }
}

/** Test/diagnostic helper: how many public answers are held for this env. */
export function publicCacheSize(env) {
  return cacheFor(env).size;
}
