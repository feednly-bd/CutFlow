// Edit information of a template: everything about HOW the exported video was edited, as plain data.
// Built on the server from the recipe (the project structure the app sends), so the numbers can't be faked and
// the app has no second copy of the counting rules.
//
// Nothing here is a file. Clips, photos, music, text, effects and animations are only described (position, timing,
// settings). Media files of a template are stored separately in R2: the exported MP4, and the files that must stay
// with the template (clips the creator set to Disabled, sticker pictures, picture backgrounds), referenced from the
// recipe as "tplasset:N".

const NONE = "NONE";
const MAX_ELEMENTS = 500;

const isFx = (e) => typeof e === "string" && e !== NONE;
const num = (v, d = 0) => (typeof v === "number" && Number.isFinite(v) ? v : d);
const arr = (v) => (Array.isArray(v) ? v : []);

/** In / out animation of one element, or null when it has none. */
function animOf(a) {
  if (!a) return null;
  const inType = isFx(a.inType) ? a.inType : null;
  const outType = isFx(a.outType) ? a.outType : null;
  return inType || outType ? { in: inType, out: outType, durationMs: num(a.durationMs, 0) } : null;
}
const animCount = (a) => (animOf(a) ? (isFx(a.inType) ? 1 : 0) + (isFx(a.outType) ? 1 : 0) : 0);

/** Which object an effect layer is aimed at: "main", "all" or the list of overlay indexes. */
function targetOf(layer, pips) {
  const keys = Array.isArray(layer.objects) ? layer.objects : [layer.pipId || "main"];
  return keys.map((k) => {
    if (k === "main" || k === "all") return k;
    const i = pips.findIndex((p) => p.id === k);
    return i >= 0 ? `overlay:${i}` : "overlay";
  });
}

/** A reference to a file that is stored WITH the template: "tplasset:N". */
export const MAX_ASSETS = 48;
const REF = /^tplasset:(\d{1,2})$/;
export const assetIndexOf = (v) => {
  const m = typeof v === "string" ? REF.exec(v) : null;
  return m ? parseInt(m[1], 10) : null;
};

/** Sorted, unique asset numbers that the recipe refers to (clips, overlays, sticker pictures, backgrounds). */
export function collectAssetRefs(recipe) {
  const out = new Set();
  const add = (v) => { const n = assetIndexOf(v); if (n !== null) out.add(n); };
  if (!recipe || typeof recipe !== "object") return [];
  for (const c of arr(recipe.clips)) { add(c.uri); if (c.background) add(c.background.imageUri); }
  for (const p of arr(recipe.pipLayers)) add(p.uri);
  for (const s of arr(recipe.stickerLayers)) add(s.imagePath);
  if (recipe.globalBackground) add(recipe.globalBackground.imageUri);
  return [...out].sort((x, y) => x - y);
}

/**
 * Returns null when the recipe is fine, otherwise a message. A recipe never carries media itself. The only things it
 * may hold are "tplasset:N" references to files stored next to the template file:
 *  - a clip / overlay that is Disabled (templateLocked) MUST point at its stored file and nothing else may have a uri;
 *  - sticker pictures and picture backgrounds may point at a stored file;
 *  - no personal file path, no embedded picture, no audio file.
 */
export function validateRecipe(recipe) {
  if (!recipe || typeof recipe !== "object") return "recipe is required";
  const clips = arr(recipe.clips), pips = arr(recipe.pipLayers), audio = arr(recipe.audioLayers);
  const media = "Template data must not contain media files";
  const slotOk = (item) => {
    const locked = !!item.templateLocked;
    const ref = assetIndexOf(item.uri);
    if (locked) return ref !== null;                       // a Disabled clip must carry its stored file
    return !item.uri;                                      // an Enabled clip must be empty
  };
  for (const c of clips) {
    if (!slotOk(c)) return media;
    if (arr(c.thumbnailUris).length) return media;
    if (c.background && c.background.imageUri && assetIndexOf(c.background.imageUri) === null) return "Template data must not contain pictures";
  }
  for (const p of pips) if (!slotOk(p)) return media;
  for (const a of audio) if (a.uri) return "Template data must not contain audio files";
  for (const s of arr(recipe.stickerLayers)) {
    if (s.imagePath && assetIndexOf(s.imagePath) === null) return "Template data must not contain pictures";
  }
  if (recipe.globalBackground && recipe.globalBackground.imageUri && assetIndexOf(recipe.globalBackground.imageUri) === null)
    return "Template data must not contain pictures";
  for (const n of collectAssetRefs(recipe)) if (n >= MAX_ASSETS) return "Too many stored files in this template";
  return null;
}

/** @param recipe the project structure  @param slots [{ms, video, overlay}] timeline length of every clip slot */
export function buildEditInfo(recipe, slots = []) {
  const clips = arr(recipe.clips), pips = arr(recipe.pipLayers), texts = arr(recipe.textLayers);
  const stickers = arr(recipe.stickerLayers), audio = arr(recipe.audioLayers);
  const fxLayers = arr(recipe.effectLayers), details = arr(recipe.details);
  const slotMs = (i) => num(slots[i] && slots[i].ms, 0);

  const elements = [];
  const effectCount = new Map();
  const addEffect = (name) => effectCount.set(name, (effectCount.get(name) || 0) + 1);
  let animations = 0, transitions = 0, keyframes = 0;

  // ---- main timeline clips
  let t = 0;
  clips.forEach((c, i) => {
    const dur = slotMs(i);
    const kf = arr(c.keyframes).length;
    animations += animCount(c.animation);
    keyframes += kf;
    const hasTransition = i < clips.length - 1 && c.transition && isFx(c.transition.type);
    if (hasTransition) transitions++;
    if (isFx(c.effect)) addEffect(c.effect);
    elements.push({
      kind: "clip", index: i, media: c.type, startMs: t, durationMs: dur, locked: !!slots[i] && !!slots[i].locked,
      speed: num(c.speed, 1), volume: num(c.volume, 1), muted: !!c.isMuted,
      scale: num(c.scale, 1), offsetX: num(c.offsetX), offsetY: num(c.offsetY),
      rotationDegrees: num(c.rotationDegrees), flipH: !!c.flipH, flipV: !!c.flipV, opacity: num(c.opacity, 1),
      filter: isFx(c.filter) ? c.filter : null, filterIntensity: num(c.filterIntensity, 1),
      effect: isFx(c.effect)
        ? { name: c.effect, intensity: num(c.effectIntensity), offsetMs: num(c.effectOffsetMs),
            durationMs: num(c.effectDurationMs, -1), onClip: !!c.effectOnClip }
        : null,
      animation: animOf(c.animation),
      transitionToNext: hasTransition ? { type: c.transition.type, durationMs: num(c.transition.durationMs) } : null,
      keyframes: kf,
    });
    t += dur;
  });

  // ---- overlays
  pips.forEach((p, j) => {
    const kf = arr(p.keyframes).length;
    animations += animCount(p.animation);
    keyframes += kf;
    if (isFx(p.effect)) addEffect(p.effect);
    elements.push({
      kind: "overlay", index: j, media: p.isVideo ? "VIDEO" : "IMAGE", locked: !!slots[clips.length + j] && !!slots[clips.length + j].locked,
      startMs: num(p.startTimeMs), durationMs: slotMs(clips.length + j),
      speed: num(p.speed, 1), volume: num(p.volume, 1), muted: !!p.isMuted,
      scale: num(p.scale, 0.45), offsetX: num(p.offsetX), offsetY: num(p.offsetY),
      rotationDegrees: num(p.rotationDegrees), flipH: !!p.flipH, flipV: !!p.flipV, opacity: num(p.opacity, 1),
      blendMode: p.blendMode || "NORMAL", trackIndex: num(p.trackIndex, -1),
      anchorClipIndex: num(p.anchorClipIndex, -1),
      filter: isFx(p.filter) ? p.filter : null,
      effect: isFx(p.effect)
        ? { name: p.effect, intensity: num(p.effectIntensity), offsetMs: num(p.effectOffsetMs),
            durationMs: num(p.effectDurationMs, -1), onClip: !!p.effectOnClip }
        : null,
      animation: animOf(p.animation),
      keyframes: kf,
    });
  });

  // ---- text and stickers
  texts.forEach((x, i) => {
    animations += animCount(x.animation);
    keyframes += arr(x.keyframes).length;
    elements.push({
      kind: "text", index: i, text: String(x.text ?? "").slice(0, 300),
      startMs: num(x.startTimeMs), durationMs: num(x.durationMs),
      scale: num(x.scale, 1), offsetX: num(x.offsetX), offsetY: num(x.offsetY),
      rotationDegrees: num(x.rotationDegrees), opacity: num(x.opacity, 1),
      fontKey: x.fontKey, fontSizeSp: num(x.fontSizeSp, 26), colorArgb: num(x.colorArgb),
      animation: animOf(x.animation), keyframes: arr(x.keyframes).length,
    });
  });
  stickers.forEach((x, i) => {
    animations += animCount(x.animation);
    keyframes += arr(x.keyframes).length;
    elements.push({
      kind: "sticker", index: i, glyph: String(x.glyph ?? "").slice(0, 16), label: String(x.label ?? "").slice(0, 40),
      startMs: num(x.startTimeMs), durationMs: num(x.durationMs),
      scale: num(x.scale, 1), offsetX: num(x.offsetX), offsetY: num(x.offsetY),
      rotationDegrees: num(x.rotationDegrees), opacity: num(x.opacity, 1),
      animation: animOf(x.animation), keyframes: arr(x.keyframes).length,
    });
  });

  // ---- effect lane
  fxLayers.forEach((e, i) => {
    if (isFx(e.effect)) addEffect(e.effect);
    elements.push({
      kind: "effect", index: i, name: e.effect, intensity: num(e.intensity), speed: num(e.speed, 1),
      size: num(e.size, 1), blend: num(e.blend, 1),
      startMs: num(e.startMs), endMs: num(e.endMs), durationMs: Math.max(0, num(e.endMs) - num(e.startMs)),
      targets: targetOf(e, pips),
    });
  });

  // ---- music (only described: the audio file itself is not stored)
  audio.forEach((a, i) => {
    const span = Math.max(0, num(a.trimEndMs) - num(a.trimStartMs));
    elements.push({
      kind: "audio", index: i, title: String(a.title ?? "").slice(0, 60),
      startMs: num(a.startTimeMs), durationMs: Math.round(span / Math.min(Math.max(num(a.speed, 1), 0.25), 4)),
      volume: num(a.volume, 1), muted: !!a.isMuted, fadeInMs: num(a.fadeInMs), fadeOutMs: num(a.fadeOutMs),
      fileStored: false,
    });
  });

  const effects = [...effectCount.entries()]
    .map(([name, count]) => ({ name, count }))
    .sort((a, b) => b.count - a.count || a.name.localeCompare(b.name));
  const effectTotal = effects.reduce((n, e) => n + e.count, 0);

  return {
    version: 1,
    counts: {
      clips: clips.length,
      overlays: pips.length,
      texts: texts.length,
      stickers: stickers.length,
      audioTracks: audio.length,
      animations,
      transitions,
      effects: effectTotal,
      effectLayers: fxLayers.filter((e) => isFx(e.effect)).length,
      detailRegions: details.length,
      keyframes,
      lockedClips: slots.filter((x) => x && x.locked).length,   // Disabled slots: fixed, stored with the template
    },
    effects,                                   // which effects, and how often each one is used
    elements: elements.slice(0, MAX_ELEMENTS), // every element: where (start/duration/position) and how (settings)
  };
}

/** The short form shown in the feed. */
export const summaryOf = (info) => ({ counts: info.counts, effects: info.effects });
