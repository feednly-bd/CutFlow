import 'dart:math' as math;
import 'dart:ui' as ui;
import 'dart:ui' show Canvas, Color, ColorFilter, Offset, Paint, Rect, Size, BlendMode, FilterQuality;
import 'mask_falloff.dart';
import '../../app/theme/colors.dart';

/// Radial Soft Round brush engine of the Mask tool.
///
/// Every dab is a radial gradient built from `maskFalloff` (centre 100 %, soft
/// inner area, lighter outer area, 0 % at the edge). Dabs are stamped along the
/// finger path and combined with "lighten" (the strongest dab wins), so a
/// stroke has exactly the soft profile of ONE dab all along its length instead
/// of getting harder where dabs overlap.
///
/// The same code draws the live stroke, the baked mask and the panel preview.

/// User-chosen brush settings (kept while the app runs).
class MaskBrushSettings {
  MaskBrushSettings._();

  /// Brush diameter in CANVAS pixels (so it feels the same at any layer zoom).
  static double size = 80;

  /// 0..1 - part of the radius that keeps the full effect.
  static double hardness = 0.3;

  /// 0..1 - how far the effect spreads outwards.
  static double feather = 0.3;

  /// 0..1 - strength of the mask effect.
  static double opacity = 1;

  /// true = Paint Mask (hide what is painted), false = Erase Mask (reveal).
  static bool hideMode = true;

  static const double minSize = 4;
  static const double maxSize = 700;
}

/// One finger stroke. Points and diameter are in the LAYER's own units, so a
/// stroke does not depend on the zoom, move or rotation of the layer.
class MaskStroke {
  MaskStroke({
    required this.d,
    required this.hardness,
    required this.feather,
    required this.opacity,
    required this.reveal,
  });

  /// Brush diameter (layer units).
  final double d;
  final double hardness, feather, opacity;

  /// What the stroke does to the STORED mask: true = adds white (reveal),
  /// false = removes white (hide). Fixed when the stroke starts, so toggling
  /// Invert later never changes strokes that were already drawn.
  final bool reveal;
  final List<Offset> pts = [];
}

/// Number of colour stops of a dab gradient.
const int _kStops = 24;

/// Distance between two dabs as a fraction of the brush diameter.
const double _kSpacing = 0.07;

/// Hard limit of dabs per stroke (very long strokes with tiny brushes).
const int _kMaxDabs = 4000;

/// Dab centres along [pts], [spacing] apart. Always starts at the first point
/// and ends at the last one, so a stroke reaches exactly where the finger is.
List<Offset> maskDabCenters(List<Offset> pts, double spacing) {
  if (pts.isEmpty) return const [];
  final out = <Offset>[pts.first];
  if (pts.length == 1) return out;
  var total = 0.0;
  for (var i = 1; i < pts.length; i++) {
    total += (pts[i] - pts[i - 1]).distance;
  }
  final step = math.max(spacing, total / _kMaxDabs);
  if (step <= 0) return out;
  var carry = 0.0; // distance since the last dab
  for (var i = 1; i < pts.length; i++) {
    final a = pts[i - 1], b = pts[i];
    final seg = (b - a).distance;
    if (seg == 0) continue;
    var pos = step - carry; // where along this segment the next dab goes
    while (pos <= seg) {
      out.add(Offset.lerp(a, b, pos / seg)!);
      pos += step;
    }
    carry = seg - (pos - step);
  }
  if ((out.last - pts.last).distance > step * 0.25) out.add(pts.last);
  return out;
}

ui.Shader _dabShader(double r, double hardness, double feather) {
  final samples = maskFalloffSamples(hardness: hardness, feather: feather, steps: _kStops);
  final colors = <Color>[
    for (final a in samples) Color.fromARGB(255, (a * 255).round(), (a * 255).round(), (a * 255).round()),
  ];
  final stops = <double>[for (var i = 0; i <= _kStops; i++) i / _kStops];
  return ui.Gradient.radial(Offset.zero, r, colors, stops, ui.TileMode.clamp);
}

/// Draws [s] onto [c] as "white with soft alpha": it raises the alpha of what is
/// below ([MaskStroke.reveal]) or lowers it. Must run inside a canvas /
/// `saveLayer` that holds the mask (alpha = white amount).
void paintMaskStroke(Canvas c, MaskStroke s) {
  if (s.pts.isEmpty || s.d <= 0) return;
  final r = s.d / 2;
  var minX = s.pts.first.dx, maxX = minX, minY = s.pts.first.dy, maxY = minY;
  for (final p in s.pts) {
    minX = math.min(minX, p.dx);
    maxX = math.max(maxX, p.dx);
    minY = math.min(minY, p.dy);
    maxY = math.max(maxY, p.dy);
  }
  final bounds = Rect.fromLTRB(minX - r - 1, minY - r - 1, maxX + r + 1, maxY + r + 1);
  final op = s.opacity.clamp(0.0, 1.0).toDouble();

  // 1) The stroke is first built as an opaque grey picture (white = full
  //    effect), where overlapping dabs keep the strongest value ("lighten").
  // 2) That grey becomes alpha (x opacity) and is added to / cut from the mask.
  c.saveLayer(
    bounds,
    Paint()
      ..blendMode = s.reveal ? BlendMode.srcOver : BlendMode.dstOut
      ..colorFilter = ColorFilter.matrix(<double>[
        0, 0, 0, 0, 255, //
        0, 0, 0, 0, 255,
        0, 0, 0, 0, 255,
        op, 0, 0, 0, 0,
      ]),
  );
  c.drawRect(bounds, Paint()..color = AppColors.black);
  final dab = Paint()
    ..blendMode = BlendMode.lighten
    ..isAntiAlias = true
    ..shader = _dabShader(r, s.hardness, s.feather);
  for (final p in maskDabCenters(s.pts, math.max(s.d * _kSpacing, 0.25))) {
    c.save();
    c.translate(p.dx, p.dy);
    c.drawCircle(Offset.zero, r, dab);
    c.restore();
  }
  c.restore();
}

/// Draws a whole mask (stored picture or uniform value, then [strokes]) into
/// the rectangle [box] of [c], as white with alpha. [blend] is how it is put on
/// what is below ([BlendMode.src] replaces, [BlendMode.srcOver] adds).
/// [invert] shows the opposite (hidden <-> revealed).
void paintMaskLayer(
  Canvas c,
  Rect box, {
  ui.Image? image,
  required double base,
  required List<MaskStroke> strokes,
  required bool invert,
  required BlendMode blend,
}) {
  final lp = Paint()..blendMode = blend;
  if (invert) lp.colorFilter = _invertAlpha;
  c.saveLayer(box, lp);
  if (image != null) {
    c.drawImageRect(
      image,
      Rect.fromLTWH(0, 0, image.width.toDouble(), image.height.toDouble()),
      box,
      Paint()..filterQuality = FilterQuality.medium,
    );
  } else if (base > 0) {
    c.drawRect(box, Paint()..color = Color.fromRGBO(255, 255, 255, base.clamp(0.0, 1.0).toDouble()));
  }
  for (final s in strokes) {
    paintMaskStroke(c, s);
  }
  c.restore();
}

/// Alpha -> 255 - alpha, colour -> white.
final ColorFilter _invertAlpha = ColorFilter.matrix(<double>[
  0, 0, 0, 0, 255, //
  0, 0, 0, 0, 255,
  0, 0, 0, 0, 255,
  0, 0, 0, -1, 255,
]);

/// Returns a new mask picture of [pixels] size: [base] (or the uniform value
/// [baseValue]) with [strokes] painted on. [box] is the layer area the picture
/// covers (layer units). The old picture is never modified.
Future<ui.Image> bakeMask({
  ui.Image? base,
  required double baseValue,
  required List<MaskStroke> strokes,
  required Rect box,
  required Size pixels,
}) async {
  final w = math.max(1, pixels.width.round());
  final h = math.max(1, pixels.height.round());
  final rec = ui.PictureRecorder();
  final c = Canvas(rec, Rect.fromLTWH(0, 0, w.toDouble(), h.toDouble()));
  if (box.width > 0 && box.height > 0) {
    c.scale(w / box.width, h / box.height);
    c.translate(-box.left, -box.top);
    paintMaskLayer(c, box,
        image: base, base: baseValue, strokes: strokes, invert: false, blend: BlendMode.srcOver);
  }
  final pic = rec.endRecording();
  final out = await pic.toImage(w, h);
  pic.dispose();
  return out;
}

/// Panel preview: ONE dab with the current settings, white on black, drawn by
/// the very same engine that paints on the layer.
void paintMaskBrushPreview(Canvas c, Size size) {
  final rect = Offset.zero & size;
  c.save();
  c.clipRect(rect);
  c.drawRect(rect, Paint()..color = AppColors.black);
  final s = MaskStroke(
    d: size.shortestSide * 0.92,
    hardness: MaskBrushSettings.hardness,
    feather: MaskBrushSettings.feather,
    opacity: MaskBrushSettings.opacity,
    reveal: true,
  )..pts.add(rect.center);
  paintMaskStroke(c, s);
  c.restore();
}
