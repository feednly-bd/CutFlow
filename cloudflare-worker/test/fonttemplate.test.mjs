import { test } from "node:test";
import assert from "node:assert/strict";
import { validateFontStyle } from "../src/fonttemplate.js";
import { validateItem } from "../src/catalog.js";

test("a complete template is cleaned and kept", () => {
  const r = validateFontStyle({
    font: "bebas", color: "#ffffff", bold: true, size: 30, align: "center",
    bg: { style: "BOX", color: "#d50000", opacity: 1, padding: 10, corner: 4 },
    shadow: { color: "#000000", blur: 6, opacity: 0.7, dx: 2, dy: 3 },
    anim: { in: "SLIDE_LEFT", out: "FADE", durationMs: 600 }, sample: "BREAKING NEWS",
  });
  assert.ok(!r.error);
  assert.equal(r.style.font, "bebas");
  assert.equal(r.style.color, "#FFFFFF");
  assert.equal(r.style.bg.color, "#D50000");
  assert.equal(r.style.anim.in, "SLIDE_LEFT");
  assert.equal(r.style.shadow.blur, 6);
});

test("missing fields get plain defaults and numbers are clamped to the app ranges", () => {
  const r = validateFontStyle({ size: 500, bg: { padding: 999 }, anim: { durationMs: 1 } });
  assert.equal(r.style.font, "jakarta");
  assert.equal(r.style.size, 96);
  assert.equal(r.style.bg.padding, 60);
  assert.equal(r.style.anim.durationMs, 50);
  assert.equal(r.style.shadow, undefined);
});

test("unknown values never break the template; the rest of the design survives", () => {
  // An unknown font name is kept (the app falls back to the layer's font);
  // an unknown animation/background becomes NONE instead of losing the
  // whole template. A file with no design fields at all is still refused.
  assert.equal(validateFontStyle({ font: "comic" }).style.font, "comic");
  assert.equal(validateFontStyle({ anim: { in: "EXPLODE" } }).style.anim.in, "NONE");
  assert.equal(validateFontStyle({ bg: { style: "STAR" } }).style.bg.style, "NONE");
  assert.equal(validateFontStyle({ align: "diagonal" }).style.align, "left");
  assert.ok(validateFontStyle("not json").error);
  assert.ok(validateFontStyle([1]).error);
  assert.ok(validateFontStyle({ shader: "void main(){}" }).error);
});

test("wrapper with sample, nested animation sides, percent colours, two-stop gradient", () => {
  const r = validateFontStyle({
    title: "Wrapped", sample: "HELLO",
    style: {
      fontFamily: "Bebas Neue", textColor: "rgb(100%,0%,0%)",
      background: { gradientColors: ["#000000", "#FFFFFF"] },
      animation: {
        in: { type: "slide_from_left", durationMs: 15, delay: 0.2, intensity: 150, easing: "ease-out" },
        out: { type: "fade_out", duration: 0.3 },
      },
    },
  });
  assert.ok(!r.error, r.error);
  assert.equal(r.style.sample, "HELLO");
  assert.equal(r.style.font, "bebas");
  assert.equal(r.style.color, "#FF0000");
  assert.equal(r.style.bg.style, "BOX");
  assert.equal(r.style.bg.color, "#000000");
  assert.equal(r.style.bg.gradientMid, "#808080");
  assert.equal(r.style.bg.gradientEnd, "#FFFFFF");
  assert.equal(r.style.anim.in, "SLIDE_RIGHT");
  assert.equal(r.style.anim.durationMs, 50); // explicit ms, clamped, never scaled
  assert.equal(r.style.anim.delayMs, 200);
  assert.equal(r.style.anim.intensity, 1.5);
  assert.equal(r.style.anim.easing, "EASE_OUT");
  assert.equal(r.style.anim.out, "FADE");
  assert.equal(r.style.anim.outDurationMs, 300);
  assert.equal(
    validateFontStyle({ color: "rgba(255,0,0,50%)" }).style.color, "#80FF0000");
});

test("JSON text is accepted, and a font template becomes a catalog row with its style", () => {
  const v = validateItem({ id: "ft-news-red", kind: "fonttemplate", title: "News Red", category: "News",
    style: JSON.stringify({ font: "bebas", bg: { style: "BOX", color: "#D50000" }, anim: { in: "SLIDE_LEFT" } }) });
  assert.ok(!v.error, v.error);
  assert.equal(v.row.kind, "fonttemplate");
  assert.equal(v.row.asset_type, "definition");
  assert.equal(JSON.parse(v.row.style).bg.color, "#D50000");
});

test("a font template without a valid style is refused", () => {
  assert.ok(validateItem({ id: "ft-x1", kind: "fonttemplate", title: "X" }).error);
});
