import 'dart:math' as math;
import 'package:flutter/material.dart';
import '../../core/interfaces/canvas_tool.dart';
import '../../core/interfaces/editor_host.dart';
import '../../core/models/editor_element_model.dart';
import 'mask_brush.dart';
import 'mask_controller.dart';
import 'mask_geometry.dart';
import 'mask_session.dart';
import '../../app/theme/colors.dart';

/// Finger-painted Mask: while the Mask panel (Brush tab) is open and a layer is
/// selected, dragging on the canvas paints the mask of THAT layer with the
/// Soft Round brush.
///
/// While the panel is open the tool owns the whole canvas: other layers and
/// editor objects cannot be selected, moved, resized or rotated (the gesture
/// layer ignores them). Nothing is stored for that, so closing the panel
/// brings back exactly the previous state.
class MaskCanvasTool extends CanvasTool {
  /// The Mask lives only in the Brush tab.
  MaskCanvasTool();

  Offset? _last; // last point added to the stroke (canvas coords)
  Offset? _raw; // where the finger is right now

  @override
  String get toolId => 'mask';

  @override
  String? get tabId => 'brush';

  // Undo / Redo / Layers stay usable while masking; the canvas itself is
  // locked by the tool owning every touch (see EditorGestures).
  @override
  bool get locksCanvas => false;

  @override
  bool isActive(EditorElement e) => true;

  @override
  void onStart(EditorHost host, EditorElement e, Offset point, double viewScale) {
    if (!MaskController.canPaint(e)) return; // locked layer / mask switched off
    final s = MaskSessions.of(e.id);
    final stroke = MaskController.newStroke(e)..pts.add(canvasToLocal(e, point));
    s.live = stroke;
    s.cursor = point;
    s.cursorR = MaskBrushSettings.size / 2;
    s.cursorHardness = MaskBrushSettings.hardness;
    _last = point;
    _raw = point;
    host.changed();
  }

  @override
  void onUpdate(EditorHost host, EditorElement e, Offset point, double viewScale) {
    final s = MaskSessions.peek(e.id);
    final live = s?.live;
    if (s == null || live == null) return;
    _raw = point;
    final step = math.max(1.0, MaskBrushSettings.size * 0.04);
    if (_last == null || (point - _last!).distance >= step) {
      live.pts.add(canvasToLocal(e, point));
      _last = point;
    }
    s.cursor = point;
    host.changed();
  }

  @override
  void onEnd(EditorHost host, EditorElement e) {
    final s = MaskSessions.peek(e.id);
    if (s == null) return;
    final live = s.live;
    // The last sampled point can trail the finger: add the exact lift-off point.
    final raw = _raw;
    if (live != null && raw != null) {
      final l = canvasToLocal(e, raw);
      if (live.pts.isEmpty || live.pts.last != l) live.pts.add(l);
    }
    if (live != null) s.pending.add(live);
    s.live = null;
    s.cursor = null;
    _last = null;
    _raw = null;
    host.changed();
    MaskController.flush(host, e.id);
  }

  @override
  void paintOverlay(Canvas canvas, double scale) {
    // Size slider being dragged: show the brush circle on the canvas.
    if (MaskEditState.open && MaskEditState.sizePreview) {
      final c = MaskEditState.sizePreviewCenter * scale;
      final r = MaskBrushSettings.size / 2 * scale;
      canvas.drawCircle(c, r, Paint()..color = AppColors.selectionFill);
      canvas.drawCircle(c, r, Paint()
        ..style = PaintingStyle.stroke
        ..strokeWidth = 3
        ..color = AppColors.scrim);
      canvas.drawCircle(c, r, Paint()
        ..style = PaintingStyle.stroke
        ..strokeWidth = 1.5
        ..color = Colors.white);
      if (MaskBrushSettings.hardness > 0.02) {
        canvas.drawCircle(c, r * MaskBrushSettings.hardness, Paint()
          ..style = PaintingStyle.stroke
          ..strokeWidth = 1
          ..color = AppColors.white80);
      }
    }
    for (final entry in MaskSessions.all) {
      final s = entry.value;
      final p = s.cursor;
      if (p == null) continue;
      final c = p * scale;
      final r = s.cursorR * scale;
      final dark = Paint()
        ..style = PaintingStyle.stroke
        ..strokeWidth = 3
        ..color = AppColors.scrim;
      final light = Paint()
        ..style = PaintingStyle.stroke
        ..strokeWidth = 1.5
        ..color = Colors.white;
      canvas.drawCircle(c, r, dark);
      canvas.drawCircle(c, r, light);
      // Inner ring: where the full effect ends (hardness).
      if (s.cursorHardness > 0.02) {
        canvas.drawCircle(c, r * s.cursorHardness, Paint()
          ..style = PaintingStyle.stroke
          ..strokeWidth = 1
          ..color = AppColors.white80);
      }
    }
  }
}
