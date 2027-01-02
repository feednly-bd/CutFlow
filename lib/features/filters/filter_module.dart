import '../../core/interfaces/editor_feature.dart';
import '../../core/interfaces/element_renderer.dart';
import '../../core/interfaces/property_definition.dart';
import '../../core/models/editor_element_model.dart';

/// Filters feature: presets and adjustment UI (see `filter_panel.dart`).
///
/// Filters act on image layers, so this module owns no element type and no
/// renderer; the colour matrix itself is applied by the image renderer.
class FilterModule extends EditorFeature {
  const FilterModule();

  @override
  String get id => 'filters';

  @override
  ElementType? get elementType => null;

  @override
  ElementRenderer? get renderer => null;

  @override
  List<PropertyDefinition> get options => const [];
}
