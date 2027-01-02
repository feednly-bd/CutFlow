import 'dart:math' as math;
import 'dart:ui';

/// The 8 drag handles of the freeform crop box.
enum CropHandle { topLeft, top, topRight, left, right, bottomLeft, bottom, bottomRight }

extension CropHandleX on CropHandle {
  bool get hasLeft => this == CropHandle.topLeft || this == CropHandle.left || this == CropHandle.bottomLeft;
  bool get hasRight => this == CropHandle.topRight || this == CropHandle.right || this == CropHandle.bottomRight;
  bool get hasTop => this == CropHandle.topLeft || this == CropHandle.top || this == CropHandle.topRight;
  bool get hasBottom => this == CropHandle.bottomLeft || this == CropHandle.bottom || this == CropHandle.bottomRight;
  bool get isCorner => (hasLeft || hasRight) && (hasTop || hasBottom);
}

/// Smallest crop side, as a fraction of the picture side. (The layer renderer
/// never shows less than 5 % of an axis, so the box must not go below it.)
const double kMinCropFraction = 0.05;

double _clamp(double v, double lo, double hi) {
  if (hi < lo) return lo;
  return v < lo ? lo : (v > hi ? hi : v);
}

/// Position of [h] on rectangle [r].
Offset handlePoint(Rect r, CropHandle h) {
  final x = h.hasLeft ? r.left : (h.hasRight ? r.right : r.center.dx);
  final y = h.hasTop ? r.top : (h.hasBottom ? r.bottom : r.center.dy);
  return Offset(x, y);
}

/// Keeps [r] inside (0, 0, bounds.width, bounds.height).
Rect _inside(Rect r, Size bounds) => Rect.fromLTRB(
      _clamp(r.left, 0, bounds.width),
      _clamp(r.top, 0, bounds.height),
      _clamp(r.right, 0, bounds.width),
      _clamp(r.bottom, 0, bounds.height),
    );

/// Moves the whole box by [delta]; size never changes and the box stays
/// inside [bounds].
Rect moveCrop(Rect start, Offset delta, Size bounds) {
  final x = _clamp(start.left + delta.dx, 0, bounds.width - start.width);
  final y = _clamp(start.top + delta.dy, 0, bounds.height - start.height);
  return Rect.fromLTWH(x, y, start.width, start.height);
}

/// Drags [h] of [start] by [delta] (all values in picture pixels).
///
/// [ratio] == null  -> freeform: every side / corner moves independently.
/// [ratio] != null  -> width / height is kept locked; the opposite corner
///                     (or opposite side, centred) stays where it is.
Rect resizeCrop(Rect start, CropHandle h, Offset delta, Size bounds, {double? ratio}) {
  var minW = bounds.width * kMinCropFraction;
  var minH = bounds.height * kMinCropFraction;
  if (ratio != null) {
    minW = math.max(minW, minH * ratio);
    minH = minW / ratio;
  }

  if (ratio == null) {
    var l = start.left, t = start.top, r = start.right, b = start.bottom;
    if (h.hasLeft) l = _clamp(start.left + delta.dx, 0, r - minW);
    if (h.hasRight) r = _clamp(start.right + delta.dx, l + minW, bounds.width);
    if (h.hasTop) t = _clamp(start.top + delta.dy, 0, b - minH);
    if (h.hasBottom) b = _clamp(start.bottom + delta.dy, t + minH, bounds.height);
    return _inside(Rect.fromLTRB(l, t, r, b), bounds);
  }

  final dirX = h.hasLeft ? -1.0 : 1.0;
  final dirY = h.hasTop ? -1.0 : 1.0;
  final ax = h.hasLeft ? start.right : start.left; // fixed x edge / corner
  final ay = h.hasTop ? start.bottom : start.top; // fixed y edge / corner

  if (h.isCorner) {
    final px = (h.hasLeft ? start.left : start.right) + delta.dx;
    final py = (h.hasTop ? start.top : start.bottom) + delta.dy;
    final w1 = (px - ax) * dirX;
    final h1 = (py - ay) * dirY;
    final room = math.min(
      dirX > 0 ? bounds.width - ax : ax,
      (dirY > 0 ? bounds.height - ay : ay) * ratio,
    );
    final w = _clamp(math.max(w1, h1 * ratio), minW, room);
    final hh = w / ratio;
    final x2 = ax + dirX * w;
    final y2 = ay + dirY * hh;
    return _inside(
      Rect.fromLTRB(math.min(ax, x2), math.min(ay, y2), math.max(ax, x2), math.max(ay, y2)),
      bounds,
    );
  }

  if (h.hasLeft || h.hasRight) {
    // Left / right side: width follows the finger, height follows the ratio.
    final px = (h.hasLeft ? start.left : start.right) + delta.dx;
    final room = math.min(dirX > 0 ? bounds.width - ax : ax, bounds.height * ratio);
    final w = _clamp((px - ax) * dirX, minW, room);
    final hh = w / ratio;
    final top = _clamp(start.center.dy - hh / 2, 0, bounds.height - hh);
    final x2 = ax + dirX * w;
    return _inside(Rect.fromLTRB(math.min(ax, x2), top, math.max(ax, x2), top + hh), bounds);
  }

  // Top / bottom side: height follows the finger, width follows the ratio.
  final py = (h.hasTop ? start.top : start.bottom) + delta.dy;
  final room = math.min(dirY > 0 ? bounds.height - ay : ay, bounds.width / ratio);
  final hh = _clamp((py - ay) * dirY, minH, room);
  final w = hh * ratio;
  final left = _clamp(start.center.dx - w / 2, 0, bounds.width - w);
  final y2 = ay + dirY * hh;
  return _inside(Rect.fromLTRB(left, math.min(ay, y2), left + w, math.max(ay, y2)), bounds);
}

/// Biggest box with width/height == [ratio] that fits [bounds], centred on
/// [center] (or the picture centre) and pushed back inside if needed.
Rect fitRatio(Size bounds, double ratio, {Offset? center}) {
  var w = bounds.width;
  var h = w / ratio;
  if (h > bounds.height) {
    h = bounds.height;
    w = h * ratio;
  }
  final cx = center?.dx ?? bounds.width / 2;
  final cy = center?.dy ?? bounds.height / 2;
  final l = _clamp(cx - w / 2, 0, bounds.width - w);
  final t = _clamp(cy - h / 2, 0, bounds.height - h);
  return Rect.fromLTWH(l, t, w, h);
}

// ───────────── rectangle transforms (all rectangles normalised 0..1) ─────────────

/// 90° clockwise turn of the picture: point (x, y) -> (1 - y, x).
Rect turnRectCw(Rect n) => Rect.fromLTRB(1 - n.bottom, n.left, 1 - n.top, n.right);

/// 90° counter-clockwise turn: point (x, y) -> (y, 1 - x).
Rect turnRectCcw(Rect n) => Rect.fromLTRB(n.top, 1 - n.right, n.bottom, 1 - n.left);

Rect flipRectH(Rect n) => Rect.fromLTRB(1 - n.right, n.top, 1 - n.left, n.bottom);
Rect flipRectV(Rect n) => Rect.fromLTRB(n.left, 1 - n.bottom, n.right, 1 - n.top);

/// Crop box as stored on the layer (relative to the SOURCE picture) -> the
/// box as the user sees it while editing: flips first, then [turns] x 90° cw.
Rect sourceToDisplay(Rect src, bool flipH, bool flipV, int turns) {
  var r = src;
  if (flipH) r = flipRectH(r);
  if (flipV) r = flipRectV(r);
  for (var i = 0; i < turns % 4; i++) {
    r = turnRectCw(r);
  }
  return r;
}

/// Inverse of [sourceToDisplay].
Rect displayToSource(Rect disp, bool flipH, bool flipV, int turns) {
  var r = disp;
  for (var i = 0; i < turns % 4; i++) {
    r = turnRectCcw(r);
  }
  if (flipV) r = flipRectV(r);
  if (flipH) r = flipRectH(r);
  return r;
}
