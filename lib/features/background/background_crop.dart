import 'dart:math' as math;
import 'dart:ui' as ui;
import 'package:flutter/material.dart';
import '../../app/theme/app_theme.dart';
import '../../core/interfaces/editor_host.dart';
import '../../core/models/project_model.dart';
import '../../core/services/background_render.dart';
import '../../core/services/image_service.dart';
import '../../shared/color/paint_value.dart';
import '../../shared/crop/background_upload.dart' show croppedPixelSize;
import '../../shared/crop/freeform_crop_page.dart';
import 'background_controller.dart';

/// Background > Crop: opens the GLOBAL freeform crop editor (`shared/crop/`).
/// It works for EVERY background:
///
/// - photo background (any file type, PNG included): the confirmed crop is
///   stored on the project (`bgCropL/T/R/B`, flips, quarter turns) as ONE undo
///   step; the file is never re-encoded. The re-cropped photo has a new own
///   size, so the canvas follows it and the photo goes back to the centre.
/// - colour, gradient, built-in design, transparent (or a photo whose file is
///   missing): the CANVAS is cropped, see [_openCanvasCrop].
Future<void> openBackgroundCrop(BuildContext context, EditorHost host) async {
  final p = host.project;
  if (BackgroundController.cropsPhoto(p)) {
    final path = '${host.assets}/${p.bgRef}';
    final ui.Image? img = ImageStore.get(path) ?? await ImageStore.load(path);
    if (!context.mounted) return;
    if (img != null) {
      await _openPhotoCrop(context, host, img);
      return;
    }
    // The picture file cannot be loaded: the canvas shows the fallback colour,
    // so the canvas crop below still works.
  }
  await _openCanvasCrop(context, host);
}

Future<void> _openPhotoCrop(BuildContext context, EditorHost host, ui.Image img) async {
  final p = host.project;
  final r = await showFreeformCrop(
    context,
    image: img,
    cropL: p.bgCropL,
    cropT: p.bgCropT,
    cropR: p.bgCropR,
    cropB: p.bgCropB,
    flipH: p.bgFlipH,
    flipV: p.bgFlipV,
    theme: AppTheme.dark(),
  );
  if (r == null) return;
  // The project object can be replaced by Undo while the editor was open.
  final q = host.project;
  host.checkpoint();
  q.bgCropL = r.left;
  q.bgCropT = r.top;
  q.bgCropR = r.right;
  q.bgCropB = r.bottom;
  q.bgFlipH = r.flipH;
  q.bgFlipV = r.flipV;
  q.bgTurns = (q.bgTurns + r.turns) % 4;
  final px = croppedPixelSize(
    img.width,
    img.height,
    PhotoSettings(
      cropL: q.bgCropL,
      cropT: q.bgCropT,
      cropR: q.bgCropR,
      cropB: q.bgCropB,
      turns: q.bgTurns,
    ),
  );
  BackgroundController.refitCanvasToPhoto(q, px.width, px.height);
  host.changed();
}

/// Longest side (px) of the picture the crop editor shows for a canvas crop.
const double _kCanvasCropPreviewSide = 1600;

/// Crops the CANVAS (colour / gradient / design / transparent background): the
/// editor shows the background at the canvas ratio, and on confirm the canvas
/// becomes the chosen part. Layers keep their place relative to the picture
/// (they move with the cut-off top-left corner), so nothing shifts visually.
/// One undo step. Flips and quarter turns do not apply to a canvas crop.
Future<void> _openCanvasCrop(BuildContext context, EditorHost host) async {
  final p = host.project;
  final img = await _renderBackgroundPreview(p, host.assets);
  if (!context.mounted) {
    img.dispose();
    return;
  }
  final r = await showFreeformCrop(context, image: img, theme: AppTheme.dark());
  img.dispose();
  if (r == null) return;

  // The project object can be replaced by Undo while the editor was open.
  final q = host.project;
  final l = r.left.clamp(0.0, 0.99).toDouble();
  final t = r.top.clamp(0.0, 0.99).toDouble();
  final newW = math.max(1.0, (q.cw * (1 - l - r.right.clamp(0.0, 0.99).toDouble())).roundToDouble());
  final newH = math.max(1.0, (q.ch * (1 - t - r.bottom.clamp(0.0, 0.99).toDouble())).roundToDouble());
  final dx = q.cw * l, dy = q.ch * t;
  if (dx == 0 && dy == 0 && newW == q.cw && newH == q.ch) return; // nothing was cut

  host.checkpoint();
  for (final e in q.elements) {
    e.x -= dx;
    e.y -= dy;
  }
  q.cw = newW;
  q.ch = newH;
  host.changed();

  if ((r.turns % 4 != 0 || r.flipH || r.flipV) && context.mounted) {
    ScaffoldMessenger.of(context).showSnackBar(const SnackBar(
      content: Text('Rotate / Flip only apply to a photo background; the canvas was only cropped'),
    ));
  }
}

/// The background alone (no layers) as a picture for the crop editor, at the
/// canvas ratio. A transparent background is drawn as a Dark Checkerboard so
/// it can be seen.
Future<ui.Image> _renderBackgroundPreview(Project p, String assetsDir) async {
  final k = math.min(1.0, _kCanvasCropPreviewSide / math.max(p.cw, p.ch));
  final w = math.max(1, (p.cw * k).round());
  final h = math.max(1, (p.ch * k).round());
  final rec = ui.PictureRecorder();
  final canvas = ui.Canvas(rec, ui.Rect.fromLTWH(0, 0, w.toDouble(), h.toDouble()));
  final area = ui.Rect.fromLTWH(0, 0, w.toDouble(), h.toDouble());
  if (p.bgKind == kBgTransparent) {
    final cell = math.max(8.0, math.min(w, h) / 24);
    final light = ui.Paint()
      ..color = ui.Color(TransparentPreview.defaultPreview.lightCell);
    final dark = ui.Paint()
      ..color = ui.Color(TransparentPreview.defaultPreview.darkCell);
    for (var y = 0; y * cell < h; y++) {
      for (var x = 0; x * cell < w; x++) {
        canvas.drawRect(ui.Rect.fromLTWH(x * cell, y * cell, cell, cell), (x + y).isEven ? light : dark);
      }
    }
  } else {
    paintCanvasBackground(canvas, p, assetsDir, area);
  }
  final pic = rec.endRecording();
  final out = await pic.toImage(w, h);
  pic.dispose();
  return out;
}
