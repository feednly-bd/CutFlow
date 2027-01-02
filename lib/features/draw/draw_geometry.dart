import 'dart:math' as math;
import 'dart:ui' show Offset;
import '../../core/models/editor_element_model.dart';

/// Canvas point -> the layer's own coordinates (undoes move, rotate, scale), so
/// a stroke lands exactly under the finger at any layer position / zoom.
Offset drawCanvasToLocal(EditorElement e, Offset p) {
  final d = p - Offset(e.x, e.y);
  final cr = math.cos(-e.rotation), sr = math.sin(-e.rotation);
  final sc = e.scale == 0 ? 1.0 : e.scale;
  return Offset((d.dx * cr - d.dy * sr) / sc, (d.dx * sr + d.dy * cr) / sc);
}
