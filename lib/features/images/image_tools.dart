import 'dart:math' as math;
import 'package:flutter/material.dart';
import '../../core/interfaces/canvas_tool.dart';
import '../../core/interfaces/editor_host.dart';
import '../../core/models/editor_element_model.dart';
import 'erase_color_session.dart';
import 'erase_stroke.dart';
import 'image_controller.dart';
import 'image_geometry.dart';
import '../../app/theme/colors.dart';

/// Finger-drawn Eraser: while the "Eraser" panel is open, dragging over the
/// selected picture removes pixels (they become transparent).
class EraserCanvasTool extends CanvasTool {
  EraserCanvasTool();

  Offset? _last; // last point added to the stroke
  Offset? _raw; // where the finger is right now

  @override
  String get toolId => 'eraser';

  @override
  bool get locksCanvas => false;

  @override
  bool isActive(EditorElement e) => e.type == ElementType.image && !e.locked;

  EraseStroke _newStroke(EditorElement e) {
    final full = fullImageRect(e);
    // Brush size is in canvas pixels, so it feels the same at any layer zoom.
    // `aspect` keeps the brush a true circle even on a stretched picture.
    return EraseStroke(
      w: EraserSettings.size / e.scale / full.width,
      aspect: full.height / full.width,
      soft: EraserSettings.softness,
    );
  }

  @override
  void onStart(EditorHost host, EditorElement e, Offset point, double viewScale) {
    final s = EraserSessions.of(e.id);
    final stroke = _newStroke(e)..pts.add(canvasToImageNorm(e, point));
    s.live = stroke;
    s.cursor = point;
    s.cursorR = EraserSettings.size / 2;
    _last = point;
    _raw = point;
    host.changed();
  }

  @override
  void onUpdate(EditorHost host, EditorElement e, Offset point, double viewScale) {
    final s = EraserSessions.peek(e.id);
    final live = s?.live;
    if (s == null || live == null) return;
    _raw = point;
    final step = math.max(1.0, EraserSettings.size * 0.06);
    if (_last == null || (point - _last!).distance >= step) {
      live.pts.add(canvasToImageNorm(e, point));
      _last = point;
    }
    s.cursor = point;
    host.changed();
  }

  @override
  void onEnd(EditorHost host, EditorElement e) {
    final s = EraserSessions.peek(e.id);
    if (s == null) return;
    final live = s.live;
    // The last sampled point can trail the finger by a few pixels: add the
    // exact lift-off point so the erased part ends exactly under the cursor.
    final raw = _raw;
    if (live != null && raw != null) {
      final n = canvasToImageNorm(e, raw);
      if (live.pts.isEmpty || live.pts.last != n) live.pts.add(n);
    }
    if (live != null) s.pending.add(live);
    s.live = null;
    s.cursor = null;
    _last = null;
    _raw = null;
    host.changed();
    ImageController.flushErase(host, e.id);
  }

  @override
  void paintOverlay(Canvas canvas, double scale) {
    for (final entry in EraserSessions.all) {
      final s = entry.value;
      final p = s.cursor;
      if (p == null) continue;
      final c = p * scale;
      final r = s.cursorR * scale;
      canvas.drawCircle(c, r, Paint()
        ..style = PaintingStyle.stroke
        ..strokeWidth = 3
        ..color = AppColors.scrim);
      canvas.drawCircle(c, r, Paint()
        ..style = PaintingStyle.stroke
        ..strokeWidth = 1.5
        ..color = Colors.white);
    }
  }
}

/// Selective Color Eraser: while its panel is open the whole canvas is locked
/// and a touch on the picture picks THE colour to remove (the colour under the
/// finger, updated while dragging).
class ColorPickCanvasTool extends CanvasTool {
  const ColorPickCanvasTool();

  @override
  String get toolId => 'erase_color';

  @override
  bool get locksCanvas => true;

  @override
  bool isActive(EditorElement e) => e.type == ElementType.image && !e.locked;

  @override
  void onStart(EditorHost host, EditorElement e, Offset point, double viewScale) {
    ColorEraseSession.peek(e.id)?.pickFrom(e, point);
    host.changed();
  }

  @override
  void onUpdate(EditorHost host, EditorElement e, Offset point, double viewScale) {
    ColorEraseSession.peek(e.id)?.pickFrom(e, point);
    host.changed();
  }

  @override
  void onEnd(EditorHost host, EditorElement e) {
    ColorEraseSession.peek(e.id)?.endPick();
    host.changed();
  }

  @override
  void paintOverlay(Canvas canvas, double scale) {
    for (final entry in ColorEraseSession.all) {
      final s = entry.value;
      final m = s.marker;
      if (m == null) continue;
      final c = m * scale;
      final down = s.pickCursor != null;
      final r = down ? 20.0 : 16.0;
      final dark = Paint()
        ..style = PaintingStyle.stroke
        ..strokeWidth = 3.4
        ..color = AppColors.scrim;
      final light = Paint()
        ..style = PaintingStyle.stroke
        ..strokeWidth = 1.8
        ..color = Colors.white;
      // ring + cross hair: the Color Picker that sits on the layer
      for (final p in [dark, light]) {
        canvas.drawCircle(c, r, p);
        canvas.drawLine(c + Offset(-r - 6, 0), c + Offset(-r + 7, 0), p);
        canvas.drawLine(c + Offset(r - 7, 0), c + Offset(r + 6, 0), p);
        canvas.drawLine(c + Offset(0, -r - 6), c + Offset(0, -r + 7), p);
        canvas.drawLine(c + Offset(0, r - 7), c + Offset(0, r + 6), p);
      }
      // the colour under the picker (empty until one is picked)
      final col = s.color;
      final chip = Rect.fromCenter(center: c + Offset(0, -r - 22), width: 30, height: 20);
      final rr = RRect.fromRectAndRadius(chip, const Radius.circular(6));
      if (col != null) canvas.drawRRect(rr, Paint()..color = Color(col));
      canvas.drawRRect(rr, dark);
      canvas.drawRRect(rr, light);
      canvas.drawCircle(c, 2.5, Paint()..color = Colors.white);
      canvas.drawCircle(c, 1.2, Paint()..color = AppColors.black);
    }
  }
}

/// Canvas tools owned by the images feature.
class ImageEditTools {
  ImageEditTools._();
  static final List<CanvasTool> all = [EraserCanvasTool(), const ColorPickCanvasTool()];
}
