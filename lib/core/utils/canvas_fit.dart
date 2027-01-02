import 'dart:math' as math;
import '../models/project_model.dart';

/// Keeps the LAYOUT of the layers when the canvas changes size because a
/// background photo was added / replaced / re-cropped.
///
/// Before this, layers kept their raw canvas coordinates while the canvas
/// became the photo's size, so everything slid out of place (and canvas-sized
/// drawing layers no longer matched the canvas).
///
/// The whole composition is moved as ONE group, like a picture inside a frame:
/// it is scaled by a single factor (so no layer's size ratio, shape or
/// relative position changes) and stays centred. The factor is the largest one
/// that keeps every part of the old canvas inside the new canvas, so nothing is
/// pushed out of view. Only `x`, `y` and `scale` of each layer change; text,
/// strokes, shadows, masks and effects follow `scale`, so they stay in
/// proportion. Does nothing when the canvas size did not change.
///
/// Call it AFTER `p.cw` / `p.ch` were set; [oldW] / [oldH] are the sizes before.
/// No Undo step and no notify here: the caller records them.
void keepLayersInFrame(Project p, double oldW, double oldH) {
  final nw = p.cw, nh = p.ch;
  if (oldW <= 0 || oldH <= 0 || nw <= 0 || nh <= 0) return;
  if ((oldW - nw).abs() < 0.5 && (oldH - nh).abs() < 0.5) return;
  final k = math.min(nw / oldW, nh / oldH);
  final ox = oldW / 2, oy = oldH / 2, nx = nw / 2, ny = nh / 2;
  for (final e in p.elements) {
    e.x = nx + (e.x - ox) * k;
    e.y = ny + (e.y - oy) * k;
    e.scale = (e.scale > 0 ? e.scale : 1.0) * k;
  }
}
