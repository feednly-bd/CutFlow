import { test } from "node:test";
import assert from "node:assert/strict";
import { buildEditInfo, validateRecipe } from "../src/editinfo.js";
import { isMp4Header, publicItem, cleanComment } from "../src/templates.js";

const anim = (inType = "NONE", outType = "NONE") => ({ inType, outType, durationMs: 500 });
const recipe = () => ({
  clips: [
    { uri: "", type: "VIDEO", speed: 1, effect: "GLITCH", effectIntensity: 0.5, animation: anim("FADE", "ZOOM_OUT"),
      transition: { type: "SLIDE_LEFT", durationMs: 600 }, keyframes: [] },
    { uri: "", type: "IMAGE", speed: 1, effect: "NONE", animation: anim(), transition: { type: "FADE", durationMs: 600 }, keyframes: [{}, {}] },
  ],
  pipLayers: [
    { id: "p1", uri: "", isVideo: true, startTimeMs: 1500, offsetX: 0.2, offsetY: -0.1, scale: 0.5, effect: "GLITCH", animation: anim("BOUNCE") },
    { id: "p2", uri: "", isVideo: false, startTimeMs: 0, animation: anim() },
  ],
  textLayers: [{ text: "Hello", startTimeMs: 500, durationMs: 2000, animation: anim("FADE") }],
  stickerLayers: [{ glyph: "🔥", label: "fire", startTimeMs: 0, durationMs: 1000, animation: anim() }],
  audioLayers: [{ uri: "", title: "Song", startTimeMs: 0, trimStartMs: 0, trimEndMs: 8000, speed: 2, volume: 0.8 }],
  effectLayers: [
    { effect: "VHS", startMs: 1000, endMs: 3000, pipId: null },
    { effect: "GLITCH", startMs: 0, endMs: 500, objects: ["main", "p1"] },
  ],
  details: [{}],
});
const slots = [{ ms: 3000 }, { ms: 2000 }, { ms: 1500 }, { ms: 800 }];

test("counts clips, overlays, animations, effects and transitions", () => {
  const { counts, effects } = buildEditInfo(recipe(), slots);
  assert.equal(counts.clips, 2);
  assert.equal(counts.overlays, 2);
  assert.equal(counts.texts, 1);
  assert.equal(counts.stickers, 1);
  assert.equal(counts.audioTracks, 1);
  assert.equal(counts.animations, 4);      // clip: in+out, overlay: in, text: in
  assert.equal(counts.transitions, 1);     // the last clip's transition leads nowhere
  assert.equal(counts.keyframes, 2);
  assert.equal(counts.effects, 4);         // clip GLITCH, overlay GLITCH, lane VHS, lane GLITCH
  assert.equal(counts.effectLayers, 2);
  assert.deepEqual(effects, [{ name: "GLITCH", count: 3 }, { name: "VHS", count: 1 }]);
});

test("every element records where and how it was added", () => {
  const { elements } = buildEditInfo(recipe(), slots);
  const clip2 = elements.find((e) => e.kind === "clip" && e.index === 1);
  assert.equal(clip2.startMs, 3000);       // after the first 3 s clip
  assert.equal(clip2.durationMs, 2000);
  const ov = elements.find((e) => e.kind === "overlay" && e.index === 0);
  assert.equal(ov.startMs, 1500);
  assert.equal(ov.durationMs, 1500);
  assert.equal(ov.offsetX, 0.2);
  assert.deepEqual(ov.animation, { in: "BOUNCE", out: null, durationMs: 500 });
  assert.equal(elements.find((e) => e.kind === "text").text, "Hello");
  const fx = elements.filter((e) => e.kind === "effect");
  assert.deepEqual(fx[0].targets, ["main"]);
  assert.deepEqual(fx[1].targets, ["main", "overlay:0"]);
  const au = elements.find((e) => e.kind === "audio");
  assert.equal(au.durationMs, 4000);
  assert.equal(au.fileStored, false);
});

test("a recipe may only describe media, never contain it", () => {
  assert.equal(validateRecipe(recipe()), null);
  const withClipFile = recipe(); withClipFile.clips[0].uri = "content://media/1";
  assert.match(validateRecipe(withClipFile), /media files/);
  const withOverlayFile = recipe(); withOverlayFile.pipLayers[0].uri = "file:///x.mp4";
  assert.match(validateRecipe(withOverlayFile), /media files/);
  const withAudio = recipe(); withAudio.audioLayers[0].uri = "tplaudio:0";
  assert.match(validateRecipe(withAudio), /audio/);
  const withPicture = recipe(); withPicture.globalBackground = { mode: "IMAGE", imageUri: "data:image/jpeg;base64,AAAA" };
  assert.match(validateRecipe(withPicture), /pictures/);
  const withThumbs = recipe(); withThumbs.clips[0].thumbnailUris = ["/x.jpg"];
  assert.match(validateRecipe(withThumbs), /media files/);
});

test("only an MP4 container is accepted as the video", () => {
  const mp4 = Uint8Array.from([0, 0, 0, 24, 0x66, 0x74, 0x79, 0x70, 0x69, 0x73, 0x6f, 0x6d]);
  assert.equal(isMp4Header(mp4), true);
  assert.equal(isMp4Header(Uint8Array.from([1, 2, 3])), false);
  assert.equal(isMp4Header(new TextEncoder().encode("<html>not a video</html>")), false);
});

test("stored files: only tplasset references are allowed in a recipe", async () => {
  const { collectAssetRefs, assetIndexOf } = await import("../src/editinfo.js");
  const r = recipe();
  r.pipLayers[0].uri = "tplasset:2"; r.pipLayers[0].templateLocked = true;
  r.stickerLayers = [{ glyph: "x", imagePath: "tplasset:0" }];
  r.globalBackground = { mode: "IMAGE", imageUri: "tplasset:1" };
  r.clips[0].background = { mode: "IMAGE", imageUri: "tplasset:1" };
  assert.equal(validateRecipe(r), null);
  assert.deepEqual(collectAssetRefs(r), [0, 1, 2]);
  assert.equal(assetIndexOf("tplasset:7"), 7);
  assert.equal(assetIndexOf("content://x"), null);

  const badSticker = recipe(); badSticker.stickerLayers = [{ glyph: "x", imagePath: "/data/user/0/app/files/s.png" }];
  assert.match(validateRecipe(badSticker), /pictures/);
  const lockedNoRef = recipe(); lockedNoRef.clips[0].templateLocked = true;
  assert.match(validateRecipe(lockedNoRef), /media files/);
  const refOnEnabled = recipe(); refOnEnabled.clips[0].uri = "tplasset:0";
  assert.match(validateRecipe(refOnEnabled), /media files/);
  const tooMany = recipe(); tooMany.pipLayers[0].uri = "tplasset:99"; tooMany.pipLayers[0].templateLocked = true;
  assert.match(validateRecipe(tooMany), /Too many/);
});

test("feed item carries social counts and viewer flags, defaulting to zero", () => {
  const row = {
    id: "t1", title: "Beat", description: "cap", author_id: "u1", author_name: "Faisal Ahmed",
    author_picture: null, aspect_label: "9:16", duration_ms: 5000, slot_count: 3,
    uses_count: 42, has_thumb: 1, video_w: 720, video_h: 1280, info_json: "{}",
    likes_count: 18400, comments_count: 175, saves_count: 1141, shares_count: 336,
    author_verified: 1,
  };
  const item = publicItem(row, "https://x.example", "u2", { liked: true, following: true });
  assert.equal(item.likes, 18400);
  assert.equal(item.comments, 175);
  assert.equal(item.saves, 1141);
  assert.equal(item.shares, 336);
  assert.equal(item.authorId, "u1");
  assert.equal(item.authorVerified, true);
  assert.equal(item.likedByMe, true);
  assert.equal(item.savedByMe, false);
  assert.equal(item.followingAuthor, true);
  assert.equal(item.mine, false);

  // old rows without the social columns still produce a valid item
  const old = publicItem({ ...row, likes_count: undefined, author_verified: undefined },
    "https://x.example", null);
  assert.equal(old.likes, 0);
  assert.equal(old.authorVerified, false);
  assert.equal(old.likedByMe, false);
});

test("comment bodies are cleaned and bounded", () => {
  assert.equal(cleanComment("  hello\nworld  "), "hello world");
  assert.equal(cleanComment("   "), "");
  assert.equal(cleanComment(null), "");
  assert.equal(cleanComment("x".repeat(400)).length, 300);
});
