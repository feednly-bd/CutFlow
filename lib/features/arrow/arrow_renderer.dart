import 'dart:math' as math;
import 'dart:ui' show Canvas, Size;
import '../../core/interfaces/element_renderer.dart';
import '../../core/models/editor_element_model.dart';
import 'arrow_geometry.dart';
import 'arrow_kind.dart';
import 'arrow_paint.dart';

/// Draws an arrow layer (`ElementType.arrow`).
class ArrowRenderer extends ElementRenderer {
  const ArrowRenderer();

  @override
  Size measure(EditorElement e) => Size(math.max(e.w, 1.0), math.max(e.h, 1.0));

  @override
  void paint(Canvas canvas, EditorElement e, {required String assetsDir, required bool original}) {
    // "Compare with original" shows the plain photo: arrows are edits.
    if (original) return;
    paintArrow(canvas, e);
  }

  // Ovals, rectangles and the block arrows may be stretched freely; lines,
  // Circle and Square scale proportionally.
  @override
  bool supportsFreeResize(EditorElement e, int hx, int hy) => ArrowData.kindOf(e).freeResize;

  @override
  void applyFreeResize(EditorElement e, EditorElement start, FreeResize r) {
    if (r.hx != 0) e.w = math.max(ArrowGeometry.minSize, start.w * r.sx);
    if (r.hy != 0) e.h = math.max(ArrowGeometry.minSize, start.h * r.sy);
  }
}
