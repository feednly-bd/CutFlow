import 'package:flutter/material.dart';
import '../../core/interfaces/canvas_tool.dart';
import '../../core/interfaces/editor_host.dart';
import '../../core/models/editor_element_model.dart';
import 'draw_controller.dart';
import 'draw_data.dart';
import 'draw_geometry.dart';
import 'draw_session.dart';
import 'draw_settings.dart';
import '../../app/theme/colors.dart';

/// Finger drawing: while a Brush-tab panel (Brush, Pencil, Marker, Eraser, Brush
/// Size, Opacity, Color) is open, dragging on the canvas draws with the current
/// tool on a drawing layer.
///
/// The tool owns the whole canvas while it is open (nothing can be selected,
/// moved or resized by accident); closing the panel gives the canvas back.
/// One instance exists per toolbar id, but they all draw with the tool chosen by
/// `DrawSettings.toolForPanel(toolId)`.
class DrawCanvasTool extends CanvasTool {
  DrawCanvasTool(this.toolId);

  @override
  final String toolId;

  Offset? _last; // last point added to the stroke (canvas coords)
  Offset? _raw; // where the finger is right now
  String? _fresh; // layer created for the running stroke

  @override
  String? get tabId => 'brush';

  // Works without a selected layer: it picks / creates its own drawing layer.
  @override
  bool get needsSelection => false;

  @override
  bool isActive(EditorElement e) => true;

  DrawTool get _tool => DrawSettings.toolForPanel(toolId);

  @override
  EditorElement? resolveTarget(EditorHost host, EditorElement? selected) {
    final before = host.project.elements.length;
    final e = DrawController.target(host, selected, _tool);
    _fresh = (e != null && host.project.elements.length > before) ? e.id : null;
    return e;
  }

  @override
  void onStart(EditorHost host, EditorElement e, Offset point, double viewScale) {
    if (!DrawController.canDraw(e)) return;
    final tool = _tool;
    final sc = e.scale == 0 ? 1.0 : e.scale;
    final stroke = DrawStroke(
      tool: tool,
      color: DrawSettings.color,
      // Brush size is in canvas pixels, so it feels the same at any layer zoom.
      size: DrawSettings.sizeOf(tool) / sc,
      opacity: DrawSettings.opacityOf(tool),
    )..pts.add(drawCanvasToLocal(e, point));
    final s = DrawSessions.of(e.id);
    s
      ..live = stroke
      ..cursor = point
      ..cursorR = DrawSettings.sizeOf(tool) / 2
      ..cursorTool = tool;
    _last = point;
    _raw = point;
    host.changed();
  }

  @override
  void onUpdate(EditorHost host, EditorElement e, Offset point, double viewScale) {
    final s = DrawSessions.peek(e.id);
    final live = s?.live;
    if (s == null || live == null) return;
    _raw = point;
    if (_last == null || (point - _last!).distance >= DrawSettings.minStep(viewScale)) {
      live.pts.add(drawCanvasToLocal(e, point));
      _last = point;
    }
    s.cursor = point;
    host.changed();
  }

  @override
  void onEnd(EditorHost host, EditorElement e) {
    final s = DrawSessions.peek(e.id);
    final fresh = _fresh == e.id;
    _last = null;
    _fresh = null;
    final raw = _raw;
    _raw = null;
    if (s == null) return;
    final live = s.live;
    if (live != null && raw != null) {
      // The last sampled point can trail the finger: add the exact lift-off point.
      final l = drawCanvasToLocal(e, raw);
      if (live.pts.isEmpty || live.pts.last != l) live.pts.add(l);
    }
    // Finished stroke: first into the layer's data, then the live copy goes
    // away, so there is no frame where the stroke is missing.
    if (live != null) DrawController.commit(host, e, live, fresh: fresh && DrawData.strokeCount(e) == 0);
    DrawSessions.drop(e.id);
    host.changed();
  }

  @override
  void paintOverlay(Canvas canvas, double scale) {
    for (final entry in DrawSessions.all) {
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
      if (s.cursorTool == DrawTool.marker) {
        // Flat square tip: the cursor is a square.
        final rect = Rect.fromCenter(center: c, width: r * 2, height: r * 2);
        canvas.drawRect(rect, dark);
        canvas.drawRect(rect, light);
      } else {
        canvas.drawCircle(c, r, dark);
        canvas.drawCircle(c, r, light);
      }
    }
  }
}

/// Canvas tools owned by the draw feature (one per Brush-tab panel id).
class DrawTools {
  DrawTools._();
  static final List<CanvasTool> all = [for (final id in kDrawToolIds) DrawCanvasTool(id)];
}
