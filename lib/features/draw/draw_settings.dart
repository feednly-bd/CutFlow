import 'dart:math' as math;
import 'draw_data.dart';

/// Toolbar ids (Brush tab) that draw on the canvas while their panel is open:
/// the four tools themselves plus the three setting panels, so the finger keeps
/// drawing while Size / Opacity / Color is being adjusted.
const List<String> kDrawToolIds = ['brush', 'pencil', 'marker', 'eraser', 'brush_size', 'opacity', 'color'];

/// User-chosen drawing settings (kept while the app runs).
///
/// Size and Opacity are remembered PER TOOL, so a thin Pencil, a wide Marker
/// and a soft Brush each keep their own feel when the user switches between
/// them. Colour is shared (the Eraser ignores it).
class DrawSettings {
  DrawSettings._();

  /// The tool that draws when a setting panel (Size / Opacity / Color) is open.
  static DrawTool tool = DrawTool.brush;

  static final Map<DrawTool, double> _size = {
    DrawTool.brush: 24,
    DrawTool.pencil: 3,
    DrawTool.marker: 28,
    DrawTool.eraser: 30,
  };

  static final Map<DrawTool, double> _opacity = {
    DrawTool.brush: 1,
    DrawTool.pencil: 1,
    DrawTool.marker: 0.55,
    DrawTool.eraser: 1,
  };

  /// Opaque ARGB colour of Brush / Pencil / Marker.
  static int color = 0xFF000000;

  // Diameter limits in canvas pixels.
  static double minSize(DrawTool t) => t == DrawTool.pencil ? 1 : 2;

  static double maxSize(DrawTool t) {
    switch (t) {
      case DrawTool.brush:
        return 200;
      case DrawTool.pencil:
        return 30;
      case DrawTool.marker:
        return 120;
      case DrawTool.eraser:
        return 300;
    }
  }

  static double sizeOf(DrawTool t) => _size[t]!;

  static void setSize(DrawTool t, double v) =>
      _size[t] = v.clamp(minSize(t), maxSize(t)).toDouble();

  static double opacityOf(DrawTool t) => _opacity[t]!;

  static void setOpacity(DrawTool t, double v) => _opacity[t] = v.clamp(0.01, 1.0).toDouble();

  static double get size => sizeOf(tool);
  static double get opacity => opacityOf(tool);

  /// Forces an opaque colour: transparency is the Opacity setting's job.
  static void setColor(int argb) => color = 0xFF000000 | (argb & 0xFFFFFF);

  /// The tool a panel id draws with: the four tools draw as themselves, the
  /// setting panels (Size / Opacity / Color) use the last chosen tool.
  static DrawTool toolForPanel(String id) {
    switch (id) {
      case 'brush':
        return DrawTool.brush;
      case 'pencil':
        return DrawTool.pencil;
      case 'marker':
        return DrawTool.marker;
      case 'eraser':
        return DrawTool.eraser;
    }
    return tool;
  }

  /// Panel id -> tool, or null for the setting panels.
  static DrawTool? toolOfId(String id) {
    for (final t in DrawTool.values) {
      if (t.name == id) return t;
    }
    return null;
  }

  static String labelOf(DrawTool t) {
    switch (t) {
      case DrawTool.brush:
        return 'Brush';
      case DrawTool.pencil:
        return 'Pencil';
      case DrawTool.marker:
        return 'Marker';
      case DrawTool.eraser:
        return 'Eraser';
    }
  }

  /// Smallest distance (canvas units) between two stored points of a stroke.
  static double minStep(double viewScale) => math.max(0.5, 1.5 / (viewScale <= 0 ? 1 : viewScale));
}
