// Font templates: animated text designs (news titles, lower thirds, headlines ...) that the app applies to a text layer.
// A template is DATA only; the app maps it onto the text options it already has, so the preview and the exported
// video look identical and no code is ever downloaded. The admin can upload as many as wanted: they appear in the
// app after the built-in ones, with no app update.
//
// The design format is the SAME one the app accepts for a local upload: canonical field names plus the common
// aliases / casings / colour formats are normalised here exactly as in the app (FontTemplate.kt), so no element
// of an uploaded template (animation, colours, background, gradient, shadow, border, glow, opacity, spacing,
// layout, per-direction timing) is dropped or silently replaced on its way through the server.
//
//   {
//     "font": "bebas",                       // jakarta | space | bebas | playfair | pacifico | mono | custom:<file>
//     "color": "#FFFFFF", "bold": true, "italic": false, "underline": false,
//     "size": 30, "align": "center",         // left | center | right | justify
//     "opacity": 1, "letterSpacing": 0, "lineHeight": 0,
//     "bg": { "style": "BOX", "color": "#D50000", "opacity": 1, "padding": 10, "corner": 4,
//             "gradientMid": "#691226", "gradientEnd": "#342630" },
//     "shadow": { "color": "#000000", "blur": 6, "opacity": 0.7, "dx": 2, "dy": 3 },
//     "border": { "color": "#000000", "width": 2, "opacity": 1 },
//     "glow":   { "color": "#1BE3DA", "blur": 12, "opacity": 0.9 },
//     "anim": { "in": "SLIDE_LEFT", "out": "FADE", "durationMs": 600, "delayMs": 0,
//               "intensity": 1, "easing": "LINEAR",
//               "outDurationMs": 400, "outDelayMs": 0, "outIntensity": 1, "outEasing": "LINEAR" },
//     "layout": { "offsetX": 0, "offsetY": 0.2, "scale": 1, "rotation": 0, "boxWidth": 0 },
//     "sample": "BREAKING NEWS"
//   }

export const FONTS = new Set(["jakarta", "space", "bebas", "playfair", "pacifico", "mono"]);
export const ALIGNS = new Set(["left", "center", "right", "justify"]);
export const BG_STYLES = new Set(["NONE", "BOX", "SQUARE", "PILL", "HIGHLIGHT", "OUTLINE"]);
export const ANIMS = new Set([
  "NONE", "FADE", "SLIDE_UP", "SLIDE_DOWN", "SLIDE_LEFT", "SLIDE_RIGHT",
  "ZOOM_IN", "ZOOM_OUT", "SPIN", "BOUNCE", "BAR_REVEAL", "TYPEWRITER",
]);

const MAX_STYLE_BYTES = 20000;
const isObj = (v) => !!v && typeof v === "object" && !Array.isArray(v);
const num = (v, lo, hi, d) => {
  const n = typeof v === "string" ? parseFloat(v) : Number(v);
  return Number.isFinite(n) ? Math.min(hi, Math.max(lo, n)) : d;
};
const hasNum = (v) => Number.isFinite(typeof v === "string" ? parseFloat(v) : Number(v)) && v !== "" && v != null;
const bool = (v, d = false) => {
  if (v === true || v === 1) return true;
  if (v === false || v === 0) return false;
  if (typeof v === "string") {
    const t = v.trim().toLowerCase();
    if (["true", "yes", "on", "1"].includes(t)) return true;
    if (["false", "no", "off", "0"].includes(t)) return false;
  }
  return d;
};
const text = (s, max) => String(s ?? "").replace(/[\u0000-\u001f]/g, " ").trim().slice(0, max);

/** First present (non-null) value among alias keys, case-insensitively. */
function get(obj, ...keys) {
  if (!isObj(obj)) return undefined;
  for (const k of keys) if (obj[k] != null) return obj[k];
  const lower = new Set(keys.map((k) => k.toLowerCase()));
  for (const [k, v] of Object.entries(obj)) {
    if (v != null && lower.has(k.toLowerCase())) return v;
  }
  return undefined;
}

const NAMED = {
  black: "#000000", white: "#FFFFFF", red: "#FF0000", green: "#008000", lime: "#00FF00",
  blue: "#0000FF", yellow: "#FFFF00", cyan: "#00FFFF", aqua: "#00FFFF", magenta: "#FF00FF",
  fuchsia: "#FF00FF", orange: "#FFA500", purple: "#800080", pink: "#FFC0CB", brown: "#A52A2A",
  gray: "#808080", grey: "#808080", silver: "#C0C0C0", gold: "#FFD700", navy: "#000080",
  teal: "#008080", maroon: "#800000", olive: "#808000", transparent: "#00000000",
};
const hexOf = (a, r, g, b) => {
  const p = (v) => Math.round(Math.min(255, Math.max(0, v))).toString(16).padStart(2, "0").toUpperCase();
  return a >= 255 ? `#${p(r)}${p(g)}${p(b)}` : `#${p(a)}${p(r)}${p(g)}${p(b)}`;
};

/** Any colour representation a file may use -> canonical "#RRGGBB"/"#AARRGGBB", or null. */
export function normalizeColor(v) {
  if (typeof v === "number" && Number.isFinite(v)) {
    const n = Math.trunc(v);
    return n > 0xffffff
      ? hexOf((n >>> 24) & 255, (n >>> 16) & 255, (n >>> 8) & 255, n & 255)
      : hexOf(255, (n >>> 16) & 255, (n >>> 8) & 255, n & 255);
  }
  if (Array.isArray(v) && v.length >= 3) {
    const ch = (x) => { const n = Number(x); return n <= 1 ? n * 255 : n; };
    return hexOf(v.length >= 4 ? ch(v[3]) : 255, ch(v[0]), ch(v[1]), ch(v[2]));
  }
  if (isObj(v)) {
    const inner = normalizeColor(get(v, "hex", "value", "color", "colour"));
    if (inner) return inner;
    const r = get(v, "r", "red"), g = get(v, "g", "green"), b = get(v, "b", "blue");
    if (r == null || g == null || b == null) return null;
    const ch = (x) => { const n = Number(x); return n <= 1 ? n * 255 : n; };
    const a = get(v, "a", "alpha", "opacity");
    return hexOf(a == null ? 255 : ch(a), ch(r), ch(g), ch(b));
  }
  if (typeof v !== "string") return null;
  const raw = v.trim();
  if (NAMED[raw.toLowerCase()]) return NAMED[raw.toLowerCase()];
  const rgb = /^rgba?\(\s*([\d.]+%?)\s*[, ]\s*([\d.]+%?)\s*[, ]\s*([\d.]+%?)\s*(?:[,/]\s*([\d.]+%?))?\s*\)$/i.exec(raw);
  if (rgb) {
    const ch = (s) => {
      const n = parseFloat(s);
      return s.endsWith("%") ? n / 100 * 255 : n <= 1 && s.includes(".") ? n * 255 : n;
    };
    const a = rgb[4] == null || rgb[4] === "" ? 255
      : rgb[4].endsWith("%") ? parseFloat(rgb[4]) / 100 * 255
      : (parseFloat(rgb[4]) <= 1 ? parseFloat(rgb[4]) * 255 : parseFloat(rgb[4]));
    return hexOf(a, ch(rgb[1]), ch(rgb[2]), ch(rgb[3]));
  }
  const h = raw.replace(/^#/, "").replace(/^0x/i, "");
  if (!/^[0-9a-fA-F]+$/.test(h)) return null;
  if (h.length === 3) return "#" + [...h].map((c) => c + c).join("").toUpperCase();
  if (h.length === 4) return "#" + [...h].map((c) => c + c).join("").toUpperCase();
  if (h.length === 6 || h.length === 8) return "#" + h.toUpperCase();
  return null;
}
const color = (v, d) => normalizeColor(v) ?? d;

export function fontKeyOf(font) {
  if (typeof font !== "string" || !font.trim()) return null;
  const raw = font.trim();
  if (raw.startsWith("custom:")) return raw;
  if (raw.startsWith("custom/")) return "custom:" + raw.slice(7);
  const file = raw.split("/").pop();
  if (/\.(ttf|otf|ttc)$/i.test(file)) return "custom:" + file;
  const token = raw.toLowerCase().replace(/[^a-z0-9]/g, "");
  return {
    jakarta: "jakarta", plusjakartasans: "jakarta", modernsans: "jakarta",
    sans: "jakarta", sansserif: "jakarta",
    space: "space", spacegrotesk: "space", spacetech: "space",
    bebas: "bebas", bebasneue: "bebas", cinemabold: "bebas",
    playfair: "playfair", playfairdisplay: "playfair", editorialserif: "playfair", serif: "playfair",
    pacifico: "pacifico", brushscript: "pacifico", script: "pacifico",
    mono: "mono", jetbrainsmono: "mono", timecodemono: "mono", monospace: "mono",
  }[token] ?? null;
}

export function animationOf(name) {
  if (typeof name !== "string") return "NONE";
  const token = name.trim().toUpperCase().replace(/[\s-]+/g, "_");
  const canonical = {
    FADE_IN: "FADE", FADE_OUT: "FADE", CROSSFADE: "FADE", DISSOLVE: "FADE",
    SLIDE_FROM_LEFT: "SLIDE_RIGHT", ENTER_FROM_LEFT: "SLIDE_RIGHT", FROM_LEFT: "SLIDE_RIGHT",
    SLIDE_FROM_RIGHT: "SLIDE_LEFT", ENTER_FROM_RIGHT: "SLIDE_LEFT", FROM_RIGHT: "SLIDE_LEFT",
    SLIDE_FROM_TOP: "SLIDE_DOWN", ENTER_FROM_TOP: "SLIDE_DOWN", FROM_TOP: "SLIDE_DOWN", DROP_IN: "SLIDE_DOWN",
    SLIDE_FROM_BOTTOM: "SLIDE_UP", ENTER_FROM_BOTTOM: "SLIDE_UP", FROM_BOTTOM: "SLIDE_UP", RISE: "SLIDE_UP",
    SLIDE_TO_LEFT: "SLIDE_LEFT", SLIDE_TO_RIGHT: "SLIDE_RIGHT",
    SLIDE_TO_TOP: "SLIDE_UP", SLIDE_TO_BOTTOM: "SLIDE_DOWN",
    ZOOM: "ZOOM_IN", POP: "ZOOM_IN", POP_IN: "ZOOM_IN", SCALE_IN: "ZOOM_IN", GROW: "ZOOM_IN",
    SCALE_OUT: "ZOOM_OUT", SHRINK: "ZOOM_OUT",
    ROTATE: "SPIN", ROTATION: "SPIN", BOUNCE_IN: "BOUNCE", BOUNCE_OUT: "BOUNCE",
    BAR: "BAR_REVEAL", CINEMATIC: "BAR_REVEAL", CINEMATIC_BAR: "BAR_REVEAL",
    TYPE: "TYPEWRITER", TYPING: "TYPEWRITER", LETTER_BY_LETTER: "TYPEWRITER", CHAR_BY_CHAR: "TYPEWRITER",
    NO_ANIMATION: "NONE", STATIC: "NONE", OFF: "NONE",
  }[token] ?? token;
  return ANIMS.has(canonical) ? canonical : "NONE";
}

export function bgStyleOf(name) {
  if (typeof name !== "string") return "NONE";
  const token = name.trim().toUpperCase().replace(/[\s-]+/g, "_");
  const canonical = {
    ROUNDED: "BOX", ROUNDED_BOX: "BOX", CARD: "BOX", LABEL: "BOX",
    RECTANGLE: "SQUARE", RECT: "SQUARE", BAR: "SQUARE", SQUARE_BOX: "SQUARE",
    CAPSULE: "PILL", ROUNDED_PILL: "PILL",
    MARKER: "HIGHLIGHT", HIGHLIGHTER: "HIGHLIGHT",
    STROKE: "OUTLINE", BORDER: "OUTLINE", FRAME: "OUTLINE",
    TRANSPARENT: "NONE", OFF: "NONE", NO_BACKGROUND: "NONE",
  }[token] ?? token;
  return BG_STYLES.has(canonical) ? canonical : "NONE";
}

const easingOf = (name) => {
  const token = String(name ?? "").trim().toUpperCase().replace(/[\s-]+/g, "_");
  return { EASE_IN: "EASE_IN", EASEIN: "EASE_IN", IN: "EASE_IN",
           EASE_OUT: "EASE_OUT", EASEOUT: "EASE_OUT", OUT: "EASE_OUT",
           EASE_IN_OUT: "EASE_IN_OUT", EASEINOUT: "EASE_IN_OUT", EASE: "EASE_IN_OUT",
           SMOOTH: "EASE_IN_OUT" }[token] ?? "LINEAR";
};
const opacity = (v, d) => {
  if (!hasNum(v)) return d;
  const n = num(v, 0, 100, d);
  return Math.min(1, Math.max(0, n > 1 ? n / 100 : n));
};
const durationMs = (obj, ...keys) => {
  if (!isObj(obj)) return undefined;
  if (hasNum(get(obj, "durationMs", "durationMillis"))) return Math.round(num(get(obj, "durationMs", "durationMillis"), 50, 10000, 500));
  const sec = get(obj, "durationSec", "durationSeconds", "durationS");
  if (hasNum(sec)) return Math.round(num(Number(sec) * 1000, 50, 10000, 500));
  const v = get(obj, ...keys);
  if (!hasNum(v)) return undefined;
  const n = Number(v);
  return Math.round(Math.min(10000, Math.max(50, n <= 20 ? n * 1000 : n)));
};
const delayMs = (obj) => {
  if (!isObj(obj)) return undefined;
  if (hasNum(get(obj, "delayMs"))) return Math.round(num(get(obj, "delayMs"), 0, 5000, 0));
  const sec = get(obj, "delaySec", "delaySeconds");
  if (hasNum(sec)) return Math.round(num(Number(sec) * 1000, 0, 5000, 0));
  const v = get(obj, "delay");
  if (!hasNum(v)) return undefined;
  const n = Number(v);
  return Math.round(Math.min(5000, Math.max(0, n <= 5 ? n * 1000 : n)));
};
const intensity = (obj) => {
  const v = isObj(obj) ? get(obj, "intensity", "strength", "power") : undefined;
  if (!hasNum(v)) return undefined;
  const n = Number(v);
  return Math.min(2, Math.max(0, n > 2 && n <= 200 ? n / 100 : n));
};

const DESIGN_KEYS = new Set([
  "font", "fontfamily", "fontname", "typeface", "color", "colour", "textcolor", "textcolour",
  "foregroundcolor", "bold", "italic", "underline", "fontweight", "fontstyle", "size",
  "fontsize", "textsize", "align", "textalign", "alignment", "opacity", "alpha",
  "letterspacing", "tracking", "lineheight", "leading", "bg", "background", "bgcolor",
  "backgroundcolor", "shadow", "shadowcolor", "border", "stroke", "outline", "bordercolor",
  "strokecolor", "glow", "glowcolor", "anim", "animation", "entrance", "exit", "inanimation",
  "outanimation", "sample", "sampletext", "previewtext", "layout", "position", "offsetx",
  "offsety", "scale", "rotation", "boxwidth", "fontfile", "fontcolor", "fillcolor",
  "bgstyle", "backgroundstyle", "shadowblur", "shadowopacity", "glowblur",
  "glowopacity", "gradient", "gradientcolors", "gradientmid", "gradientend",
]);
const hasDesign = (obj) => isObj(obj) &&
  Object.keys(obj).some((k) => DESIGN_KEYS.has(k.toLowerCase()));

/** Checks an admin-supplied template (object or JSON text) and returns { style: <clean object> } or { error }. */
export function validateFontStyle(input) {
  let s = input;
  if (typeof s === "string") {
    if (s.length > 120000) return { error: "style is too large" };
    try { s = JSON.parse(s); } catch { return { error: "style must be valid JSON" }; }
  }
  if (!isObj(s)) return { error: "style must be a JSON object" };
  // A wrapper ({style:{...}} / {design:{...}}) or the design itself. A nested
  // design that carries nothing recognisable is an error, never defaults.
  const nested = ["style", "design", "template", "data", "config"]
    .map((k) => s[k]).find((v) => isObj(v) && hasDesign(v));
  // Title/sample/params next to the nested design must not shadow it.
  const outerSubstantive = Object.keys(s).some((k) => {
    const key = k.toLowerCase();
    return DESIGN_KEYS.has(key) &&
      !["sample", "sampletext", "previewtext"].includes(key);
  });
  const src = nested && !outerSubstantive ? nested : s;
  const outerSample = src === nested
    ? get(s, "sample", "sampleText", "previewText", "text") : undefined;
  if (!hasDesign(src)) return { error: "style carries no recognisable design fields" };

  const fontRaw = get(src, "font", "fontFamily", "fontName", "typeface");
  const alignRaw = String(get(src, "align", "textAlign", "alignment") ?? "left").toLowerCase();
  const align = { start: "left", end: "right", centre: "center", justified: "justify" }[alignRaw]
    ?? (ALIGNS.has(alignRaw) ? alignRaw : "left");
  const weight = get(src, "fontWeight", "weight");
  const bold = get(src, "bold", "isBold") != null ? bool(get(src, "bold", "isBold"))
    : typeof weight === "string"
      ? ["bold", "semibold", "semi-bold", "black", "heavy", "extrabold"].includes(weight.toLowerCase())
      : hasNum(weight) ? Number(weight) >= 600 : false;
  const italic = get(src, "italic", "isItalic") != null ? bool(get(src, "italic", "isItalic"))
    : ["italic", "oblique"].includes(String(get(src, "fontStyle") ?? "").toLowerCase());

  // Background: object, colour, style name, or flat bgColor; gradient stops completed.
  const bgEl = get(src, "bg", "background");
  const bg = isObj(bgEl) ? bgEl : {};
  const gradientSrc = get(bg, "gradient") ?? get(src, "gradient");
  const gradient = isObj(gradientSrc) ? gradientSrc : {};
  const gradientArrayRaw = get(bg, "gradientColors", "gradientStops")
    ?? get(src, "gradientColors", "gradientStops");
  const gradientArray = Array.isArray(gradientArrayRaw)
    ? gradientArrayRaw.map(normalizeColor).filter(Boolean) : [];
  const gStart = normalizeColor(get(gradient, "start", "from", "left", "color1"))
    ?? gradientArray[0]
    ?? normalizeColor(get(bg, "gradientStart", "gradientFrom")
      ?? get(src, "gradientStart", "gradientFrom"));
  const gEnd = normalizeColor(get(gradient, "end", "to", "right", "color3"))
    ?? (gradientArray.length >= 2 ? gradientArray[gradientArray.length - 1] : undefined)
    ?? normalizeColor(get(bg, "gradientEnd", "gradientTo")
      ?? get(src, "gradientEnd", "gradientTo"));
  let gMid = normalizeColor(get(gradient, "mid", "middle", "center", "color2"))
    ?? (gradientArray.length >= 3
      ? gradientArray[Math.floor(gradientArray.length / 2)] : undefined)
    ?? normalizeColor(get(bg, "gradientMid", "gradientMiddle")
      ?? get(src, "gradientMid", "gradientMiddle"));
  const bgColor = normalizeColor(get(bg, "color", "colour", "fill"))
    ?? normalizeColor(bgEl)
    ?? normalizeColor(get(src, "bgColor", "backgroundColor", "labelColor"))
    ?? gStart ?? "#000000";
  // A two-stop gradient gets a true midpoint, not a copy of the end.
  if (!gMid && gEnd) {
    const chan = (hex, i) => {
      const h = hex.slice(1);
      const full = h.length === 8 ? h : "FF" + h;
      return parseInt(full.slice(i * 2, i * 2 + 2), 16);
    };
    gMid = hexOf(
      (chan(bgColor, 0) + chan(gEnd, 0)) / 2, (chan(bgColor, 1) + chan(gEnd, 1)) / 2,
      (chan(bgColor, 2) + chan(gEnd, 2)) / 2, (chan(bgColor, 3) + chan(gEnd, 3)) / 2);
  }
  const flatBgStyle = get(src, "bgStyle", "backgroundStyle");
  let bgStyle = bgStyleOf(
    typeof get(bg, "style", "shape", "type") === "string" ? get(bg, "style", "shape", "type")
    : typeof flatBgStyle === "string" ? flatBgStyle
    : typeof bgEl === "string" && !normalizeColor(bgEl) ? bgEl : "NONE"
  );
  const explicitBgColor = normalizeColor(get(bg, "color", "colour", "fill"))
    ?? normalizeColor(bgEl)
    ?? normalizeColor(get(src, "bgColor", "backgroundColor", "labelColor"));
  if (bgStyle === "NONE" && (explicitBgColor || gMid || gEnd)) bgStyle = "BOX";
  if ((gMid || gEnd) && bgStyle === "NONE") bgStyle = "BOX";

  const effect = (keys, flatColorKeys, blurKeys, withOffset, defaults) => {
    const el = get(src, ...keys);
    const flat = get(src, ...flatColorKeys);
    const flatBlur = get(src, keys[0] + "Blur");
    const flatOpacity = get(src, keys[0] + "Opacity");
    if (el == null && flat == null && flatBlur == null && flatOpacity == null) {
      return undefined;
    }
    if (el === false || (typeof el === "string" && el.toLowerCase() === "false")) return undefined;
    const obj = isObj(el) ? el : {};
    if (get(obj, "enabled", "on") != null && !bool(get(obj, "enabled", "on"), true)) return undefined;
    const out = {
      color: color(get(obj, "color", "colour") ?? normalizeColor(el) ?? flat, defaults.color),
      blur: num(get(obj, ...blurKeys) ?? flatBlur, 0, defaults.maxBlur, defaults.blur),
      opacity: opacity(get(obj, "opacity", "alpha", "strength") ?? flatOpacity,
        defaults.opacity),
    };
    if (withOffset) {
      out.dx = num(get(obj, "dx", "offsetX", "x"), -60, 60, 2);
      out.dy = num(get(obj, "dy", "offsetY", "y"), -60, 60, 3);
    }
    return out;
  };

  const animEl = get(src, "anim", "animation");
  const an = isObj(animEl) ? animEl : {};
  // A side may be a name or its own object ({type, durationMs, delay, ...}).
  const sideObj = (holder, ...keys) => {
    const v = get(holder, ...keys);
    return isObj(v) ? v : null;
  };
  const inSettings = sideObj(an, "in", "entrance", "enter", "inType", "inAnimation")
    ?? sideObj(src, "inAnimation", "entrance", "entranceAnimation")
    ?? sideObj(an, "inSettings", "entranceSettings");
  const outSettings = sideObj(an, "out", "exit", "leave", "outType", "outAnimation")
    ?? sideObj(src, "outAnimation", "exit", "exitAnimation")
    ?? sideObj(an, "outSettings", "exitSettings");
  const sideName = (side) => side ? get(side, "type", "name", "animation") : undefined;
  const anim = {
    in: animationOf(sideName(inSettings)
      ?? get(an, "in", "entrance", "enter", "inType", "inAnimation", "type")
      ?? (typeof animEl === "string" ? animEl : undefined)
      ?? get(src, "inAnimation", "entrance", "entranceAnimation")),
    out: animationOf(sideName(outSettings)
      ?? get(an, "out", "exit", "leave", "outType", "outAnimation")
      ?? get(src, "outAnimation", "exit", "exitAnimation")),
    durationMs: durationMs(inSettings, "duration") ?? durationMs(an, "duration")
      ?? durationMs(src, "animationDuration", "animDuration") ?? 500,
  };
  const dIn = delayMs(inSettings) ?? delayMs(an);
  if (dIn !== undefined) anim.delayMs = dIn;
  const iIn = intensity(inSettings) ?? intensity(an);
  if (iIn !== undefined) anim.intensity = iIn;
  const eIn = get(inSettings ?? {}, "easing", "ease", "curve")
    ?? get(an, "easing", "ease", "curve");
  if (eIn != null) anim.easing = easingOf(eIn);
  const outDur = durationMs(outSettings, "duration")
    ?? (hasNum(get(an, "outDurationMs")) ? Math.round(num(get(an, "outDurationMs"), 50, 10000, 500)) : undefined);
  if (outDur !== undefined) anim.outDurationMs = outDur;
  const outDelay = delayMs(outSettings)
    ?? (hasNum(get(an, "outDelayMs")) ? Math.round(num(get(an, "outDelayMs"), 0, 5000, 0)) : undefined);
  if (outDelay !== undefined) anim.outDelayMs = outDelay;
  const outInt = intensity(outSettings)
    ?? (hasNum(get(an, "outIntensity"))
      ? (() => { const n = Number(get(an, "outIntensity"));
          return Math.min(2, Math.max(0, n > 2 && n <= 200 ? n / 100 : n)); })()
      : undefined);
  if (outInt !== undefined) anim.outIntensity = outInt;
  const outEasing = get(outSettings ?? {}, "easing", "ease") ?? get(an, "outEasing");
  if (outEasing != null) anim.outEasing = easingOf(outEasing);

  const style = {
    font: fontKeyOf(fontRaw) ?? (typeof fontRaw === "string" && fontRaw.trim() ? fontRaw.trim() : "jakarta"),
    color: color(get(src, "color", "colour", "textColor", "textColour", "foregroundColor", "fontColor", "fillColor"), "#FFFFFF"),
    bold, italic,
    underline: bool(get(src, "underline", "isUnderline", "underlined")),
    size: num(get(src, "size", "fontSize", "textSize"), 8, 96, 26),
    align,
    opacity: opacity(get(src, "opacity", "alpha", "textOpacity"), 1),
    letterSpacing: num(get(src, "letterSpacing", "tracking", "charSpacing"), -10, 40, 0),
    lineHeight: num(get(src, "lineHeight", "leading"), 0, 140, 0),
    bg: {
      style: bgStyle,
      color: bgColor,
      opacity: opacity(get(bg, "opacity", "alpha") ?? get(src, "bgOpacity"), 1),
      padding: num(get(bg, "padding", "size", "inset") ?? get(src, "bgPadding"), 0, 60, 0),
      corner: num(get(bg, "corner", "cornerRadius", "radius") ?? get(src, "bgCorner"), 0, 80, 8),
      ...((gMid || gEnd)
        ? { gradientMid: gMid ?? bgColor, gradientEnd: gEnd ?? gMid ?? bgColor }
        : {}),
    },
    anim,
    sample: text(get(src, "sample", "sampleText", "previewText", "text") ?? outerSample, 200),
  };
  const shadow = effect(["shadow"], ["shadowColor"], ["blur", "blurRadius", "radius"], true,
    { color: "#000000", blur: 6, opacity: 0.7, maxBlur: 60 });
  if (shadow) style.shadow = shadow;
  const glow = effect(["glow"], ["glowColor"], ["blur", "blurRadius", "radius", "size"], false,
    { color: "#1BE3DA", blur: 12, opacity: 0.9, maxBlur: 80 });
  if (glow) style.glow = glow;

  const borderEl = get(src, "border", "stroke", "outline");
  const borderFlat = get(src, "borderColor", "strokeColor", "outlineColor");
  if ((borderEl != null || borderFlat != null) && borderEl !== false &&
      !(typeof borderEl === "string" && borderEl.toUpperCase() === "OUTLINE" && borderFlat == null)) {
    const bo = isObj(borderEl) ? borderEl : {};
    if (!(get(bo, "enabled", "on") != null && !bool(get(bo, "enabled", "on"), true))) {
      style.border = {
        color: color(get(bo, "color", "colour") ?? normalizeColor(borderEl) ?? borderFlat, "#000000"),
        width: num(get(bo, "width", "size", "thickness") ?? get(src, "borderWidth", "strokeWidth"), 0, 30, 2),
        opacity: opacity(get(bo, "opacity", "alpha"), 1),
      };
    }
  }

  const layoutObj = isObj(get(src, "layout", "position")) ? get(src, "layout", "position") : src;
  const layout = {};
  if (hasNum(get(layoutObj, "offsetX", "positionX"))) layout.offsetX = num(get(layoutObj, "offsetX", "positionX"), -1, 1, 0);
  if (hasNum(get(layoutObj, "offsetY", "positionY"))) layout.offsetY = num(get(layoutObj, "offsetY", "positionY"), -1, 1, 0.2);
  if (hasNum(get(layoutObj, "scale"))) layout.scale = num(get(layoutObj, "scale"), 0.1, 10, 1);
  if (hasNum(get(layoutObj, "rotation", "rotationDegrees", "angle"))) {
    const r = num(get(layoutObj, "rotation", "rotationDegrees", "angle"), -3600, 3600, 0);
    layout.rotation = ((r + 180) % 360 + 360) % 360 - 180;
  }
  const boxWidth = get(layoutObj, "boxWidth", "boxWidthDp", "width");
  if (hasNum(boxWidth) && (isObj(get(src, "layout", "position")) || src.boxWidth != null)) {
    layout.boxWidth = num(boxWidth, 0, 2000, 0);
  }
  if (Object.keys(layout).length) style.layout = layout;
  if (bool(get(src, "fontFile"))) style.fontFile = true;

  if (JSON.stringify(style).length > MAX_STYLE_BYTES) return { error: "style is too large" };
  return { style };
}
