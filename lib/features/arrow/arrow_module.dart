import '../../core/interfaces/canvas_tool.dart';
import '../../core/interfaces/editor_feature.dart';
import '../../core/interfaces/element_renderer.dart';
import '../../core/interfaces/property_definition.dart';
import '../../core/models/editor_element_model.dart';
import 'arrow_renderer.dart';
import 'arrow_tool.dart';

/// Arrow feature module (Elements tab > Arrow).
///
/// | File | Role |
/// |---|---|
/// | `arrow_kind.dart` | the 20 arrows / shapes and the draft's data (`ext['arrow']`) |
/// | `arrow_settings.dart` | chosen kind / thickness for the next arrow, and the draft being set |
/// | `arrow_geometry.dart` | measurements, drag -> position / size / rotation, kind change |
/// | `arrow_paint.dart` | THE arrow drawing code (draft, baking, previews) |
/// | `arrow_renderer.dart` | plugs the drawing into the layer system (draft baking, old projects) |
/// | `arrow_tool.dart` | finger drawing on the canvas |
/// | `arrow_panel.dart` | the Arrow panel used until Apply |
///
/// Until Apply the arrow is a draft with this feature's own panel. After Apply it
/// is a normal PICTURE layer: it has NO toolbar of its own and uses exactly the
/// editing options of an imported picture (PIP).
class ArrowModule extends EditorFeature {
  const ArrowModule();

  @override
  String get id => 'arrow';

  @override
  ElementType? get elementType => ElementType.arrow;

  @override
  ElementRenderer? get renderer => const ArrowRenderer();

  // No options: an applied arrow is a picture layer.
  @override
  List<PropertyDefinition> get options => const [];

  @override
  List<CanvasTool> get canvasTools => ArrowTools.all;
}

/// Canvas tools owned by the arrow feature.
class ArrowTools {
  ArrowTools._();
  static final List<CanvasTool> all = [ArrowCanvasTool()];
}
