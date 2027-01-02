import 'dart:math' as math;
import 'dart:ui' show Offset, Rect;
import '../models/editor_element_model.dart';
import '../interfaces/element_renderer.dart' show ElementRendererRegistry;
import '../services/render_service.dart' show elementSize;

/// Where an element sits on the canvas, as seen by Position / Relative Position.
enum PositionAnchor { left, hCenter, right, top, vCenter, bottom }

/// The element's visible box, unscaled, relative to its centre.
/// A text layer with a background box (or a Padding) includes it.
Rect elementLocalBounds(EditorElement e) {
  final content = ElementRendererRegistry.maybeOf(e.type)?.contentRect(e);
  if (content != null) return content;
  final s = elementSize(e);
  var r = Rect.fromLTRB(-s.width / 2, -s.height / 2, s.width / 2, s.height / 2);
  if (textPadActive(e)) {
    r = Rect.fromLTRB(r.left - e.padL, r.top - e.padT, r.right + e.padR, r.bottom + e.padB);
  }
  return r;
}

/// Bounding box of the element on the canvas (scale and rotation applied),
/// relative to the element's centre (x, y).
Rect elementCanvasExtent(EditorElement e) {
  final r = elementLocalBounds(e);
  final c = math.cos(e.rotation), s = math.sin(e.rotation);
  var minX = double.infinity, minY = double.infinity;
  var maxX = -double.infinity, maxY = -double.infinity;
  for (final p in [r.topLeft, r.topRight, r.bottomLeft, r.bottomRight]) {
    final dx = p.dx * e.scale, dy = p.dy * e.scale;
    final x = dx * c - dy * s;
    final y = dx * s + dy * c;
    minX = math.min(minX, x);
    maxX = math.max(maxX, x);
    minY = math.min(minY, y);
    maxY = math.max(maxY, y);
  }
  return Rect.fromLTRB(minX, minY, maxX, maxY);
}

/// New centre for [e] after aligning it to [a] on a canvas of [cw] x [ch].
/// The other axis is left untouched.
Offset alignedCenter(EditorElement e, PositionAnchor a, double cw, double ch) {
  final b = elementCanvasExtent(e);
  switch (a) {
    case PositionAnchor.left:
      return Offset(-b.left, e.y);
    case PositionAnchor.right:
      return Offset(cw - b.right, e.y);
    case PositionAnchor.hCenter:
      return Offset(cw / 2 - (b.left + b.right) / 2, e.y);
    case PositionAnchor.top:
      return Offset(e.x, -b.top);
    case PositionAnchor.bottom:
      return Offset(e.x, ch - b.bottom);
    case PositionAnchor.vCenter:
      return Offset(e.x, ch / 2 - (b.top + b.bottom) / 2);
  }
}
