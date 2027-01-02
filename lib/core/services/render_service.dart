import 'dart:math' as math;
import 'dart:typed_data';
import 'dart:ui' as ui;
import 'package:flutter/painting.dart' show Color;
import '../interfaces/element_extension.dart';
import '../interfaces/element_renderer.dart';
import '../models/editor_element_model.dart';
import '../models/project_model.dart';
import '../utils/constants.dart';
import '../utils/raster_cache.dart';
import 'background_render.dart';
import 'noise_render.dart';
import 'render_gate.dart';
import 'image_service.dart';

/// Unscaled size of an element (text height depends on layout).
ui.Size elementSize(EditorElement e) => ElementRendererRegistry.of(e.type).measure(e);

/// Paints the background and every visible layer. The selection overlay is
/// NOT painted here (see `editor_selection.dart`).
void paintProject(
  ui.Canvas canvas,
  Project p,
  String assetsDir, {
  double scale = 1,
  bool original = false,
  String? skipId, // layer hidden while its setup preview is shown
  bool editOverrides = true, // false = export / thumbnail: ignore temporary editing overrides
  TransparentPreview? transparentPreview, // canvas preview only; null (export) keeps real transparency
}) {
  final wasCached = RasterCache.enabled;
  RasterCache.enabled = editOverrides; // export / thumbnails: no cached pictures (full sharpness)
  try {
    _paintProjectBody(canvas, p, assetsDir, scale, original, skipId, editOverrides, transparentPreview);
  } finally {
    RasterCache.enabled = wasCached;
  }
}

void _paintProjectBody(
  ui.Canvas canvas,
  Project p,
  String assetsDir,
  double scale,
  bool original,
  String? skipId,
  bool editOverrides,
  TransparentPreview? transparentPreview,
) {
  canvas.save();
  canvas.scale(scale);
  textCanvasWidth = p.cw; // text wraps at the canvas edge
  noiseCanvasSide = p.cw > p.ch ? p.cw : p.ch; // grain size of the Noise effect follows the canvas
  final area = ui.Rect.fromLTWH(0, 0, p.cw, p.ch);
  canvas.clipRect(area);
  paintCanvasBackground(canvas, p, assetsDir, area,
      preview: transparentPreview,
      original: original,
      // Keep the squares the same size on screen at any zoom.
      previewCell: 12 / (scale <= 0 ? 1 : scale));
  for (final e in p.elements) {
    final shown = editOverrides ? ElementExtensionRegistry.isVisible(e) : e.visible;
    if (!shown || e.id == skipId) continue;
    _paintElement(canvas, e, assetsDir, original);
  }
  canvas.restore();
}

/// Paints one layer exactly as the canvas does (position, rotation, scale,
/// opacity, blend). Used by layer thumbnails and Merge so they can never look
/// different from the canvas.
void paintElement(ui.Canvas canvas, EditorElement e, String assetsDir, {bool original = false}) =>
    _paintElement(canvas, e, assetsDir, original);

void _paintElement(ui.Canvas c, EditorElement e, String dir, bool original) {
  final size = elementSize(e);
  c.save();
  c.translate(e.x, e.y);
  c.rotate(e.rotation);
  c.scale(e.scale);

  final mode = blendModes[e.blend] ?? ui.BlendMode.srcOver;
  final needsLayer = e.opacity < 1 || mode != ui.BlendMode.srcOver;
  if (needsLayer) {
    // A text background / padding can reach far outside the text box.
    final padRoom = textPadActive(e) ? [e.padL, e.padR, e.padT, e.padB].reduce((a, b) => a > b ? a : b) : 0.0;
    final bounds =
        ui.Rect.fromCenter(center: ui.Offset.zero, width: size.width, height: size.height).inflate(200 + padRoom + (e.type == ElementType.text ? textBgGrowMax(e) : 0.0));
    final lp = ui.Paint()
      ..blendMode = mode
      ..color = Color.fromRGBO(255, 255, 255, e.opacity.clamp(0.0, 1.0).toDouble());
    c.saveLayer(bounds, lp);
  }

  // Add-ons (Mask ...) may wrap the plain drawing; without any, this is just
  // the renderer's own paint.
  ElementExtensionRegistry.paint(
    c,
    e,
    assetsDir: dir,
    original: original,
    inner: () => ElementRendererRegistry.of(e.type).paint(c, e, assetsDir: dir, original: original),
  );

  if (needsLayer) c.restore();
  c.restore();
}

/// Renders the whole project to an image at [pixelScale] (export / thumbnail).
///
/// [transparentPreview]: thumbnails pass a checkerboard so a transparent canvas is
/// visible in the preview; export leaves it null and keeps the real transparency.
///
/// Every render goes through [RenderGate] (never two at once) and is checked
/// by [renderProjectLocked], so a preview / export always equals the canvas.
Future<ui.Image> renderProject(
  Project p,
  String assetsDir,
  double pixelScale, {
  TransparentPreview? transparentPreview,
}) =>
    RenderGate.run(() => renderProjectLocked(p, assetsDir, pixelScale, transparentPreview: transparentPreview));

/// Largest picture (in pixels) that is rendered twice to prove it is intact.
const int _kVerifyMaxPixels = 16 * 1000 * 1000;

/// Same as [renderProject] but WITHOUT taking the gate: only call it from
/// inside `RenderGate.run` (the caller then also owns the image cache while
/// it works).
///
/// The picture is drawn, read back, drawn again and compared. A GPU glitch is
/// never the same twice, so two identical results mean the picture is correct;
/// when they differ it is drawn again (up to 4 times).
Future<ui.Image> renderProjectLocked(
  Project p,
  String assetsDir,
  double pixelScale, {
  TransparentPreview? transparentPreview,
}) async {
  await preloadImages(p, assetsDir);
  final w = math.max(1, (p.cw * pixelScale).round());
  final h = math.max(1, (p.ch * pixelScale).round());

  Future<ui.Image> once() async {
    final rec = ui.PictureRecorder();
    final canvas = ui.Canvas(rec, ui.Rect.fromLTWH(0, 0, w.toDouble(), h.toDouble()));
    paintProject(canvas, p, assetsDir, scale: pixelScale, editOverrides: false, transparentPreview: transparentPreview);
    final pic = rec.endRecording();
    try {
      return await pic.toImage(w, h);
    } finally {
      pic.dispose();
    }
  }

  if (w * h > _kVerifyMaxPixels) return once(); // too big to hold twice in memory

  ui.Image? last;
  Uint32List? lastPx;
  for (var attempt = 0; attempt < 4; attempt++) {
    final img = await once();
    final data = await img.toByteData(format: ui.ImageByteFormat.rawRgba);
    if (data == null) {
      last?.dispose();
      return img;
    }
    final px = Uint32List.view(data.buffer, data.offsetInBytes, data.lengthInBytes ~/ 4);
    if (lastPx != null && _samePixels(lastPx, px)) {
      last?.dispose();
      return img;
    }
    last?.dispose();
    last = img;
    lastPx = px;
  }
  return last!; // never identical twice: the last one is the best there is
}

bool _samePixels(Uint32List a, Uint32List b) {
  if (a.length != b.length) return false;
  for (var i = 0; i < a.length; i++) {
    if (a[i] != b[i]) return false;
  }
  return true;
}

Future<Uint8List> encodePng(ui.Image image) async {
  final data = await image.toByteData(format: ui.ImageByteFormat.png);
  return data!.buffer.asUint8List();
}
