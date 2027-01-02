import 'dart:math' as math;
import 'dart:ui';
import '../../core/models/editor_element_model.dart';

/// Where the WHOLE source picture sits in the element's local space
/// (origin = element centre, before scale / rotation), taking crop into account.
Rect fullImageRect(EditorElement e) {
  final kx = (1 - e.cropL - e.cropR).clamp(0.05, 1.0).toDouble();
  final ky = (1 - e.cropT - e.cropB).clamp(0.05, 1.0).toDouble();
  final fw = e.w / kx;
  final fh = e.h / ky;
  return Rect.fromLTWH(-e.w / 2 - e.cropL * fw, -e.h / 2 - e.cropT * fh, fw, fh);
}

/// Canvas point -> normalised position (0..1) inside the whole source picture.
/// Undoes translate / rotation / scale / flip so edits land on the right pixel.
/// The result may fall outside 0..1 when the point is off the picture.
Offset canvasToImageNorm(EditorElement e, Offset p) {
  final d = p - Offset(e.x, e.y);
  final cr = math.cos(-e.rotation), sr = math.sin(-e.rotation);
  var lx = (d.dx * cr - d.dy * sr) / e.scale;
  var ly = (d.dx * sr + d.dy * cr) / e.scale;
  if (e.flipH) lx = -lx;
  if (e.flipV) ly = -ly;
  final full = fullImageRect(e);
  return Offset((lx - full.left) / full.width, (ly - full.top) / full.height);
}
