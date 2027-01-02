import 'dart:math' as math;
import 'dart:ui';
import '../../core/models/editor_element_model.dart';
import 'arrow_kind.dart';

/// All the measurements of the arrow shapes, in ONE place, so the drawing code
/// ([paintArrow]) and the drag code ([applyDrag]) can never disagree.
class ArrowGeometry {
  ArrowGeometry._();

  /// Smallest box side (canvas px) a layer may get.
  static const double minSize = 8;

  /// Width of the main line of a line kind for the chosen thickness [t].
  static double effWidth(ArrowKind k, double t) {
    switch (k) {
      case ArrowKind.thin:
        return math.max(2, t * 0.45);
      case ArrowKind.thick:
        return t * 1.7;
      case ArrowKind.highlight:
        return t * 2.6;
      case ArrowKind.marker:
        return math.max(2, t * 0.6);
      case ArrowKind.direction:
        return math.max(2, t * 0.75);
      default:
        return t;
    }
  }

  /// Length of the arrow head along the line (0 = no head).
  static double headLen(ArrowKind k, double t) {
    final ew = effWidth(k, t);
    switch (k) {
      case ArrowKind.line:
      case ArrowKind.pointer:
        return 0;
      case ArrowKind.highlight:
        return ew * 1.7;
      case ArrowKind.marker:
        return math.max(t * 2.2, 14);
      case ArrowKind.direction:
        return math.max(t * 1.8, 10);
      default:
        return math.max(ew * 3.0, 16);
    }
  }

  /// Half of the head's width (what sticks out sideways of the line).
  static double headHalf(ArrowKind k, double t) {
    final hl = headLen(k, t);
    final ew = effWidth(k, t);
    switch (k) {
      case ArrowKind.line:
        return ew / 2;
      case ArrowKind.highlight:
        return ew * 1.0;
      case ArrowKind.pointer:
        return math.max(t * 1.3, 7);
      case ArrowKind.marker:
        return math.max(hl * 0.45, markerDot(t) + 1);
      case ArrowKind.direction:
        return hl * 0.8;
      default:
        return hl * 0.62;
    }
  }

  /// Radius of the dot at the tail of a Marker.
  static double markerDot(double t) => math.max(effWidth(ArrowKind.marker, t) * 1.3, 6);

  /// Box height of a straight line kind.
  static double lineBoxHeight(ArrowKind k, double t) =>
      2 * math.max(headHalf(k, t), effWidth(k, t) / 2) + 4;

  /// Box height of a Curved Arrow of box width [len].
  static double curvedBoxHeight(double len, double t) =>
      math.max(len * 0.35, lineBoxHeight(ArrowKind.curved, t));

  /// Sets the position, size and rotation of [e] so that the arrow runs from
  /// [a] (finger down) to [b] (finger now). Both are canvas coordinates. Used
  /// on every move of the finger, so the arrow follows it live.
  static void applyDrag(EditorElement e, ArrowKind k, Offset a, Offset b) {
    if (k.isBox) {
      var end = b;
      if (k.keepsSquare) {
        final dx = b.dx - a.dx, dy = b.dy - a.dy;
        final s = math.max(dx.abs(), dy.abs());
        end = Offset(a.dx + (dx < 0 ? -s : s), a.dy + (dy < 0 ? -s : s));
      }
      final r = Rect.fromPoints(a, end);
      e
        ..x = r.center.dx
        ..y = r.center.dy
        ..w = math.max(r.width, 4)
        ..h = math.max(r.height, 4)
        ..rotation = 0;
      return;
    }
    final d = b - a;
    final len = math.max(d.distance, 2.0);
    final ang = math.atan2(d.dy, d.dx);
    final t = e.strokeW <= 0 ? 1.0 : e.strokeW;
    final mid = Offset((a.dx + b.dx) / 2, (a.dy + b.dy) / 2);
    e
      ..rotation = ang
      ..w = len;
    if (k == ArrowKind.curved) {
      // The chord runs along the bottom edge of the box, so the box holds the
      // whole arc: the layer's centre is half a box height "above" the chord.
      final h = curvedBoxHeight(len, t);
      e
        ..h = h
        ..x = mid.dx + h / 2 * math.sin(ang)
        ..y = mid.dy - h / 2 * math.cos(ang);
    } else {
      e
        ..h = lineBoxHeight(k, t)
        ..x = mid.dx
        ..y = mid.dy;
    }
  }

  /// The two points a line layer runs between (tail, tip), canvas coordinates.
  static (Offset, Offset) endpoints(EditorElement e) {
    final k = ArrowData.kindOf(e);
    final c = Offset(e.x, e.y);
    if (k.isBox) {
      return (Offset(e.x - e.w * e.scale / 2, e.y), Offset(e.x + e.w * e.scale / 2, e.y));
    }
    final ca = math.cos(e.rotation), sa = math.sin(e.rotation);
    final half = e.w * e.scale / 2;
    // The chord of a Curved Arrow runs along the bottom edge of its box.
    final down = k == ArrowKind.curved ? e.h * e.scale / 2 : 0.0;
    final mid = c + Offset(-down * sa, down * ca);
    final u = Offset(ca, sa);
    return (mid - u * half, mid + u * half);
  }

  /// Gives an existing layer another kind and / or thickness while keeping
  /// where it is: the tail and tip of a line stay, a box keeps its centre.
  static void reflow(EditorElement e, {ArrowKind? kind, double? thickness}) {
    final old = ArrowData.kindOf(e);
    final next = kind ?? old;
    final (a, b) = endpoints(e);
    final center = Offset(e.x, e.y);
    final boxW = e.w * e.scale, boxH = e.h * e.scale;
    // The layer may have been pinch-scaled: bake that into the line thickness
    // so nothing jumps, then the scale goes back to 1.
    e.strokeW = thickness ?? e.strokeW * e.scale;
    if (kind != null) ArrowData.setKind(e, next);
    e.scale = 1;
    if (next.isLine) {
      applyDrag(e, next, a, b);
    } else if (old.isBox) {
      // box -> box: same centre and size (Circle / Square become equal-sided)
      final w = next.keepsSquare ? math.max(boxW, boxH) : boxW;
      final h = next.keepsSquare ? w : boxH;
      e
        ..x = center.dx
        ..y = center.dy
        ..w = math.max(w, 4)
        ..h = math.max(h, 4)
        ..rotation = 0;
    } else {
      // line -> box: the box that holds the line, with some height when the
      // line is (nearly) flat
      var r = Rect.fromPoints(a, b);
      if (r.height < r.width * 0.3) {
        r = Rect.fromCenter(center: r.center, width: r.width, height: math.max(r.width * 0.5, 20));
      }
      applyDrag(e, next, r.topLeft, r.bottomRight);
    }
  }
}
