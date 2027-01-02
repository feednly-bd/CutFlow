import 'dart:math' as math;
import 'dart:ui' as ui;
import '../models/project_model.dart';
import '../models/gradient_model.dart';
import '../models/noise_model.dart';
import 'noise_render.dart';
import '../../features/filters/adjust_shader.dart';
import '../../features/filters/filter_model.dart';
import '../utils/bg_photo_geometry.dart';
import 'image_service.dart';
import 'paint_service.dart';
import '../../app/theme/colors.dart';

/// A built-in gradient background. Drawn in code, so it scales to any export size.
class BgDesign {
  const BgDesign(this.id, this.colors, this.from, this.to);

  final String id;
  final List<int> colors; // ARGB
  final ui.Offset from; // gradient start, in 0..1 of the canvas
  final ui.Offset to; // gradient end, in 0..1 of the canvas
}

/// The five default background designs offered by the "Image" tool.
const List<BgDesign> kBgDesigns = [
  BgDesign('sunset', [0xFFFF9A8B, 0xFFFF6A88, 0xFFFF99AC], ui.Offset(0, 0), ui.Offset(1, 1)),
  BgDesign('ocean', [0xFF2193B0, 0xFF6DD5ED], ui.Offset(0, 0), ui.Offset(1, 1)),
  BgDesign('mint', [0xFF11998E, 0xFF38EF7D], ui.Offset(0, 1), ui.Offset(1, 0)),
  BgDesign('midnight', [0xFF0F2027, 0xFF203A43, 0xFF2C5364], ui.Offset(0, 0), ui.Offset(0, 1)),
  BgDesign('peach', [0xFFFDFCFB, 0xFFE2D1C3], ui.Offset(0.5, 0), ui.Offset(0.5, 1)),
];

BgDesign? findBgDesign(String? id) {
  for (final d in kBgDesigns) {
    if (d.id == id) return d;
  }
  return null;
}

/// Paints one design over [area] (also used for the picker thumbnails).
void paintBgDesign(ui.Canvas canvas, ui.Rect area, BgDesign d) {
  final shader = ui.Gradient.linear(
    ui.Offset(area.left + area.width * d.from.dx, area.top + area.height * d.from.dy),
    ui.Offset(area.left + area.width * d.to.dx, area.top + area.height * d.to.dy),
    [for (final c in d.colors) ui.Color(c)],
  );
  canvas.drawRect(area, ui.Paint()..shader = shader);
}

/// How a transparent background is SHOWN on the editing canvas (preview only).
/// It is never saved and never used for export, so exported PNGs keep their
/// real transparency.
///
/// Every mode is a CHECKERBOARD - only the colours of the two kinds of squares
/// change - so it is always obvious that the background is transparent. No mode
/// ever fills the canvas with one flat colour (pure black / pure white).
enum TransparentPreview {
  /// The DEFAULT preview for a transparent background.
  dark('Dark Checkerboard', 0xFF3A3A3A, 0xFF1F1F1F),
  gray('Gray Checkerboard', 0xFFB4B4B4, 0xFF8C8C8C),
  checker('Checkerboard', 0xFFFFFFFF, 0xFFD0D0D0);

  /// Default shown when Transparent is applied (never plain white).
  static const TransparentPreview defaultPreview = TransparentPreview.dark;

  const TransparentPreview(this.label, this.lightCell, this.darkCell);
  final String label;

  /// ARGB of the squares that are painted first (even squares).
  final int lightCell;

  /// ARGB of the alternate squares (odd squares).
  final int darkCell;

  /// Dark (default) -> Gray -> Checkerboard -> Dark ...
  TransparentPreview get next => TransparentPreview.values[(index + 1) % TransparentPreview.values.length];
}

/// Paints the preview backdrop for a transparent background: always a
/// checkerboard, in the colours of [mode]. [cell] is the size of one square in
/// canvas units.
void paintTransparentPreview(ui.Canvas canvas, ui.Rect area, TransparentPreview mode, {double cell = 12}) {
  canvas.save();
  canvas.clipRect(area);
  canvas.drawRect(area, ui.Paint()..color = ui.Color(mode.lightCell));
  final alt = ui.Paint()..color = ui.Color(mode.darkCell);
  var row = 0;
  for (var y = area.top; y < area.bottom; y += cell, row++) {
    var col = 0;
    for (var x = area.left; x < area.right; x += cell, col++) {
      if ((row + col).isOdd) canvas.drawRect(ui.Rect.fromLTWH(x, y, cell, cell), alt);
    }
  }
  canvas.restore();
}

/// Paints the canvas background according to [Project.bgKind].
/// Transparent paints nothing, so exported PNGs keep an alpha channel. Only
/// the editing canvas passes [preview] (to make the transparent area visible);
/// export and thumbnails leave it null.
void paintCanvasBackground(ui.Canvas canvas, Project p, String assetsDir, ui.Rect area,
    {TransparentPreview? preview, double previewCell = 12, bool original = false}) {
  // Noise effect: over the WHOLE background (colour, gradient, design, photo,
  // Ambient copy and all), never over a part of it.
  final noise = NoiseSpec.fromMap(p.bgNoise);
  if (noise != null && p.bgKind != kBgTransparent) {
    final done = paintWithNoise(
      canvas,
      area,
      noise,
      unit: noiseUnitFor(math.max(area.width, area.height)),
      paint: () => _paintBackgroundFill(canvas, p, assetsDir, area,
          preview: preview, previewCell: previewCell, original: original),
    );
    if (done) return;
  }
  _paintBackgroundFill(canvas, p, assetsDir, area, preview: preview, previewCell: previewCell, original: original);
}

void _paintBackgroundFill(ui.Canvas canvas, Project p, String assetsDir, ui.Rect area,
    {TransparentPreview? preview, double previewCell = 12, bool original = false}) {
  if (p.bgKind == kBgTransparent) {
    if (preview != null) paintTransparentPreview(canvas, area, preview, cell: previewCell);
    return;
  }

  if (p.bgKind == kBgGradient) {
    final g = p.bgGradient;
    if (g != null && g.stops.length >= 2) {
      canvas.drawRect(area, ui.Paint()..shader = gradientShader(g, area));
      return;
    }
  } else if (p.bgKind == kBgDesign) {
    final d = findBgDesign(p.bgRef);
    if (d != null) {
      paintBgDesign(canvas, area, d);
      return;
    }
  } else if (p.bgKind == kBgPhoto && p.bgRef != null) {
    final img = ImageStore.get('$assetsDir/${p.bgRef}');
    if (img != null) {
      _paintPhoto(canvas, area, img, p, original ? const AdjustParams() : _bgAdjustOf(p));
      return;
    }
  }

  // kBgColor, or a design / photo that is missing: fall back to the solid colour.
  canvas.drawRect(area, ui.Paint()..color = ui.Color(p.bg));
}

AdjustParams _bgAdjustOf(Project p) {
  final j = p.bgAdjust;
  return j == null ? const AdjustParams() : AdjustParams.fromJson(j);
}

/// Draws [src] of [img] into [dst], through the Filter shader when [adjust]
/// is not neutral.
void _drawAdjusted(ui.Canvas canvas, ui.Image img, ui.Rect src, ui.Rect dst, AdjustParams adjust) {
  final paint = ui.Paint()..filterQuality = ui.FilterQuality.high;
  final shader = adjustShader(adjust, img, src, dst);
  if (shader == null) {
    canvas.drawImageRect(img, src, dst, paint);
  } else {
    canvas.drawRect(dst, paint..shader = shader);
  }
}

/// Projects saved before the photo kept its own size: the picture is shown in
/// front at this share of the largest size that still fits the canvas. New
/// photos use their own size and the user's placement instead.
const double kAmbientInset = 0.9;

/// Blur of Ambient Mode at the top of the 0..100 scale, as a share of the
/// canvas' longer side (so preview and export look the same at any size).
const double kAmbientMaxSigma = 0.05;

/// Gaussian sigma (in canvas units) for a Blur value on the 0..100 scale.
/// 0 -> 0 (no blur), 100 -> the maximum.
double ambientBlurSigma(double blur, ui.Rect area) =>
    blur.clamp(0.0, 100.0).toDouble() / 100 * kAmbientMaxSigma * math.max(area.width, area.height);

/// The cropped part of [img] (see `Project.bgCrop*`).
ui.Rect _photoSource(ui.Image img, Project p) {
  final iw = img.width.toDouble(), ih = img.height.toDouble();
  final l = p.bgCropL.clamp(0.0, 0.95).toDouble();
  final t = p.bgCropT.clamp(0.0, 0.95).toDouble();
  final r = p.bgCropR.clamp(0.0, 0.95).toDouble();
  final b = p.bgCropB.clamp(0.0, 0.95).toDouble();
  final src = ui.Rect.fromLTRB(iw * l, ih * t, iw * (1 - r), ih * (1 - b));
  if (src.width < 1 || src.height < 1) return ui.Rect.fromLTWH(0, 0, iw, ih);
  return src;
}

enum _PhotoFit { cover, contain }

/// Draws [src] of [img], flipped / turned as set in the crop editor, into [area].
/// Returns the rectangle the picture covers (in canvas units, upright).
ui.Rect _drawPhoto(
    ui.Canvas canvas, ui.Rect area, ui.Image img, ui.Rect src, Project p, _PhotoFit fit, AdjustParams adjust,
    {double scale = 1}) {
  final turns = p.bgTurns % 4;
  final odd = turns.isOdd;
  // The picture's frame is turned by `turns` quarter turns, so the area it has
  // to fill is seen with width and height swapped.
  final aw = odd ? area.height : area.width;
  final ah = odd ? area.width : area.height;
  double dw, dh;
  switch (fit) {
    case _PhotoFit.cover:
      final k = math.max(aw / src.width, ah / src.height);
      dw = src.width * k;
      dh = src.height * k;
    case _PhotoFit.contain:
      final k = math.min(aw / src.width, ah / src.height) * scale;
      dw = src.width * k;
      dh = src.height * k;
  }

  canvas.save();
  canvas.translate(area.center.dx, area.center.dy);
  if (turns != 0) canvas.rotate(turns * math.pi / 2);
  if (p.bgFlipH || p.bgFlipV) canvas.scale(p.bgFlipH ? -1.0 : 1.0, p.bgFlipV ? -1.0 : 1.0);
  var from = src;
  var to = ui.Rect.fromCenter(center: ui.Offset.zero, width: dw, height: dh);
  if (fit == _PhotoFit.cover && !adjust.isNeutral) {
    // Filter only what is really visible, so the Vignette sits on the canvas edges.
    final k = dw / src.width;
    from = ui.Rect.fromCenter(center: src.center, width: aw / k, height: ah / k);
    to = ui.Rect.fromCenter(center: ui.Offset.zero, width: aw, height: ah);
  }
  _drawAdjusted(canvas, img, from, to, adjust);
  canvas.restore();
  final vw = odd ? dh : dw, vh = odd ? dw : dh;
  return ui.Rect.fromCenter(center: area.center, width: vw, height: vh);
}

/// Draws the photo background. With the photo's own size equal to the canvas
/// (the normal case right after adding it) it simply fills the canvas; it is
/// never stretched or zoomed to a canvas of another size. With Ambient Mode on,
/// see [_paintAmbientPhoto].
void _paintPhoto(ui.Canvas canvas, ui.Rect area, ui.Image img, Project p, AdjustParams adjust) {
  final src = _photoSource(img, p);
  if (p.bgAmbient) {
    _paintAmbientPhoto(canvas, area, img, src, p, adjust);
    return;
  }
  _drawPhoto(canvas, area, img, src, p, _PhotoFit.cover, adjust);
}

/// Ambient Mode: a blurred copy of the picture fills the whole canvas (so its
/// colours and light carry into the empty space), and the sharp picture sits
/// in front of it at its OWN size and ratio, wherever the user put it (move /
/// size / rotate, like an overlay picture). Blur 0..100 comes from
/// `Project.bgBlur`.
void _paintAmbientPhoto(
    ui.Canvas canvas, ui.Rect area, ui.Image img, ui.Rect src, Project p, AdjustParams adjust) {
  final sigma = ambientBlurSigma(p.bgBlur, area);
  canvas.save();
  canvas.clipRect(area);
  if (sigma > 0.01) {
    canvas.saveLayer(
      area,
      ui.Paint()..imageFilter = ui.ImageFilter.blur(sigmaX: sigma, sigmaY: sigma, tileMode: ui.TileMode.clamp),
    );
    _drawPhoto(canvas, area, img, src, p, _PhotoFit.cover, adjust);
    canvas.restore();
  } else {
    _drawPhoto(canvas, area, img, src, p, _PhotoFit.cover, adjust);
  }

  final box = bgPhotoBox(p);
  if (box != null) {
    _drawPlacedPhoto(canvas, area, img, src, p, box, adjust);
  } else {
    _drawLegacyAmbientPhoto(canvas, area, img, src, p, adjust);
  }
  canvas.restore();
}

/// The sharp photo at its own size, moved / sized / rotated by the user. A soft
/// shadow lifts it off the blurred copy.
void _drawPlacedPhoto(
    ui.Canvas canvas, ui.Rect area, ui.Image img, ui.Rect src, Project p, BgPhotoBox box, AdjustParams adjust) {
  final turns = p.bgTurns % 4;
  final odd = turns.isOdd;
  canvas.save();
  canvas.translate(box.cx, box.cy);
  if (box.rot != 0) canvas.rotate(box.rot);
  final rect = ui.Rect.fromCenter(center: ui.Offset.zero, width: box.w, height: box.h);
  canvas.drawRect(
    rect.shift(ui.Offset(0, area.shortestSide * 0.008)),
    ui.Paint()
      ..color = AppColors.black33
      ..maskFilter = ui.MaskFilter.blur(ui.BlurStyle.normal, area.shortestSide * 0.02),
  );
  if (turns != 0) canvas.rotate(turns * math.pi / 2);
  if (p.bgFlipH || p.bgFlipV) canvas.scale(p.bgFlipH ? -1.0 : 1.0, p.bgFlipV ? -1.0 : 1.0);
  _drawAdjusted(canvas, img, src,
      ui.Rect.fromCenter(center: ui.Offset.zero, width: odd ? box.h : box.w, height: odd ? box.w : box.h), adjust);
  canvas.restore();
}

/// Old projects (photo's own size unknown): fitted, centred, rounded, as before.
void _drawLegacyAmbientPhoto(
    ui.Canvas canvas, ui.Rect area, ui.Image img, ui.Rect src, Project p, AdjustParams adjust) {
  final radius = ui.Radius.circular(math.min(area.width, area.height) * 0.025);
  final frame = _frameOf(area, src, p, kAmbientInset);
  final rr = ui.RRect.fromRectAndRadius(frame, radius);
  canvas.drawRRect(
    rr.shift(ui.Offset(0, area.shortestSide * 0.008)),
    ui.Paint()
      ..color = AppColors.black33
      ..maskFilter = ui.MaskFilter.blur(ui.BlurStyle.normal, area.shortestSide * 0.02),
  );
  canvas.save();
  canvas.clipRRect(rr);
  _drawPhoto(canvas, area, img, src, p, _PhotoFit.contain, adjust, scale: kAmbientInset);
  canvas.restore();
}

/// Where the fitted picture lands (upright, after turns) for the shadow / clip.
ui.Rect _frameOf(ui.Rect area, ui.Rect src, Project p, double inset) {
  final odd = p.bgTurns.isOdd;
  final aw = odd ? area.height : area.width;
  final ah = odd ? area.width : area.height;
  final k = math.min(aw / src.width, ah / src.height) * inset;
  final dw = src.width * k, dh = src.height * k;
  return ui.Rect.fromCenter(center: area.center, width: odd ? dh : dw, height: odd ? dw : dh);
}
