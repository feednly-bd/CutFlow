import 'dart:ui' show Canvas, Rect, Size;
import '../../core/interfaces/element_renderer.dart';
import '../../core/models/editor_element_model.dart';
import 'draw_render.dart';

/// Draws a drawing layer (`ElementType.draw`). The layer is as large as the
/// canvas was when it was created; its strokes live in `ext['draw']`.
class DrawRenderer extends ElementRenderer {
  const DrawRenderer();

  @override
  Size measure(EditorElement e) => Size(e.w <= 0 ? 1 : e.w, e.h <= 0 ? 1 : e.h);

  /// Selection, touch and Merge use only the area the strokes cover.
  @override
  Rect? contentRect(EditorElement e) => DrawCache.contentBounds(e);

  @override
  void paint(Canvas canvas, EditorElement e, {required String assetsDir, required bool original}) {
    // "Compare with original" shows the plain photo: drawings are edits.
    if (original) return;
    paintDrawLayer(canvas, e);
  }
}
