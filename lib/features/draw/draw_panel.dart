import 'dart:math' as math;
import 'package:flutter/material.dart';
import '../../core/interfaces/editor_host.dart';
import '../../core/models/editor_element_model.dart';
import '../../core/models/project_model.dart';
import '../../core/utils/snap_guides.dart';
import '../../shared/color/paint_field.dart';
import '../../shared/color/paint_value.dart';
import '../../shared/widgets/property_slider.dart';
import 'draw_controller.dart';
import 'draw_data.dart';
import 'draw_render.dart';
import 'draw_settings.dart';
import '../../app/theme/colors.dart';

/// Panels of the drawing tools (Brush tab). Each one controls ONE thing:
///
///  - Brush / Pencil / Marker / Eraser : which tool draws (look + where it paints)
///  - Brush Size                       : diameter of the current tool
///  - Opacity                          : strength of the current tool's strokes
///  - Color                            : colour of Brush / Pencil / Marker
///
/// All of them show the same live preview, drawn by the very engine that draws
/// on the canvas ([paintDrawStroke]). Changing a setting only changes the NEXT
/// stroke; strokes already on the canvas stay as they are.
class DrawPanel {
  DrawPanel._();


  /// Body of the Brush / Pencil / Marker / Eraser panels.
  static Widget toolBody({
    required EditorHost host,
    required DrawTool tool,
    required EditorElement? selected,
  }) {
    return Builder(builder: (context) {
      final cs = Theme.of(context).colorScheme;
      return Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            crossAxisAlignment: CrossAxisAlignment.center,
            children: [
              _Preview(tool: tool, width: 120, height: 56),
            ],
          ),
          const SizedBox(height: 4),
        ],
      );
    });
  }

  /// Body of the Brush Size panel.
  static Widget sizeBody() {
    return StatefulBuilder(builder: (context, set) {
      final t = DrawSettings.tool;
      return Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          _Preview(tool: t, width: double.infinity, height: 56),
          const SizedBox(height: 6),
          StepSlider(
            label: 'Brush Size (${DrawSettings.labelOf(t)})',
            value: DrawSettings.size,
            valueText: '${DrawSettings.size.round()} px',
            min: DrawSettings.minSize(t),
            max: DrawSettings.maxSize(t),
            onChanged: (v) => set(() => DrawSettings.setSize(t, v.roundToDouble())),
          ),
        ],
      );
    });
  }

  /// Body of the Opacity panel.
  static Widget opacityBody() {
    return StatefulBuilder(builder: (context, set) {
      final t = DrawSettings.tool;
      final erase = t == DrawTool.eraser;
      return Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          _Preview(tool: t, width: double.infinity, height: 56),
          const SizedBox(height: 6),
          StepSlider(
            label: erase ? 'Opacity — Eraser strength' : 'Opacity (${DrawSettings.labelOf(t)})',
            value: DrawSettings.opacity * 100,
            valueText: '${(DrawSettings.opacity * 100).round()}%',
            min: 1,
            max: 100,
            step: 5,
            onChanged: (v) => set(() => DrawSettings.setOpacity(t, v.roundToDouble() / 100)),
          ),
        ],
      );
    });
  }

  /// Body of the Color panel: the app's ONE colour system (solid colours only).
  static Widget colorBody(EditorHost host) {
    return StatefulBuilder(builder: (context, set) {
      final cs = Theme.of(context).colorScheme;
      final t = DrawSettings.tool;
      final orig = DrawSettings.color;
      return Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          // Colour changes are drawing settings, not edits of the picture, so
          // they must not add (empty) Undo steps.
          PaintField(
            host: NoUndoHost(host),
            value: PaintValue.solid(DrawSettings.color),
            allowGradient: false,
            apply: (v) => set(() => DrawSettings.setColor(v.solid ?? DrawSettings.color)),
            restore: () => set(() => DrawSettings.color = orig),
          ),
          const SizedBox(height: 6),
          _Preview(tool: t, width: double.infinity, height: 48),
          const SizedBox(height: 4),
          Text(
            t == DrawTool.eraser
                ? 'Eraser does not use color — color applies to Brush, Pencil and Marker'
                : 'Use Opacity to adjust transparency',
            style: TextStyle(fontSize: 12, color: cs.onSurfaceVariant),
          ),
        ],
      );
    });
  }
}

/// Live preview: a wave drawn with the real engine, current tool / size /
/// opacity / colour (the Eraser is shown cutting through a bar).
class _Preview extends StatelessWidget {
  const _Preview({required this.tool, required this.width, required this.height});
  final DrawTool tool;
  final double width, height;

  @override
  Widget build(BuildContext context) {
    final cs = Theme.of(context).colorScheme;
    final child = ClipRRect(
      borderRadius: BorderRadius.circular(8),
      child: SizedBox(
        width: width,
        height: height,
        child: CustomPaint(painter: _PreviewPainter(tool), size: Size(width, height)),
      ),
    );
    return DecoratedBox(
      decoration: BoxDecoration(
        border: Border.all(color: cs.outlineVariant, width: 0.8),
        borderRadius: BorderRadius.circular(8),
      ),
      child: child,
    );
  }
}

class _PreviewPainter extends CustomPainter {
  const _PreviewPainter(this.tool);
  final DrawTool tool;

  @override
  void paint(Canvas canvas, Size size) {
    if (size.width <= 0 || size.height <= 0) return;
    final rect = Offset.zero & size;
    canvas.save();
    canvas.clipRect(rect);
    // Checkerboard: transparency stays visible.
    const cell = 8.0;
    canvas.drawRect(rect, Paint()..color = AppColors.checkerLight);
    final dark = Paint()..color = AppColors.checkerDark;
    for (var y = 0; y * cell < size.height; y++) {
      for (var x = 0; x * cell < size.width; x++) {
        if ((x + y).isOdd) canvas.drawRect(Rect.fromLTWH(x * cell, y * cell, cell, cell), dark);
      }
    }
    canvas.saveLayer(rect, Paint());
    canvas.translate(size.width / 2, size.height / 2);
    if (tool == DrawTool.eraser) {
      canvas.drawRect(
        Rect.fromCenter(center: Offset.zero, width: size.width - 12, height: size.height - 12),
        Paint()..color = AppColors.blueGrey,
      );
    }
    final pts = <Offset>[];
    final half = math.max(4.0, size.width / 2 - 16);
    for (var i = 0; i <= 40; i++) {
      final k = i / 40;
      pts.add(Offset(-half + 2 * half * k, math.sin(k * math.pi * 2) * size.height * 0.2));
    }
    paintDrawStroke(
      canvas,
      DrawStroke(
        tool: tool,
        color: DrawSettings.color,
        size: math.min(DrawSettings.sizeOf(tool), size.height * 0.6),
        opacity: DrawSettings.opacityOf(tool),
        pts: pts,
      ),
    );
    canvas.restore();
    canvas.restore();
  }

  @override
  bool shouldRepaint(covariant _PreviewPainter old) => true;
}

/// The editor's host, except that it records no Undo steps: used for drawing
/// settings (brush / arrow colour), which are not edits of the picture.
class NoUndoHost implements EditorHost {
  NoUndoHost(this.h);
  final EditorHost h;

  @override
  Project get project => h.project;

  @override
  String get assets => h.assets;

  @override
  void checkpoint() {}

  @override
  void changed() => h.changed();

  @override
  void setCompare(bool v) => h.setCompare(v);

  @override
  void add(EditorElement e) => h.add(e);

  @override
  void closePanel() => h.closePanel();

  @override
  void showGuides(SnapGuides g) => h.showGuides(g);
}
