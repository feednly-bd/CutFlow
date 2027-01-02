import 'dart:math' as math;
import 'dart:ui' as ui;
import '../../core/interfaces/editor_host.dart';
import '../../core/models/editor_element_model.dart';
import '../../core/services/image_service.dart';
import 'filter_model.dart';
import 'filter_presets.dart';

/// Filter operations (presets, reset, before/after compare) and the
/// iPhone-style Adjust Auto analysis, copied from CutFlow (`AdjustAuto.kt`).
class FilterController {
  FilterController._();

  static void applyPreset(
      EditorHost host, EditorElement e, FilterPreset preset) {
    host.checkpoint();
    preset.apply(e);
    host.changed();
  }

  /// Resets all adjustments and blur.
  static void reset(EditorHost host, EditorElement e) {
    host.checkpoint();
    FilterPresets.original.apply(e);
    e.blur = 0;
    setAdjust(e, const AdjustParams());
    host.changed();
  }

  static void setCompare(EditorHost host, bool on) => host.setCompare(on);

  /// Auto: measures the picture and stores the values Auto would set at
  /// 100 %, switching Auto on at full strength (one Undo step).
  static Future<void> runAuto(EditorHost host, EditorElement? e) async {
    final file = e == null ? host.project.bgRef : e.file;
    if (file == null) return;
    final path = '${host.assets}/$file';
    final img = ImageStore.get(path) ?? await ImageStore.load(path);
    if (img == null) return;
    final stats = await _statsOf(img);
    if (stats == null) return;
    host.checkpoint();
    if (e == null) {
      setBgAdjust(host.project,
          bgAdjustOf(host.project).withAuto(computeAuto(stats)));
    } else {
      setAdjust(e, adjustOf(e).withAuto(computeAuto(stats)));
    }
    host.changed();
  }

  /// The Auto rules, exactly as CutFlow: exposure, brightness, contrast,
  /// highlights, shadows and colour.
  static AdjustParams computeAuto(AdjustStats s) {
    double lim(double v, double lo, double hi) => v.clamp(lo, hi).toDouble();
    final range = s.p98 - s.p2;

    // Exposure moves the average towards a pleasant middle; Brightness
    // only helps a little on top.
    final exposure = lim((0.46 - s.meanLuma) * 110, -55, 55);
    final brightness = lim((0.46 - s.meanLuma) * 25, -12, 12);

    // Black point: lifted blacks (haze) are deepened.
    final blackPoint = lim((s.p2 - 0.03) * 250, 0, 35);

    // Clipped / very bright areas are pulled back, crushed dark areas
    // are opened up.
    final highlights = -lim(s.highlightFraction * 260, 0, 45);
    final shadows = lim(s.shadowFraction * 75, 0, 45);

    // Flat pictures get contrast, a very wide range gets none.
    final contrast = lim((0.8 - range) * 90, 0, 30);
    final brilliance =
        range < 0.85 ? lim((0.5 - s.meanLuma) * 40, -20, 20) : 0.0;

    // Colour richness.
    final lowChroma = math.max(0.18 - s.meanChroma, 0.0);
    final highChroma = math.max(s.meanChroma - 0.45, 0.0);
    final vibrance = lim(lowChroma * 300, 0, 40);
    final saturation = lim(lowChroma * 50 - highChroma * 100, -15, 10);

    // Gray-world white balance, at half strength.
    final warmth = lim((s.meanB - s.meanR) * 75, -20, 20);
    final tint = lim((s.meanG - (s.meanR + s.meanB) / 2) * 75, -15, 15);

    return AdjustParams(
      exposure: exposure,
      brilliance: brilliance,
      highlights: highlights,
      shadows: shadows,
      contrast: contrast,
      brightness: brightness,
      blackPoint: blackPoint,
      saturation: saturation,
      vibrance: vibrance,
      warmth: warmth,
      tint: tint,
    );
  }

  /// Measures the picture on a small copy (the same numbers CutFlow's
  /// `statsOf` computes from its pixels).
  static Future<AdjustStats?> _statsOf(ui.Image img) async {
    const maxSide = 160;
    final scale = math.min(1.0, maxSide / math.max(img.width, img.height));
    final w = math.max(1, (img.width * scale).round());
    final h = math.max(1, (img.height * scale).round());
    final rec = ui.PictureRecorder();
    final canvas = ui.Canvas(rec);
    canvas.drawImageRect(
      img,
      ui.Rect.fromLTWH(0, 0, img.width.toDouble(), img.height.toDouble()),
      ui.Rect.fromLTWH(0, 0, w.toDouble(), h.toDouble()),
      ui.Paint()..filterQuality = ui.FilterQuality.medium,
    );
    final small = await rec.endRecording().toImage(w, h);
    final data = await small.toByteData(format: ui.ImageByteFormat.rawRgba);
    if (data == null) return null;
    final px = data.buffer.asUint8List();
    final hist = List<int>.filled(256, 0);
    var sumL = 0.0, sumC = 0.0, sumR = 0.0, sumG = 0.0, sumB = 0.0;
    var dark = 0, bright = 0;
    final n = w * h;
    for (var i = 0; i < n; i++) {
      final r = px[i * 4] / 255,
          g = px[i * 4 + 1] / 255,
          b = px[i * 4 + 2] / 255;
      final l = 0.2126 * r + 0.7152 * g + 0.0722 * b;
      hist[(l * 255).toInt().clamp(0, 255)]++;
      sumL += l;
      sumR += r;
      sumG += g;
      sumB += b;
      sumC += math.max(r, math.max(g, b)) - math.min(r, math.min(g, b));
      if (l < 0.15) dark++;
      if (l > 0.92) bright++;
    }
    double percentile(double q) {
      final target = (n * q).toInt();
      var acc = 0;
      for (var i = 0; i < 256; i++) {
        acc += hist[i];
        if (acc >= target) return i / 255;
      }
      return 1;
    }

    return AdjustStats(
      meanLuma: sumL / n,
      p2: percentile(0.02),
      p98: percentile(0.98),
      shadowFraction: dark / n,
      highlightFraction: bright / n,
      meanChroma: sumC / n,
      meanR: sumR / n,
      meanG: sumG / n,
      meanB: sumB / n,
    );
  }
}

/// Plain numbers measured from a picture (all 0..1).
class AdjustStats {
  const AdjustStats({
    required this.meanLuma,
    required this.p2,
    required this.p98,
    required this.shadowFraction,
    required this.highlightFraction,
    required this.meanChroma,
    required this.meanR,
    required this.meanG,
    required this.meanB,
  });

  final double meanLuma, p2, p98, shadowFraction, highlightFraction;
  final double meanChroma, meanR, meanG, meanB;
}
