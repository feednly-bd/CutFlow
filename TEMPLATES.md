# Templates (v5) — how the flow works

## User flow (matches the reference screenshots)
1. **Template page** – the creator's exported video (same shape/size as the file saved to the gallery), creator name,
   length (mm:ss), number of clip slots, wide **Use template** button.
2. **Clip picker** – gallery grid (All / Videos / Photos). Bottom strip = one box per template slot with its exact length
   (5.2s, 1.3s …). Every tap fills the next empty slot; the same clip can be used again (x1, x3 …); the minus button
   empties a slot; **Next** unlocks when all slots are filled. If gallery access is refused the system photo picker is used.
3. **Template editor** – preview, one thumbnail per slot (with length), **Replace / Trim / Adjust / Volume** for the selected
   slot, **Export**. Timing, effects, text, music and overlay positions stay exactly as the creator made them.

## Export and publish (there is no separate "Render" step)
After editing there is exactly one action: **Export MP4**. When it finishes the sheet shows Play MP4 / Share /
**Publish as Template**. Render and export are one thing; nothing is rendered separately.

1. **Tap "Publish as Template"** → immediately, in the background, the app builds the **template file** from the project
   exactly as it was exported (`TemplateFile.kt`, saved in the app's private folder, never shown to the user).
2. The dialog shows the **exported MP4** (the only thing the user sees), a title and a description.
3. **Tap Publish** → the template file and the MP4 are uploaded together (create draft → file → MP4 → cover → publish).
   The server publishes only when it has both.

### The template file (.cftpl)
Not a ZIP and never any media itself: no video, photo or audio (stored files are uploaded next to it, see below). It holds only code/data: a small binary container
(`CFTPL` magic, version, length, SHA-256, then gzip-compressed JSON). The JSON is the whole edit: how many clips,
which effects and how they are customised, every clip / overlay / text / sticker / effect layer / animation with its
position, timing and settings, plus the length of every clip slot. All file references inside are empty.
Layout: see `cloudflare-worker/src/tplfile.js` and `app/.../templates/TemplateFile.kt` (same format on both sides).

The server opens the file on upload, refuses anything that is not a valid template file or carries a media reference,
and derives `info_json` itself (counts, effects, every element: see `src/editinfo.js`), so the numbers in the feed
("1 overlay · 2 texts · 3 effects · 4 animations") can't be faked. Stored: the file in R2 (`template.cftpl`), the MP4
and cover in R2, `info_json` and metadata in D1.

**The MP4 must be the app's own complete export:** MP4 container (app and server both check), and its length must fit
the project, so cut-off or broken files are rejected.


## Media slots: Enabled / Disabled (v7)
When "Publish as Template" is tapped, the publish dialog shows **Add Media Slots**: one box per clip of the project
(main clips first, then overlays), laid out like the slot strip a user sees when picking clips. Every box starts
**selected = Enabled**.

* **Automatic:** the system decides which clips a user may replace. Every overlay that uses a **Blend** effect is
  **Disabled** by itself (`TemplateRecipe.autoEnabled`). Everything else is Enabled.
* **Manual:** the creator can tap any box to flip it (cyan check = Enabled, dimmed + lock = Disabled), or use **Auto**
  (back to the system's choice) / **Select all**. At least one clip has to stay Enabled.
* **Users:** the clip picker, the "Use template" count and the template editor only deal with Enabled clips. A Disabled
  clip can't be replaced, trimmed, adjusted or muted (guarded in the UI and in `EditorViewModel`).

### What is stored where
* Enabled clips: never stored (users bring their own).
* **Disabled clips and every other file the template needs** are stored in R2 next to the template file as
  `asset_N` (`PUT /templates/:id/asset/N`, `GET /media/templates/:id/asset/N`): the exact file of each Disabled clip or
  overlay, **sticker pictures** and **picture backgrounds** (these used to be dropped). The template file only holds
  the reference `tplasset:N`; the clip's `templateLocked` flag and the slot's `locked` flag mark it as Disabled.
* The same file used twice is stored once. Limits: 25 MB per file, 150 MB per template, 48 files.
* The server checks on upload that the slot list and the recipe agree on Disabled clips, that at least one clip is
  Enabled, that only referenced files are uploaded, and **refuses to publish** while a referenced file is missing, so a
  template can never go live without a clip it needs.
* `slot_count` in D1 = Enabled clips (what a user has to supply); `slots_json` lists every slot incl. `locked`.
* Use template: the Disabled clips, sticker pictures and backgrounds are downloaded into the new project's own folder,
  everything else is rebuilt as before. Old templates have no Disabled clips and behave exactly as before.
* No database migration is needed (no new columns); just `wrangler deploy`.

## Use template
* The template file is requested **only when the user taps "Use template"** (`GET /templates/:id/file`). The feed and
  the single-template endpoint never carry edit data.
* The file is opened, then the clip picker shows every slot; the user's clips are placed into the same slots and the
  whole structure (clip order and lengths, overlay positions, text, stickers, effects incl. effects aimed at a specific
  overlay, animations, transitions, keyframes) is rebuilt exactly as the creator made it. Then Export MP4.
* Templates published by older app versions have no file; the server builds one from their stored data on the fly.

**Music / backgrounds:** no music file is stored; the music of a template is the sound of its MP4 (see below). Picture
backgrounds become a blurred background.

## Template music (plays automatically)
When the user taps **Next** in the clip picker, the app downloads the template's MP4, copies its sound track out of it
(no re-encoding, `TemplateMusic.kt`) into the project folder and adds it as the audio layer **"Original music"**,
starting at 0:00. It plays with the preview and is mixed into the export, so everything the creator timed to the music
lines up with the user's clips. Because the creator's own clip sounds are already part of that track, the user's clips
start muted (the Volume tool brings any of them back). A template video without any sound gets no music layer.

In the template editor the **Music** tool lets the user:
* change the music volume (0 = off),
* **Use my own music**: pick any audio file; it replaces the original music, starts at 0:00 and is cut to the video length,
* **Original music**: bring the template's music back.

## Slot rules
* A slot keeps its length on the timeline. Longer video → first part is used (Trim moves the window);
  shorter video → slowed down to fill the slot (not below 0.25x); photo → lasts as long as the slot.
* Replace keeps the slot length too.

## Server update (run once)
```
cd cloudflare-worker
wrangler d1 execute MEDIA_STORAGE --remote --file=./migration_templates_v2.sql   # only if not done before
wrangler d1 execute MEDIA_STORAGE --remote --file=./migration_templates_v3.sql   # adds info_json
wrangler deploy
```
New installs get the columns from `schema.sql`. Templates published before this update keep working but have no
audio / slot list (the app falls back to the recipe for slot lengths).

## v6 fixes
* (Superseded) Picture backgrounds used to be embedded in the recipe. Now no picture is stored: a picture background
  becomes a blurred background; blur / colour / gradient settings are kept. Old templates still restore their picture.
* Overlays remember their main clip + offset (`anchorClipIndex`, `anchorOffsetMs`) and are re-anchored when the
  clips are filled or replaced, so an overlay at the cut between two clips stays at that cut.
* KNOWN GAP: `VideoExportEngine` never draws Blur / Colour / Gradient / Image backgrounds (only the preview does), so the
  exported MP4 shows black bars where the editor preview shows a background. Needs a separate export change.

## Effects update (GPU look effects)
Effects added: 8 from the reference video + 18 CapCut-style ones (see VideoEffectPreset). Original 8:
Into Stardust, Strange World, Cyber Tracking. One shader (`model/EffectShader.kt`) drives both the live preview
(AGSL, Android 13+, `ui/editor/EffectPreviewShader.kt`) and the exporter (`media/EffectGlEffect.kt`), fed only by
clip-local time + Power, so preview = exported file. Android 12 and older fall back to a simple tint in the preview
but still export the full effect. Not yet applied to overlay (PIP) layers.
