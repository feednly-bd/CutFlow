import 'dart:math' as math;
import 'dart:ui';

/// Smallest size (canvas pixels) a shape may be given in the setup screen
/// (was 20; now tiny shapes down to 2 x 2 are possible).
const double kShapeMinSize = 2;

/// The 8 resize anchors of the setup box.
///
/// [hx] / [hy] say which edges the handle drags: -1 = left / top,
/// 1 = right / bottom, 0 = that axis is not touched.
enum ResizeAnchor {
  topLeft(-1, -1),
  topCenter(0, -1),
  topRight(1, -1),
  middleLeft(-1, 0),
  middleRight(1, 0),
  bottomLeft(-1, 1),
  bottomCenter(0, 1),
  bottomRight(1, 1);

  const ResizeAnchor(this.hx, this.hy);
  final int hx;
  final int hy;

  bool get isCorner => hx != 0 && hy != 0;

  /// Where this handle sits on [r].
  Offset pointOn(Rect r) =>
      Offset(r.center.dx + hx * r.width / 2, r.center.dy + hy * r.height / 2);
}

double _clamp(double v, double lo, double hi) => hi < lo ? lo : math.min(math.max(v, lo), hi);

/// New box after dragging [anchor] of [r] to [p] (same coordinate space as [r]).
///
/// The edge / corner OPPOSITE to the dragged handle never moves.
/// - Free mode: width and height change independently.
/// - [keepRatio]: the width / height ratio of [r] is kept. A corner handle
///   grows from the opposite corner; a side handle grows from the opposite
///   side and stays centred on the other axis.
/// Size is limited to [minSize] .. [maxSize] on both sides.
Rect resizeRect(
  Rect r,
  ResizeAnchor anchor,
  Offset p, {
  bool keepRatio = false,
  double minSize = kShapeMinSize,
  double maxSize = double.infinity,
}) {
  final hx = anchor.hx, hy = anchor.hy;

  if (!keepRatio) {
    var l = r.left, t = r.top, rt = r.right, b = r.bottom;
    if (hx < 0) l = _clamp(p.dx, rt - maxSize, rt - minSize);
    if (hx > 0) rt = _clamp(p.dx, l + minSize, l + maxSize);
    if (hy < 0) t = _clamp(p.dy, b - maxSize, b - minSize);
    if (hy > 0) b = _clamp(p.dy, t + minSize, t + maxSize);
    return Rect.fromLTRB(l, t, rt, b);
  }

  final w0 = r.width, h0 = r.height;
  final fixedX = hx < 0 ? r.right : r.left; // used only when hx != 0
  final fixedY = hy < 0 ? r.bottom : r.top; // used only when hy != 0
  final wantW = hx != 0 ? (p.dx - fixedX) * hx / w0 : 0.0;
  final wantH = hy != 0 ? (p.dy - fixedY) * hy / h0 : 0.0;

  var s = math.max(wantW, wantH);
  final sMin = minSize / math.min(w0, h0);
  final sMax = math.max(sMin, maxSize / math.max(w0, h0));
  s = _clamp(s, sMin, sMax);

  final w = w0 * s, h = h0 * s;
  final left = hx < 0 ? r.right - w : (hx > 0 ? r.left : r.center.dx - w / 2);
  final top = hy < 0 ? r.bottom - h : (hy > 0 ? r.top : r.center.dy - h / 2);
  return Rect.fromLTWH(left, top, w, h);
}

/// Rotates [o] by [angle] radians around the origin.
Offset rotateOffset(Offset o, double angle) {
  final c = math.cos(angle), s = math.sin(angle);
  return Offset(o.dx * c - o.dy * s, o.dx * s + o.dy * c);
}
