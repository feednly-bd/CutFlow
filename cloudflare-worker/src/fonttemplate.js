// Font templates: animated text designs (news titles, lower thirds, headlines ...) that the app applies to a text layer.
// A template is DATA only (font, colours, background, shadow, entrance / exit animation); the app maps it onto the
// text options it already has, so the preview and the exported video look identical and no code is ever downloaded.
// The admin can upload as many as wanted: they appear in the app after the built-in ones, with no app update.
//
//   {
//     "font": "bebas",                       // jakarta | space | bebas | playfair | pacifico | mono
//     "color": "#FFFFFF", "bold": true, "italic": false, "underline": false,
//     "size": 30,                            // 14-60
//     "align": "center",                     // left | center | right | justify
//     "bg": { "style": "BOX", "color": "#D50000", "opacity": 1, "padding": 10, "corner": 4 },   // style: NONE BOX SQUARE PILL HIGHLIGHT OUTLINE
//     "shadow": { "color": "#000000", "blur": 6, "opacity": 0.7, "dx": 2, "dy": 3 },           // or omit / null
//     "anim": { "in": "SLIDE_LEFT", "out": "FADE", "durationMs": 600 },                         // NONE FADE SLIDE_UP SLIDE_DOWN SLIDE_LEFT SLIDE_RIGHT ZOOM_IN ZOOM_OUT SPIN BOUNCE
//     "sample": "BREAKING NEWS"              // the words shown on the template's tile
//   }

export const FONTS = new Set(["jakarta", "space", "bebas", "playfair", "pacifico", "mono"]);
export const ALIGNS = new Set(["left", "center", "right", "justify"]);
export const BG_STYLES = new Set(["NONE", "BOX", "SQUARE", "PILL", "HIGHLIGHT", "OUTLINE"]);
export const ANIMS = new Set(["NONE", "FADE", "SLIDE_UP", "SLIDE_DOWN", "SLIDE_LEFT", "SLIDE_RIGHT", "ZOOM_IN", "ZOOM_OUT", "SPIN", "BOUNCE"]);

const MAX_STYLE_BYTES = 2000;
const num = (v, lo, hi, d) => { const n = Number(v); return Number.isFinite(n) ? Math.min(hi, Math.max(lo, n)) : d; };
const color = (v, d) => (typeof v === "string" && /^#[0-9a-fA-F]{6}$/.test(v) ? v.toUpperCase() : d);
const bool = (v) => v === true;
const pick = (v, set, d) => (typeof v === "string" && set.has(v) ? v : d);
const text = (s, max) => String(s ?? "").replace(/[\u0000-\u001f]/g, " ").trim().slice(0, max);

/** Checks an admin-supplied template (object or JSON text) and returns { style: <clean object> } or { error }. */
export function validateFontStyle(input) {
  let s = input;
  if (typeof s === "string") {
    if (s.length > 20000) return { error: "style is too large" };
    try { s = JSON.parse(s); } catch { return { error: "style must be valid JSON" }; }
  }
  if (!s || typeof s !== "object" || Array.isArray(s)) return { error: "style must be a JSON object" };
  if (s.font !== undefined && !FONTS.has(s.font)) return { error: "font must be one of: " + [...FONTS].join(", ") };
  if (s.align !== undefined && !ALIGNS.has(s.align)) return { error: "align must be one of: " + [...ALIGNS].join(", ") };
  const bg = s.bg && typeof s.bg === "object" ? s.bg : {};
  if (bg.style !== undefined && !BG_STYLES.has(bg.style)) return { error: "bg.style must be one of: " + [...BG_STYLES].join(", ") };
  const an = s.anim && typeof s.anim === "object" ? s.anim : {};
  for (const k of ["in", "out"]) {
    if (an[k] !== undefined && !ANIMS.has(an[k])) return { error: `anim.${k} must be one of: ` + [...ANIMS].join(", ") };
  }
  const style = {
    font: pick(s.font, FONTS, "jakarta"),
    color: color(s.color, "#FFFFFF"),
    bold: bool(s.bold), italic: bool(s.italic), underline: bool(s.underline),
    size: Math.round(num(s.size, 14, 60, 26)),
    align: pick(s.align, ALIGNS, "left"),
    bg: {
      style: pick(bg.style, BG_STYLES, "NONE"),
      color: color(bg.color, "#000000"),
      opacity: num(bg.opacity, 0, 1, 1),
      padding: Math.round(num(bg.padding, 0, 30, 0)),
      corner: Math.round(num(bg.corner, 0, 40, 8)),
    },
    anim: {
      in: pick(an.in, ANIMS, "NONE"),
      out: pick(an.out, ANIMS, "NONE"),
      durationMs: Math.round(num(an.durationMs, 100, 2000, 500)),
    },
    sample: text(s.sample, 30),
  };
  if (s.shadow && typeof s.shadow === "object") {
    style.shadow = {
      color: color(s.shadow.color, "#000000"),
      blur: num(s.shadow.blur, 0, 20, 6),
      opacity: num(s.shadow.opacity, 0, 1, 0.7),
      dx: num(s.shadow.dx, -20, 20, 2),
      dy: num(s.shadow.dy, -20, 20, 3),
    };
  }
  if (JSON.stringify(style).length > MAX_STYLE_BYTES) return { error: "style is too large" };
  return { style };
}
