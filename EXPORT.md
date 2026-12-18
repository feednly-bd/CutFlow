# Export MP4

Export is one action (**Export MP4**) and has nothing to do with templates: any project, with any tools, effects,
overlays or text, exports the same way.

`VideoExportEngine` renders the picture with Media3 Transformer, then `AudioMixExporter` mixes all sound and joins it.

## Never stop on a device-specific failure
Some phones refuse a particular codec / muxer configuration ("Muxer error" = `ERROR_CODE_MUXING_FAILED/TIMEOUT`).
Instead of showing the error, the engine retries by itself with safer settings. The edit is never changed, only how it
is encoded:

| Attempt | What changes |
|---|---|
| 1 | normal path |
| 2 | no frame-rate dropping on video clips (images keep it) |
| 3 | explicit encoder settings (VBR, bitrate from size), at most 30 fps |
| 4 | explicit encoder settings (CBR), at most 30 fps, about 720p (a short notice is shown) |

* Wait between two frames before Transformer gives up: 120 s (default 10 s turns a slow frame into "Muxer error").
* Sound: the mix is tried twice; if it still fails the finished picture is delivered without the extra sound track,
  with a short notice, instead of an error.
* Only when all attempts fail is a message shown, with the error code (`Log` tag `CutFlowExport` has every attempt).

## Matching the preview
* `ClipComposeEffect` places every main clip (fit/fill, position, zoom, turn, flip, opacity, mask, animation,
  transition, background).
* `ExportTimeline` + `RetimeEffect` apply clip speed; per-clip effects use `ExportTimeline.clipClock`.
* Overlays / text / stickers / effects that end after the main video are exported over an empty black canvas (no main picture, no background). Music does not extend it.
