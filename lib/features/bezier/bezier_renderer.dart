import 'dart:math' as math;
import 'dart:ui' show Canvas, Size;
import '../../core/interfaces/element_renderer.dart';
import '../../core/models/editor_element_model.dart';
import '../../shared/resize/resize_target.dart';
import 'bezier_paint.dart';
import '../../core/utils/constants.dart';

/// Draws a bezier layer (`ElementType.bezier`).
class BezierRenderer extends ElementRenderer {
  const BezierRenderer();

  @override
  Size measure(EditorElement e) => Size(math.max(e.w, 1.0), math.max(e.h, 1.0));

  @override
  void paint(Canvas canvas, EditorElement e, {required String assetsDir, required bool original}) {
    // "Compare with original" shows the plain photo: drawings are edits.
    if (original) return;
    paintBezier(canvas, e);
  }
}

/// Size option of a bezier layer: scales it, ratio always kept (the path is a vector).
class BezierResizeTarget extends ResizeTarget {
  const BezierResizeTarget(this.e);
  final EditorElement e;

  double get _k => e.scale > 0 ? e.scale : 1.0;

  @override
  Size get size => Size(e.w * _k, e.h * _k);

  @override
  bool get independentAxes => false;

  @override
  void apply(Size s) {
    if (e.w <= 0) return;
    e.scale = (s.width / e.w).clamp(0.001, kMaxLayerZoom).toDouble();
  }
}
