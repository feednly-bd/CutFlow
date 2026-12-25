// CutFlow Admin Panel — Effect file upload fix (drop-in helper, framework-agnostic)
//
// Problem (screenshot, 2026-12-25): saving "Corner Wave" with CornerWaveEffect.kt
// published the effect, then showed:
//   "ইফেক্ট সংরক্ষিত হয়েছে, কিন্তু ফাইল আপলোড হয়নি:
//    এই ধরনের ফাইল নেওয়া হয় না (json, zip, cube, 3dl, glsl, frag, fx, ছবি, ভিডিও)"
// The panel's file-type allowlist was missing "kt" (and "shader"/"txt"), and the
// file was attached AFTER saving, so a rejected file left a published effect with
// no shader. The Worker backend already accepts .kt effect files
// (cloudflare-worker/src/effectfile.js) when they arrive as
//   effectFile: { name, text }
// inside the POST /catalog body — the panel just never sent them.
//
// Fix, in the admin panel code:
//   1. Add "kt", "shader", "txt", "fs" to the accepted-types list (and to the
//      file input's accept attribute and the error message text).
//   2. For shader files (.kt/.glsl/.frag/.fx/.shader/.txt/.fs/.json), do NOT use
//      the generic file-attach upload. Read the file as text and send it in the
//      SAME POST /catalog request as effectFile + effectFileName (see below).
//   3. Validate the file type BEFORE saving, and show the success toast only
//      after that single request succeeds. Never publish first and attach later.
//
// The functions below implement 2+3; wire saveEffectAtomically() to the panel's
// existing "save effect" handler and its existing POST helper.

export const EFFECT_SHADER_EXTS = ["kt", "glsl", "frag", "fx", "shader", "txt", "fs", "json"];
export const EFFECT_FILE_ACCEPT =
  ".kt,.glsl,.frag,.fx,.shader,.txt,.fs,.json,.zip,.cube,.3dl,image/*,video/*";
export const EFFECT_FILE_TYPE_ERROR =
  "এই ধরনের ফাইল নেওয়া হয় না (kt, json, zip, cube, 3dl, glsl, frag, fx, shader, txt, ছবি, ভিডিও)";

export function fileExt(name) {
  const m = /\.([a-z0-9]+)$/i.exec(String(name || ""));
  return m ? m[1].toLowerCase() : "";
}

export function isEffectShaderFile(file) {
  return !!file && EFFECT_SHADER_EXTS.includes(fileExt(file.name));
}

/**
 * Builds the POST /catalog payload for an effect.
 * `form` is the panel's existing form values ({ id, title, category, baseEffect,
 * power, speed, size, blend, status, ... }). Throws (Bengali message) BEFORE any
 * network call if the chosen file type is not accepted, so nothing is saved or
 * published with a missing shader.
 */
export async function buildEffectSavePayload(form, file) {
  const payload = { ...form, kind: form.kind || "effect" };
  if (!file) return payload;

  if (isEffectShaderFile(file)) {
    // The creator's own shader: the Worker parses .kt/.glsl/... itself and stores
    // the shader as a CUSTOM effect. Sending effectFileName too lets the Worker
    // refuse the save if the content ever goes missing again.
    payload.effectFile = { name: file.name, text: await file.text() };
    payload.effectFileName = file.name;
    delete payload.baseEffect; // the uploaded shader IS the effect
    return payload;
  }

  // Non-shader attachments (preview image/video, zip, cube, 3dl) keep the panel's
  // existing generic upload path; the caller handles those after this returns.
  payload.attachmentFile = file;
  return payload;
}

/**
 * One atomic save: validate -> single POST /catalog (shader included) -> only
 * then report success. `postCatalog(payload)` is the panel's existing request
 * helper (must include the X-Admin-Key header) and must throw/reject on a
 * non-2xx response with the server's error message.
 */
export async function saveEffectAtomically({ form, file, postCatalog }) {
  if (file && !isEffectShaderFile(file) && !/^(zip|cube|3dl)$/.test(fileExt(file.name)) &&
      !/^(image|video)\//.test(file.type || "")) {
    throw new Error(EFFECT_FILE_TYPE_ERROR);
  }
  const payload = await buildEffectSavePayload(form, file);
  const attachment = payload.attachmentFile;
  delete payload.attachmentFile;
  const saved = await postCatalog(payload); // throws -> nothing was published
  return { saved, attachment }; // upload `attachment` (if any) only after this
}
