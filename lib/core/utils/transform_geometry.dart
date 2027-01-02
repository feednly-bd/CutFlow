import 'dart:math' as math;
import 'dart:ui' show Offset, Rect, Size;

/// Unified Object Selection & Transformation System - pure maths.
///
/// Everything here works on a [TransformBox] (a rotated rectangle in canvas
/// coordinates), so images, text, shapes, icons, stickers and the photo
/// background all use exactly the same handles. No UI, no element types.

/// Distance (screen pixels) between the bottom edge and the rotation handle.
const double kRotateOffsetPx = 30;

/// Radius (screen pixels) around a handle that still counts as a touch on it.
const double kHandleTouchPx = 24;

/// The nine handles of a selection: 4 corners, 4 sides and the rotation handle.
///
/// [hx] / [hy]: -1 = left / top edge, 1 = right / bottom edge, 0 = middle.
enum TransformHandle {
  topLeft(-1, -1),
  top(0, -1),
  topRight(1, -1),
  left(-1, 0),
  right(1, 0),
  bottomLeft(-1, 1),
  bottom(0, 1),
  bottomRight(1, 1),
  rotate(0, 0);

  const TransformHandle(this.hx, this.hy);
  final int hx;
  final int hy;

  bool get isRotate => this == TransformHandle.rotate;
  bool get isCorner => hx != 0 && hy != 0;
  bool get isSide => !isRotate && (hx == 0 || hy == 0);

  /// The handle on the other side of the box; it stays put while this one is
  /// dragged. For the rotation handle this is the rotation handle itself.
  TransformHandle get opposite {
    if (isRotate) return this;
    return TransformHandle.values.firstWhere((h) => !h.isRotate && h.hx == -hx && h.hy == -hy);
  }

  static const List<TransformHandle> corners = [
    TransformHandle.topLeft,
    TransformHandle.topRight,
    TransformHandle.bottomLeft,
    TransformHandle.bottomRight,
  ];

  /// The only corner that carries a visible / touchable resize handle: the
  /// bottom-right one. The other three corners have no handle.
  static const TransformHandle resizeCorner = TransformHandle.bottomRight;
  static const List<TransformHandle> resizeCorners = [TransformHandle.bottomRight];

  static const List<TransformHandle> sides = [
    TransformHandle.top,
    TransformHandle.bottom,
    TransformHandle.left,
    TransformHandle.right,
  ];
}

/// The only side handle of a text box: Right Middle (changes where the lines break).
const List<TransformHandle> kTextSideHandles = [TransformHandle.right];

Offset _rot(Offset o, double a) {
  final c = math.cos(a), s = math.sin(a);
  return Offset(o.dx * c - o.dy * s, o.dx * s + o.dy * c);
}

/// Angle wrapped into (-pi, pi] (what the Rotation sliders expect).
double wrapAngle(double a) => math.atan2(math.sin(a), math.cos(a));

/// A rotated rectangle on the canvas: [center] and [size] in canvas units,
/// [rotation] in radians (clockwise on screen).
class TransformBox {
  const TransformBox(this.center, this.size, this.rotation);

  final Offset center;
  final Size size;
  final double rotation;

  /// Box-local point (relative to the centre, not rotated) -> canvas point.
  Offset toWorld(Offset local) => center + _rot(local, rotation);

  /// Canvas point -> box-local point.
  Offset toLocal(Offset world) => _rot(world - center, -rotation);

  /// Point on the box at fractions [fx] / [fy] (-1..1) of its half size.
  Offset pointAt(double fx, double fy) => toWorld(Offset(fx * size.width / 2, fy * size.height / 2));

  Offset pointOf(TransformHandle h) => pointAt(h.hx.toDouble(), h.hy.toDouble());

  /// Position of the rotation handle, [dist] canvas units below the bottom edge.
  Offset rotateHandlePoint(double dist) => toWorld(Offset(0, size.height / 2 + dist));

  bool contains(Offset world) {
    final l = toLocal(world);
    return l.dx.abs() <= size.width / 2 && l.dy.abs() <= size.height / 2;
  }
}

/// Is [h] drawn (and touchable) at view scale [vs]?
///
/// Always true: the left / right / top / bottom middle handles must never
/// disappear, however small (or large) the object is. Overlaps on tiny objects
/// are resolved in [hitHandle] (nearest handle wins).
bool handleVisible(TransformBox box, TransformHandle h, double vs) => true;

/// The handle under the canvas point [p], or null. Rotation handle first, then
/// the bottom-right resize corner, then sides. [vs] = screen pixels per canvas unit.
TransformHandle? hitHandle(TransformBox box, Offset p, double vs,
    {bool rotate = true, bool sides = true, List<TransformHandle>? sideHandles}) {
  final shortPx = math.min(box.size.width, box.size.height) * vs;
  // Tiny objects get a smaller touch radius so they can still be dragged.
  final r = (shortPx * 0.45).clamp(12.0, kHandleTouchPx).toDouble() / vs;

  if (rotate) {
    final rp = box.rotateHandlePoint(kRotateOffsetPx / vs);
    if ((p - rp).distance <= math.max(r, 20 / vs)) return TransformHandle.rotate;
  }
  // Nearest handle wins (corner first on a tie), so on small objects the left /
  // right middle handles stay reachable even though they sit close to the corner.
  TransformHandle? best;
  var bestD = double.infinity;
  for (final h in [...TransformHandle.resizeCorners, ...(sideHandles ?? (sides ? TransformHandle.sides : const <TransformHandle>[]))]) {
    if (!handleVisible(box, h, vs)) continue;
    final d = (p - box.pointOf(h)).distance;
    if (d <= r && d < bestD) {
      best = h;
      bestD = d;
    }
  }
  return best;
}

double _clamp(double v, double lo, double hi) => hi < lo ? lo : math.min(math.max(v, lo), hi);

/// The box after dragging [h] to the canvas point [p].
///
/// The side / corner opposite to [h] never moves.
/// - [keepRatio] false: only the dragged axes change (a side handle changes one
///   axis, a corner both, independently).
/// - [keepRatio] true: width / height ratio is kept; a corner grows from the
///   opposite corner, a side grows from the opposite side and stays centred on
///   the other axis.
/// Sides are limited to [minSide] .. [maxSide] (canvas units).
TransformBox resizeBox(
  TransformBox box,
  TransformHandle h,
  Offset p, {
  required bool keepRatio,
  double minSide = 6,
  double maxSide = double.infinity,
}) {
  assert(!h.isRotate);
  final r = Rect.fromCenter(center: Offset.zero, width: box.size.width, height: box.size.height);
  final q = box.toLocal(p);
  final hx = h.hx, hy = h.hy;
  Rect n;

  if (!keepRatio) {
    var l = r.left, t = r.top, rt = r.right, b = r.bottom;
    if (hx < 0) l = _clamp(q.dx, rt - maxSide, rt - minSide);
    if (hx > 0) rt = _clamp(q.dx, l + minSide, l + maxSide);
    if (hy < 0) t = _clamp(q.dy, b - maxSide, b - minSide);
    if (hy > 0) b = _clamp(q.dy, t + minSide, t + maxSide);
    n = Rect.fromLTRB(l, t, rt, b);
  } else {
    final w0 = math.max(r.width, 1e-6), h0 = math.max(r.height, 1e-6);
    final fixedX = hx < 0 ? r.right : r.left;
    final fixedY = hy < 0 ? r.bottom : r.top;
    final wantW = hx != 0 ? (q.dx - fixedX) * hx / w0 : 0.0;
    final wantH = hy != 0 ? (q.dy - fixedY) * hy / h0 : 0.0;
    var s = math.max(wantW, wantH);
    final sMin = minSide / math.min(w0, h0);
    final sMax = math.max(sMin, maxSide / math.max(w0, h0));
    s = _clamp(s, sMin, sMax);
    final w = w0 * s, hh = h0 * s;
    final left = hx < 0 ? r.right - w : (hx > 0 ? r.left : r.center.dx - w / 2);
    final top = hy < 0 ? r.bottom - hh : (hy > 0 ? r.top : r.center.dy - hh / 2);
    n = Rect.fromLTWH(left, top, w, hh);
  }
  return TransformBox(box.toWorld(n.center), n.size, box.rotation);
}

/// Rotation (radians, wrapped) the box must get so its rotation handle (below
/// the box) points at the canvas point [p]. Snaps to 45 degree steps when within [snapDeg].
double rotationFor(TransformBox box, Offset p, {bool snap = true, double snapDeg = 3}) {
  final d = p - box.center;
  if (d.distance < 1e-6) return box.rotation;
  var a = wrapAngle(math.atan2(d.dy, d.dx) - math.pi / 2);
  if (snap) {
    const step = math.pi / 4;
    final n = (a / step).round() * step;
    if ((a - n).abs() < snapDeg * math.pi / 180) a = wrapAngle(n);
  }
  return a;
}
