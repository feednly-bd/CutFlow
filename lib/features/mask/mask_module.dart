import '../../core/interfaces/canvas_tool.dart';
import '../../core/interfaces/editor_feature.dart';
import '../../core/interfaces/element_extension.dart';
import '../../core/interfaces/element_renderer.dart';
import '../../core/interfaces/property_definition.dart';
import '../../core/models/editor_element_model.dart';
import 'mask_render.dart';
import 'mask_tool.dart';

/// Mask feature module (Brush tab > Mask only).
///
/// Everything the Mask does lives in this folder, so its behaviour can be
/// changed by editing only these files:
///
/// | File | Role |
/// |---|---|
/// | `mask_data.dart` | the mask of a layer (`ext['mask']`: on, invert, picture, uniform value) |
/// | `mask_falloff.dart` | THE Soft Round falloff rule (one function for every dab) |
/// | `mask_brush.dart` | brush settings, dab engine, baking, live preview drawing |
/// | `mask_geometry.dart` | canvas <-> layer coordinates (zoom / pan / rotate safe) |
/// | `mask_session.dart` | live strokes, cursor, temporary editing state |
/// | `mask_controller.dart` | Paint / Erase bake, Black, White, Invert, On/Off, Reset |
/// | `mask_render.dart` | applies the mask when a layer is drawn (canvas, thumbnail, export) |
/// | `mask_tool.dart` | finger painting on the canvas |
/// | `mask_panel.dart` | the Mask panel (layers, eye, close, modes, sliders, preview) |
class MaskModule extends EditorFeature {
  const MaskModule();

  @override
  String get id => 'mask';

  // The mask belongs to no element type: it works on every layer.
  @override
  ElementType? get elementType => null;

  @override
  ElementRenderer? get renderer => null;

  @override
  List<PropertyDefinition> get options => const [];

  @override
  List<CanvasTool> get canvasTools => MaskTools.all;

  @override
  List<ElementExtension> get extensions => const [MaskExtension()];
}

/// Canvas tools owned by the mask feature.
class MaskTools {
  MaskTools._();
  static final List<CanvasTool> all = [MaskCanvasTool()];
}
