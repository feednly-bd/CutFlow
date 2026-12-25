// The CutFlow template file (.cftpl): everything about HOW a video was edited, and nothing else.
//
// It is NOT a ZIP and can never carry media: no video, photo or audio is ever put in it. It is a small binary
// container around one JSON document (the edit structure of the project: every clip / overlay / text / sticker /
// effect / animation with its position and settings, plus the length of every clip slot).
//
//   bytes 0-4    "CFTPL"
//   byte  5      format version (1)
//   bytes 6-7    reserved (0)
//   bytes 8-11   length of the payload, unsigned big-endian
//   bytes 12-43  SHA-256 of the payload
//   bytes 44-    payload = gzip( UTF-8 JSON {format, version, recipe, slots} )
//
// The Android app writes and reads the same layout (templates/TemplateFile.kt).

export const TPL_VERSION = 1;
export const TPL_FORMAT = "cutflow-template";
const HEADER = 44;
const MAGIC = [0x43, 0x46, 0x54, 0x50, 0x4c];     // "CFTPL"
export const MAX_FILE_BYTES = 1024 * 1024;         // the whole file
export const MAX_JSON_BYTES = 4 * 1024 * 1024;     // after unpacking (guards against decompression bombs)

const sha256 = async (u8) => new Uint8Array(await crypto.subtle.digest("SHA-256", u8));

async function gzip(u8) {
  const stream = new Blob([u8]).stream().pipeThrough(new CompressionStream("gzip"));
  return new Uint8Array(await new Response(stream).arrayBuffer());
}

async function gunzip(u8, max) {
  const reader = new Blob([u8]).stream().pipeThrough(new DecompressionStream("gzip")).getReader();
  const parts = [];
  let total = 0;
  for (;;) {
    const { done, value } = await reader.read();
    if (done) break;
    total += value.length;
    if (total > max) { await reader.cancel(); throw new Error("Template file is too large"); }
    parts.push(value);
  }
  const out = new Uint8Array(total);
  let off = 0;
  for (const p of parts) { out.set(p, off); off += p.length; }
  return out;
}

/** doc = {recipe, slots}; returns the bytes of a .cftpl file. */
export async function encodeTemplateFile(doc) {
  const text = JSON.stringify({ format: TPL_FORMAT, version: TPL_VERSION, recipe: doc.recipe, slots: doc.slots });
  const payload = await gzip(new TextEncoder().encode(text));
  const out = new Uint8Array(HEADER + payload.length);
  out.set(MAGIC, 0);
  out[5] = TPL_VERSION;
  new DataView(out.buffer).setUint32(8, payload.length, false);
  out.set(await sha256(payload), 12);
  out.set(payload, HEADER);
  return out;
}

/** Returns {recipe, slots}; throws Error with a readable message when the file is not a valid template file. */
export async function decodeTemplateFile(bytes) {
  const u8 = bytes instanceof Uint8Array ? bytes : new Uint8Array(bytes);
  if (u8.length < HEADER || !MAGIC.every((b, i) => u8[i] === b)) throw new Error("This is not a CutFlow template file");
  if (u8[5] !== TPL_VERSION) throw new Error("Unsupported template file version");
  const len = new DataView(u8.buffer, u8.byteOffset, u8.byteLength).getUint32(8, false);
  if (len !== u8.length - HEADER) throw new Error("Template file is damaged");
  const payload = u8.subarray(HEADER);
  const hash = await sha256(payload);
  for (let i = 0; i < 32; i++) if (hash[i] !== u8[12 + i]) throw new Error("Template file is damaged");
  let doc;
  try {
    doc = JSON.parse(new TextDecoder().decode(await gunzip(payload, MAX_JSON_BYTES)));
  } catch (e) {
    throw new Error(e && e.message === "Template file is too large" ? e.message : "Template file is damaged");
  }
  if (!doc || doc.format !== TPL_FORMAT || typeof doc.recipe !== "object" || doc.recipe === null || !Array.isArray(doc.slots))
    throw new Error("This is not a CutFlow template file");
  return { recipe: doc.recipe, slots: doc.slots };
}
