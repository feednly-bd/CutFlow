import 'draw_options.dart';
import '../../core/interfaces/canvas_tool.dart';
import '../../core/interfaces/editor_feature.dart';
import '../../core/interfaces/element_renderer.dart';
import '../../core/interfaces/property_definition.dart';
import '../../core/models/editor_element_model.dart';
import 'draw_renderer.dart';
import 'draw_tool.dart';

/// Drawing feature module (Brush tab > Brush, Pencil, Marker, Eraser, Brush Size,
/// Opacity, Color, Clear). Mask has its own module (`features/mask`).
///
/// Everything drawing does lives in this folder:
///
/// | File | Role |
/// |---|---|
/// | `draw_data.dart` | tools, strokes and the layer's data (`ext['draw']`) |
/// | `draw_settings.dart` | chosen tool, per-tool Size / Opacity, Color |
/// | `draw_render.dart` | THE stroke engine + render cache |
/// | `draw_renderer.dart` | draws a drawing layer (`ElementType.draw`) |
/// | `draw_session.dart` | the stroke being drawn + cursor |
/// | `draw_controller.dart` | target layer, commit stroke, Clear |
/// | `draw_tool.dart` | finger drawing on the canvas |
/// | `draw_panel.dart` | the panels (tool, size, opacity, colour) |
///
/// Colour is the app's ONE colour system (`shared/color`: PaintField, the
/// eyedropper); nothing here is a second picker.
class DrawModule extends EditorFeature {
  const DrawModule();

  @override
  String get id => 'draw';

  @override
  ElementType? get elementType => ElementType.draw;

  @override
  ElementRenderer? get renderer => const DrawRenderer();

  // Layer options (position, opacity, blend ...) are the shared common ones.
  @override
  List<PropertyDefinition> get options => [
        DrawOption('size', drawSizeBody),
        DrawOption('color', drawColorBody),
      ];

  @override
  List<CanvasTool> get canvasTools => DrawTools.all;
}
