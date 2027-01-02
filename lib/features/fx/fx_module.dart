import '../../core/interfaces/editor_feature.dart';
import '../../core/interfaces/element_extension.dart';
import '../../core/interfaces/element_renderer.dart';
import '../../core/interfaces/property_definition.dart';
import '../../core/models/editor_element_model.dart';
import 'fx_panels.dart';
import 'fx_render.dart';

/// Layer effects (Text / Image / Shape toolbars): Shadow, Inner Shadow, Emboss,
/// Perspective, 3D Rotate, 3D Text, 3D Shadow.
///
/// The effects belong to no element type: they work on every layer, are
/// non-destructive (data in `ext['fx']`) and are drawn by an
/// [ElementExtension], so canvas, thumbnails, Merge and Export always agree.
///
/// | File | Role |
/// |---|---|
/// | `fx_math.dart` | pure maths: 4x4 matrices, corner-pin, rings, vectors (tested) |
/// | `fx_data.dart` | the 7 effects, `ext['fx']` storage, old-shadow migration |
/// | `fx_render.dart` | drawing (shadow, inner shadow, emboss, 3D text, 3D shadow, transforms) |
/// | `fx_panels.dart` | the 7 panels (Enable, Reset, `− slider +` rows, colour) |
class FxModule extends EditorFeature {
  const FxModule();

  @override
  String get id => 'fx';

  @override
  ElementType? get elementType => null;

  @override
  ElementRenderer? get renderer => null;

  @override
  List<PropertyDefinition> get options => const [];

  // Same panel for every layer type (replaces the old single Shadow slider).
  @override
  List<PropertyDefinition> get overrideOptions => FxOptions.all;

  @override
  List<ElementExtension> get extensions => const [FxExtension()];
}
