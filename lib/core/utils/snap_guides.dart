import 'dart:math' as math;
import 'dart:ui' show Offset, Rect;

/// Alignment & positioning guides shown while a picture is moved.
///
/// Pure maths (no UI): given the box being dragged and the boxes it can align
/// to, it returns the small shift that makes an edge / centre line up, plus the
/// guide lines to draw.
class SnapGuides {
  const SnapGuides({this.vertical = const [], this.horizontal = const []});

  /// x positions of vertical guide lines / y positions of horizontal ones
  /// (canvas coordinates).
  final List<double> vertical, horizontal;

  bool get isEmpty => vertical.isEmpty && horizontal.isEmpty;
  static const SnapGuides none = SnapGuides();
}

class SnapResult {
  const SnapResult(this.shift, this.guides);

  /// Add this to the dragged box to land exactly on the guides.
  final Offset shift;
  final SnapGuides guides;
}

/// [box] = the dragged picture's bounds on the canvas. [canvas] = the canvas
/// rectangle (its edges and centre lines are always targets), [others] = bounds
/// of the other pictures. [threshold] is in canvas units (use a few screen
/// pixels divided by the view scale).
SnapResult snapBox(Rect box, Rect canvas, List<Rect> others, double threshold) {
  final xs = <double>[canvas.left, canvas.center.dx, canvas.right];
  final ys = <double>[canvas.top, canvas.center.dy, canvas.bottom];
  for (final o in others) {
    xs.addAll([o.left, o.center.dx, o.right]);
    ys.addAll([o.top, o.center.dy, o.bottom]);
  }
  final mine = [box.left, box.center.dx, box.right];
  final mineY = [box.top, box.center.dy, box.bottom];

  double? bestX, bestY;
  var dx = 0.0, dy = 0.0;
  var bx = threshold + 1, by = threshold + 1;
  for (final m in mine) {
    for (final t in xs) {
      final d = t - m;
      if (d.abs() <= threshold && d.abs() < bx) {
        bx = d.abs();
        dx = d;
        bestX = t;
      }
    }
  }
  for (final m in mineY) {
    for (final t in ys) {
      final d = t - m;
      if (d.abs() <= threshold && d.abs() < by) {
        by = d.abs();
        dy = d;
        bestY = t;
      }
    }
  }

  // Every target line that the shifted box now touches is drawn, so several
  // aligned edges show together.
  const eps = 0.01;
  final shifted = box.shift(Offset(dx, dy));
  final vertical = <double>{};
  final horizontal = <double>{};
  if (bestX != null) {
    for (final m in [shifted.left, shifted.center.dx, shifted.right]) {
      for (final t in xs) {
        if ((t - m).abs() <= eps) vertical.add(t);
      }
    }
  }
  if (bestY != null) {
    for (final m in [shifted.top, shifted.center.dy, shifted.bottom]) {
      for (final t in ys) {
        if ((t - m).abs() <= eps) horizontal.add(t);
      }
    }
  }
  return SnapResult(
    Offset(bestX == null ? 0 : dx, bestY == null ? 0 : dy),
    SnapGuides(vertical: vertical.toList()..sort(), horizontal: horizontal.toList()..sort()),
  );
}

/// Smallest distance in screen pixels at which a guide grabs the picture.
const double kSnapScreenPx = 6;

/// Threshold in canvas units for a view scale.
double snapThreshold(double viewScale) => kSnapScreenPx / math.max(viewScale, 1e-6);
