import 'dart:math' as math;
import 'dart:ui' show Size;

/// Smallest value of every resize slider, in percent of the canvas side.
const double kResizeMinPercent = 1;

/// How close (fraction of the track length) the thumb must come to the 100%
/// mark to be pulled onto it (Slider Magnetic Snap).
const double kResizeSnapWindow = 0.02;

/// Scale of ONE resize slider (Width or Height). The one and only place that
/// turns "object size in canvas pixels" into slider positions, so Image,
/// Shape, Text and Ambient Mode resize identically.
///
/// - 1% .. 100%  : object side = 1% .. 100% of the canvas side on the same
///                 axis (100% = left edge to right edge / top to bottom).
/// - beyond 100% : the track keeps going, up to [maxPx]. Nothing is a fixed
///                 number: it is derived from the real canvas width and
///                 height, so a bigger / smaller / other-shaped canvas gives a
///                 different maximum and different labels.
///
/// The track is linear in pixels, so the 100% mark ([dividerT]) sits at its
/// true place on the track.
class ResizeAxis {
  const ResizeAxis({required this.canvasLen, required this.otherLen});

  /// Canvas side on this axis (Width slider: canvas width, Height: canvas height).
  final double canvasLen;

  /// Canvas side on the other axis.
  final double otherLen;

  double get _c => canvasLen > 0 ? canvasLen : 1;
  double get _o => otherLen > 0 ? otherLen : _c;

  /// Value at the left end of the track (1%).
  double get minPx => _c * kResizeMinPercent / 100;

  /// The 100% mark: the object spans the canvas on this axis.
  double get fullPx => _c;

  /// Value at the right end: the canvas side plus the longer canvas side.
  double get maxPx => _c + math.max(_c, _o);

  /// What the − / + buttons move by: 1% of the canvas side.
  double get stepPx => _c / 100;

  double get _span => maxPx - minPx;

  /// Position (0..1) of the 100% mark on the track.
  double get dividerT => (fullPx - minPx) / _span;

  double percentOf(double px) => px / _c * 100;
  double get maxPercent => percentOf(maxPx);

  double clampPx(double px) => px.clamp(minPx, maxPx).toDouble();

  /// Track position (0..1) of [px]. Values outside the scale stick to the ends.
  double pxToT(double px) => ((px - minPx) / _span).clamp(0.0, 1.0).toDouble();

  /// Size for the track position [t] (0..1). Within [kResizeSnapWindow] of the
  /// 100% mark it returns exactly [fullPx].
  double tToPx(double t) {
    final c = t.clamp(0.0, 1.0).toDouble();
    if ((c - dividerT).abs() <= kResizeSnapWindow) return fullPx;
    return minPx + c * _span;
  }

  /// [px] moved by [steps] button taps; it stops on the 100% mark when it
  /// would jump over it.
  double nudge(double px, int steps) {
    var next = px + steps * stepPx;
    if ((px - fullPx) * (next - fullPx) < 0) next = fullPx;
    return clampPx(next);
  }
}

/// New displayed size after the user moved one slider to [px].
///
/// [current] is the size now, [ratio] = height / width to keep (taken when the
/// interaction started so rounding cannot make it drift; null = [current]'s).
/// - [keepRatio] false: only the moved side changes, the other one is untouched.
/// - [keepRatio] true : the other side follows and BOTH stay inside their own
///   slider range, so the object's aspect ratio never changes.
Size resizeFromSlider({
  required ResizeAxis wAxis,
  required ResizeAxis hAxis,
  required Size current,
  required bool widthSlider,
  required double px,
  required bool keepRatio,
  double? ratio,
}) {
  if (!keepRatio) {
    return widthSlider
        ? Size(wAxis.clampPx(px), current.height)
        : Size(current.width, hAxis.clampPx(px));
  }
  var r = ratio ?? (current.width > 0 ? current.height / current.width : 1.0);
  if (!(r > 0) || r.isInfinite) r = 1.0;
  if (widthSlider) {
    final lo = math.max(wAxis.minPx, hAxis.minPx / r);
    final hi = math.max(lo, math.min(wAxis.maxPx, hAxis.maxPx / r));
    final w = px.clamp(lo, hi).toDouble();
    return Size(w, w * r);
  }
  final lo = math.max(hAxis.minPx, wAxis.minPx * r);
  final hi = math.max(lo, math.min(hAxis.maxPx, wAxis.maxPx * r));
  final h = px.clamp(lo, hi).toDouble();
  return Size(h / r, h);
}
