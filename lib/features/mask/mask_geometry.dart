import 'dart:math' as math;
import 'dart:ui';
import '../../core/models/editor_element_model.dart';
import '../../core/utils/element_bounds.dart';

/// Pure maths for the Mask tool (no UI): where the mask sits on a layer and how
/// canvas touches map onto it.

/// Area the mask covers, in the layer's own unscaled coordinates (origin = the
/// layer's centre): the layer's visible box.
Rect maskBox(EditorElement e) => elementLocalBounds(e);

/// Canvas point -> the layer's own coordinates (undoes move, rotate, scale).
/// The mask lives in this space, so it follows the layer when it is moved,
/// scaled or rotated, and a brush lands exactly under the finger at any zoom.
Offset canvasToLocal(EditorElement e, Offset p) {
  final d = p - Offset(e.x, e.y);
  final cr = math.cos(-e.rotation), sr = math.sin(-e.rotation);
  final sc = e.scale == 0 ? 1.0 : e.scale;
  return Offset((d.dx * cr - d.dy * sr) / sc, (d.dx * sr + d.dy * cr) / sc);
}

/// The layer's own coordinates -> canvas point (inverse of [canvasToLocal]).
Offset localToCanvas(EditorElement e, Offset l) {
  final cr = math.cos(e.rotation), sr = math.sin(e.rotation);
  final dx = l.dx * e.scale, dy = l.dy * e.scale;
  return Offset(e.x + dx * cr - dy * sr, e.y + dx * sr + dy * cr);
}

/// Pixel size of a new mask picture for a layer box of [box]: up to
/// [maxSide] on the long side, never more than [maxZoom] pixels per unit.
Size maskPixelSize(Rect box, {double maxSide = 1024, double maxZoom = 4}) {
  final longest = math.max(box.width, box.height);
  if (longest <= 0) return const Size(1, 1);
  final k = math.min(maxSide / longest, maxZoom);
  return Size(math.max(1, (box.width * k).roundToDouble()), math.max(1, (box.height * k).roundToDouble()));
}
