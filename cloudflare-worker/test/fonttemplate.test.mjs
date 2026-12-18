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

test("missing fields get plain defaults and numbers are clamped", () => {
  const r = validateFontStyle({ size: 500, bg: { padding: 999 }, anim: { durationMs: 1 } });
  assert.equal(r.style.font, "jakarta");
  assert.equal(r.style.size, 60);
  assert.equal(r.style.bg.padding, 30);
  assert.equal(r.style.anim.durationMs, 100);
  assert.equal(r.style.shadow, undefined);
});

test("unknown fonts, animations and backgrounds are refused (never silently replaced)", () => {
  assert.match(validateFontStyle({ font: "comic" }).error, /font/);
  assert.match(validateFontStyle({ anim: { in: "EXPLODE" } }).error, /anim\.in/);
  assert.match(validateFontStyle({ bg: { style: "STAR" } }).error, /bg\.style/);
  assert.match(validateFontStyle({ align: "diagonal" }).error, /align/);
  assert.ok(validateFontStyle("not json").error);
  assert.ok(validateFontStyle([1]).error);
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
