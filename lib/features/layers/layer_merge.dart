import 'dart:io';
import 'dart:math' as math;
import 'dart:ui' as ui;
import '../../core/interfaces/editor_host.dart';
import '../../core/models/editor_element_model.dart';
import '../../core/services/image_service.dart';
import '../../core/services/render_service.dart';
import '../../core/utils/raster_cache.dart';
import '../../core/utils/id_generator.dart';
import '../editor/editor_controller.dart';
import 'layer_geometry.dart';

/// Merges the selected layers into picture layers.
///
/// ALL selected layers are baked into one picture, Blend modes and opacity
/// included: the layers are painted with the canvas's own drawing code, bottom
/// to top, into a transparent PNG (written to the project's assets, originals
/// are never touched). Each layer's Blend mode / opacity acts on the merged
/// layers below it exactly as on the canvas; the new picture layer is Normal.
/// It takes the place of the lowest selected layer.
///
/// Only what is VISIBLE inside the canvas is merged: anything past the canvas
/// edge is cut off, and the empty margin around the content is trimmed.
/// One Undo step brings the original layers back; Redo merges again.
///
/// Returns the last new layer, or null when nothing could be merged (the
/// project is then unchanged).
Future<EditorElement?> mergeLayers(EditorController c, Iterable<String> idList) async {
  final ids = idList.toSet();
  if (mergeBlockReason(c.project.elements, ids) != null) return null;

  final runs = mergeRuns(c.project.elements, ids);
  if (runs.isEmpty) return null;

  final baked = <EditorElement>[];
  for (final run in runs) {
    final m = await _bakeRun(c, run);
    if (m == null) return null;
    baked.add(m);
  }

  // The project may have changed while the pictures were being made.
  if (mergeBlockReason(c.project.elements, ids) != null) return null;

  final all = c.project.elements;
  final runOf = <String, int>{};
  for (var r = 0; r < runs.length; r++) {
    for (final e in runs[r]) {
      runOf[e.id] = r;
    }
  }
  // Rebuild the stack: each run is replaced by its picture at the position of
  // the run's lowest layer, so nothing else moves or changes order.
  final out = <EditorElement>[];
  final placed = <int>{};
  for (final e in all) {
    final r = runOf[e.id];
    if (r == null) {
      out.add(e);
    } else if (placed.add(r)) {
      out.add(baked[r]);
    }
  }

  c.checkpoint();
  all
    ..clear()
    ..addAll(out);
  c.selectedId = baked.last.id;
  c.changed();
  ImageStore.retainOnly(referencedImagePaths(c.project, c.assets));
  return baked.last;
}

Future<EditorElement?> _bakeRun(EditorController c, List<EditorElement> picked) =>
    bakeLayersToPicture(c, picked);

/// Paints [picked] (blend / opacity applied) into a transparent picture and returns the
/// new picture layer (not yet in the project), or null when it failed.
///
/// [clipToCanvasArea] true (Merge): only the part inside the canvas is kept.
/// false (Shapes / Arrow Apply): the whole drawing is kept, even the part past the canvas edge.
/// The pictures a layer needs (e.g. a shape's inner picture) are loaded here, so layers that are
/// not in the project yet (a setup preview) bake correctly too.
Future<EditorElement?> bakeLayersToPicture(
  EditorHost c,
  List<EditorElement> picked, {
  bool clipToCanvasArea = true,
  String name = 'Merged',
}) async {
  final union = unionPaintBounds(picked, extra: 2);
  if (union == null || !union.isFinite) return null;
  final ui.Rect? bounds =
      clipToCanvasArea ? clipToCanvas(union, c.project.cw.toDouble(), c.project.ch.toDouble()) : union;
  if (bounds == null || bounds.width < 1 || bounds.height < 1) return null;

  final ps = mergePixelScale(bounds);
  final pw = math.max(1, (bounds.width * ps).ceil());
  final ph = math.max(1, (bounds.height * ps).ceil());

  final String fileName = '${uid()}.png';
  ui.Rect? tight;
  int outW = pw, outH = ph;
  try {
    await preloadImages(c.project, c.assets);
    for (final e in picked) {
      if (e.file.isNotEmpty) await ImageStore.load('${c.assets}/${e.file}');
    }

    final rec = ui.PictureRecorder();
    final canvas = ui.Canvas(rec, ui.Rect.fromLTWH(0, 0, pw.toDouble(), ph.toDouble()));
    canvas.clipRect(ui.Rect.fromLTWH(0, 0, pw.toDouble(), ph.toDouble()));
    canvas.scale(ps);
    canvas.translate(-bounds.left, -bounds.top);
    // The merged picture is saved for good: draw it directly (no cached pictures) for full sharpness.
    final wasCached = RasterCache.enabled;
    RasterCache.enabled = false;
    try {
      for (final e in picked) {
        paintElement(canvas, e, c.assets);
      }
    } finally {
      RasterCache.enabled = wasCached;
    }
    final pic = rec.endRecording();
    final full = await pic.toImage(pw, ph);
    pic.dispose();

    // Trim the transparent margin: keep the smallest box that holds any pixel.
    final data = await full.toByteData(format: ui.ImageByteFormat.rawRgba);
    if (data == null) {
      full.dispose();
      return null;
    }
    final box = opaqueBounds(data.buffer.asUint8List(data.offsetInBytes, data.lengthInBytes), pw, ph);
    if (box == null) {
      // Nothing visible inside the canvas: nothing to merge here.
      full.dispose();
      return null;
    }
    outW = box.right - box.left;
    outH = box.bottom - box.top;
    tight = ui.Rect.fromLTWH(bounds.left + box.left / ps, bounds.top + box.top / ps, outW / ps, outH / ps);

    ui.Image img = full;
    if (box.left != 0 || box.top != 0 || outW != pw || outH != ph) {
      // Pixel-exact copy of the trimmed region (no re-drawing, no resampling).
      final rec2 = ui.PictureRecorder();
      final c2 = ui.Canvas(rec2, ui.Rect.fromLTWH(0, 0, outW.toDouble(), outH.toDouble()));
      c2.drawImageRect(
        full,
        ui.Rect.fromLTRB(box.left.toDouble(), box.top.toDouble(), box.right.toDouble(), box.bottom.toDouble()),
        ui.Rect.fromLTWH(0, 0, outW.toDouble(), outH.toDouble()),
        ui.Paint()..filterQuality = ui.FilterQuality.none,
      );
      final pic2 = rec2.endRecording();
      img = await pic2.toImage(outW, outH);
      pic2.dispose();
      full.dispose();
    }

    await Directory(c.assets).create(recursive: true);
    final path = '${c.assets}/$fileName';
    await writePngImage(img, path);
    ImageStore.put(path, img);
  } catch (_) {
    return null;
  }

  // The trimmed picture sits exactly on [tight]: every pixel stays where it was.
  final box = tight!;
  return EditorElement(
    id: uid(),
    type: ElementType.image,
    name: name,
    x: box.left + box.width / 2,
    y: box.top + box.height / 2,
    w: box.width,
    h: box.height,
    file: fileName,
    imgW: outW,
    imgH: outH,
  );
}
