import 'dart:math' as math;
import 'dart:ui' show Offset, Size;
import '../models/project_model.dart';
import 'constants.dart';

/// Smallest side (canvas units) a canvas made from a photo gets.
const double kMinPhotoCanvasSide = 100;

/// Canvas size for a photo of [w] x [h] pixels: the photo's own size. Only a
/// photo larger than the export limit is scaled down (same ratio), and a tiny
/// one is scaled up to the minimum side, so the canvas always stays usable.
Size photoCanvasSize(double w, double h) {
  if (w <= 0 || h <= 0) return const Size(1080, 1080);
  final longest = math.max(w, h), shortest = math.min(w, h);
  var k = 1.0;
  if (longest > kMaxExportSide) {
    k = kMaxExportSide / longest;
  } else if (shortest < kMinPhotoCanvasSide) {
    k = math.min(kMinPhotoCanvasSide / shortest, kMaxExportSide / longest);
  }
  return Size((w * k).roundToDouble(), (h * k).roundToDouble());
}

/// The sharp photo of a photo background in Ambient Mode, as a rotated box on
/// the canvas (centre, size after the size factor, rotation).
class BgPhotoBox {
  const BgPhotoBox(this.cx, this.cy, this.w, this.h, this.rot);
  final double cx, cy, w, h, rot;

  Offset get center => Offset(cx, cy);

  /// Is the canvas point [pt] inside the photo?
  bool contains(Offset pt) {
    final d = pt - center;
    final c = math.cos(-rot), s = math.sin(-rot);
    final lx = d.dx * c - d.dy * s;
    final ly = d.dx * s + d.dy * c;
    return lx.abs() <= w / 2 && ly.abs() <= h / 2;
  }

  /// Axis-aligned bounds of the rotated box, relative to its centre.
  ({double left, double top, double right, double bottom}) get extent {
    final c = math.cos(rot).abs(), s = math.sin(rot).abs();
    final hw = (w * c + h * s) / 2, hh = (w * s + h * c) / 2;
    return (left: -hw, top: -hh, right: hw, bottom: hh);
  }
}

/// The photo background can be moved / resized / rotated like an overlay
/// picture only in Ambient Mode, and only when its own size is known.
bool bgPhotoEditable(Project p) =>
    p.bgKind == kBgPhoto && p.bgRef != null && p.bgAmbient && p.bgPhotoW > 0 && p.bgPhotoH > 0;

/// Where the sharp photo sits, or null when it cannot be edited.
BgPhotoBox? bgPhotoBox(Project p) {
  if (!bgPhotoEditable(p)) return null;
  return BgPhotoBox(
    p.cw / 2 + p.bgPhotoDx,
    p.ch / 2 + p.bgPhotoDy,
    p.bgPhotoW * p.bgPhotoScale,
    p.bgPhotoH * p.bgPhotoScale,
    p.bgPhotoRot,
  );
}
