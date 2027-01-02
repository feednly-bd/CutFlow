import 'dart:math' as math;
import 'package:flutter/material.dart';
import '../../core/interfaces/element_renderer.dart';
import '../../core/models/editor_element_model.dart';
import '../../core/services/image_service.dart';
import '../../core/services/paint_service.dart';
import '../../core/utils/raster_cache.dart';
import 'erase_color_session.dart';
import 'erase_stroke.dart';
import 'image_geometry.dart';
import 'options/image_adjustment.dart';
import 'options/image_filter.dart';
import '../filters/adjust_shader.dart';
import '../filters/filter_model.dart';
import '../../shared/texture/texture_spec.dart';
import '../../app/theme/colors.dart';

/// Draws image layers (crop, flip, corner radius, adjustments, blur, outline,
/// live eraser strokes and the Erase Color preview).
class ImageRenderer extends ElementRenderer {
  const ImageRenderer();

  @override
  Size measure(EditorElement e) => Size(e.w, e.h);

  @override
  void paint(Canvas canvas, EditorElement e,
          {required String assetsDir, required bool original}) =>
      paintImage(canvas, e, assetsDir, original);

  @override
  bool supportsFreeResize(EditorElement e, int hx, int hy) => true;

  @override
  void applyFreeResize(EditorElement e, EditorElement start, FreeResize r) {
    if (r.hx != 0) e.w = math.max(1.0, start.w * r.sx);
    if (r.hy != 0) e.h = math.max(1.0, start.h * r.sy);
  }
}

void paintImage(Canvas c, EditorElement e, String dir, bool original) {
  // While the Erase Color preview is on, it replaces the layer's picture
  // (same pixel size, so crop / strokes keep lining up).
  final img =
      ColorEraseSession.previewFor(e.id) ?? ImageStore.get('$dir/${e.file}');
  final dst = Rect.fromCenter(center: Offset.zero, width: e.w, height: e.h);
  if (img == null) {
    c.drawRect(dst, Paint()..color = AppColors.placeholderTint);
    return;
  }
  final src = Rect.fromLTRB(
    img.width * e.cropL,
    img.height * e.cropT,
    img.width * (1 - e.cropR),
    img.height * (1 - e.cropB),
  );
  final strokes = EraserSessions.strokesFor(e.id);
  final full = fullImageRect(e);

  // Draws the picture (clip, flip, pending erasure) shifted by [off].
  // [tint] paints it as a flat-colour silhouette instead (used for the outline),
  // [mode] overrides the blend mode (used to cut the outline out under the picture).
  void drawBody(
      {Canvas? to,
      Offset off = Offset.zero,
      ColorFilter? tint,
      BlendMode? mode}) {
    final cv = to ?? c;
    final paint = Paint()
      // The flat-colour copies of the Outline only need a silhouette: the cheaper filter is enough.
      ..filterQuality = tint != null ? FilterQuality.low : FilterQuality.high
      ..isAntiAlias = true;
    if (mode != null) paint.blendMode = mode;
    if (tint != null) {
      paint.colorFilter = tint;
    } else if (!original) {
      final cf = adjustFilter(e);
      if (cf != null) paint.colorFilter = cf;
      final blur = blurImageFilter(e);
      if (blur != null) paint.imageFilter = blur;
    }
    // Gradient tint: painted over the visible pixels of the picture only (srcATop), by Tint Amount.
    final tintG =
        (tint == null && mode == null && !original) ? tintGradientOf(e) : null;
    cv.save();
    if (off != Offset.zero) cv.translate(off.dx, off.dy);
    if (e.radius > 0) {
      cv.clipRRect(RRect.fromRectAndRadius(dst, Radius.circular(e.radius)));
    }
    if (tintG != null) cv.saveLayer(dst.inflate(e.blur * 3 + 2), Paint());
    if (e.flipH || e.flipV) {
      cv.scale(e.flipH ? -1.0 : 1.0, e.flipV ? -1.0 : 1.0);
    }
    // iPhone-style Adjust (CutFlow shader) replaces the plain image draw.
    final adj =
        (tint == null && !original) ? adjustShader(adjustOf(e), img, src, dst) : null;
    if (adj != null) paint.shader = adj;
    if (strokes.isEmpty) {
      if (adj != null) {
        cv.drawRect(dst, paint);
      } else {
        cv.drawImageRect(img, src, dst, paint);
      }
    } else {
      // Pending eraser strokes cut holes in this copy only.
      final layer = Paint();
      if (mode != null) layer.blendMode = mode;
      if (tint != null) layer.colorFilter = tint;
      cv.saveLayer(dst.inflate(e.blur * 3 + 2), layer);
      final inner = Paint()
        ..filterQuality = FilterQuality.high
        ..isAntiAlias = true;
      if (tint == null && !original) {
        final cf = adjustFilter(e);
        if (cf != null) inner.colorFilter = cf;
        final blur = blurImageFilter(e);
        if (blur != null) inner.imageFilter = blur;
        final adj = adjustShader(adjustOf(e), img, src, dst);
        if (adj != null) inner.shader = adj;
      }
      if (inner.shader != null) {
        cv.drawRect(dst, inner);
      } else {
        cv.drawImageRect(img, src, dst, inner);
      }
      paintEraseStrokes(c, strokes, full);
      cv.restore();
    }
    if (tintG != null) {
      // Undo the flip so the gradient keeps its own direction, then mix it in.
      if (e.flipH || e.flipV)
        cv.scale(e.flipH ? -1.0 : 1.0, e.flipV ? -1.0 : 1.0);
      final a = e.tintAmt.clamp(0.0, 1.0).toDouble();
      cv.drawRect(
        dst.inflate(e.blur * 3 + 2),
        Paint()
          ..shader = gradientShader(tintG, dst)
          ..colorFilter = ColorFilter.matrix(<double>[
            1,
            0,
            0,
            0,
            0,
            0,
            1,
            0,
            0,
            0,
            0,
            0,
            1,
            0,
            0,
            0,
            0,
            0,
            a,
            0,
          ])
          ..blendMode = BlendMode.srcATop,
      );
      cv.restore(); // the tint layer
    }
    cv.restore();
  }

  _paintOutline(c, e, drawBody,
      imgId: identityHashCode(img), cacheable: strokes.isEmpty);

  // Texture: the picture is laid over the visible (opaque) pixels of the layer
  // only, so transparent areas of a PNG stay transparent. Opacity fades it.
  final Shader? texture = original ? null : textureShader(e, dst, dir);
  if (texture == null) {
    drawBody();
    return;
  }
  final alpha = TextureSpec.of(e)?.alpha ?? 1.0;
  if (alpha < 1)
    drawBody(); // the plain picture shows through the faded texture
  c.saveLayer(dst.inflate(e.blur * 3 + 2),
      Paint()..color = Color.fromRGBO(255, 255, 255, alpha));
  drawBody();
  c.save();
  if (e.radius > 0) {
    c.clipRRect(RRect.fromRectAndRadius(dst, Radius.circular(e.radius)));
  }
  c.drawRect(
      dst,
      Paint()
        ..shader = texture
        ..blendMode = BlendMode.srcATop);
  c.restore();
  c.restore();
}

/// Outline around the picture's visible shape (follows transparency).
/// [e.strokeW] = thickness, [e.strokeColor] = ARGB (alpha = outline opacity).
///
/// The outline is the picture drawn as a flat-colour silhouette around a circle of copies: dozens
/// of draws. That is far too much work to repeat on every frame, so the silhouette ring is drawn
/// ONCE into a cached image ([RasterCache]) and each frame only copies it, tinted, and cuts the
/// picture out of it. [imgId] / the layer's size, crop, flip, corner radius and thickness are the
/// cache key; colour and opacity are applied while copying, so they cost nothing to change.
/// [cacheable] is false while eraser strokes are pending (the picture then changes every stroke).
void _paintOutline(
  Canvas c,
  EditorElement e,
  void Function({Canvas? to, Offset off, ColorFilter? tint, BlendMode? mode})
      drawBody, {
  required int imgId,
  required bool cacheable,
}) {
  final r = e.strokeW;
  final alpha = (e.strokeColor >> 24) & 0xFF;
  if (r <= 0 || alpha == 0) return;

  final bounds = Rect.fromCenter(center: Offset.zero, width: e.w, height: e.h)
      .inflate(r + e.blur * 3 + 4);
  final ringBounds =
      Rect.fromCenter(center: Offset.zero, width: e.w, height: e.h)
          .inflate(r + 4);

  // Copies of the picture around it: at most 3 rings, one copy about every 4 px of the ring.
  void ring(Canvas to, ColorFilter tint) {
    final rings = math.min(3, math.max(1, (r / 6).ceil()));
    for (var k = 1; k <= rings; k++) {
      final rr = r * k / rings;
      final dirs = math.min(24, math.max(8, (2 * math.pi * rr / 4).ceil()));
      final phase = (k.isOdd ? 0.0 : math.pi / dirs);
      for (var i = 0; i < dirs; i++) {
        final a = phase + 2 * math.pi * i / dirs;
        drawBody(
            to: to,
            off: Offset(math.cos(a) * rr, math.sin(a) * rr),
            tint: tint);
      }
    }
  }

  RasterEntry? ras;
  if (cacheable) {
    final key =
        'imgring|$imgId|${e.w}|${e.h}|${e.cropL}|${e.cropT}|${e.cropR}|${e.cropB}|${e.flipH}|${e.flipV}|${e.radius}|$r';
    ras = RasterCache.get(key, () => ringBounds, RasterCache.scaleOf(c), (cv) {
      ring(cv, const ColorFilter.mode(Color(0xFFFFFFFF), BlendMode.srcIn));
      return 0;
    });
  }

  // Group: outline, minus the picture itself (so semi-transparent pixels keep their
  // transparency), faded by the chosen opacity.
  c.saveLayer(bounds, Paint());
  if (ras != null) {
    c.drawImageRect(
      ras.image,
      Rect.fromLTWH(
          0, 0, ras.image.width.toDouble(), ras.image.height.toDouble()),
      ras.bounds,
      Paint()
        ..filterQuality = FilterQuality.medium
        ..colorFilter = ColorFilter.mode(Color(e.strokeColor), BlendMode.srcIn),
    );
  } else {
    final tint = ColorFilter.mode(
        Color(0xFF000000 | (e.strokeColor & 0xFFFFFF)), BlendMode.srcIn);
    c.saveLayer(
        bounds, Paint()..color = Color.fromRGBO(255, 255, 255, alpha / 255));
    ring(c, tint);
    c.restore();
  }
  drawBody(mode: BlendMode.dstOut);
  c.restore();
}
