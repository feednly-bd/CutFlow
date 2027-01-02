import '../../core/interfaces/editor_feature.dart';
import '../../core/interfaces/element_renderer.dart';
import '../../core/interfaces/property_definition.dart';
import '../../core/models/editor_element_model.dart';
import 'shape_panel.dart';
import 'shape_renderer.dart';

/// Shapes feature: registers the shape renderer and shape options.
class ShapeModule extends EditorFeature {
  const ShapeModule();

  @override
  String get id => 'shapes';

  @override
  ElementType? get elementType => ElementType.shape;

  @override
  ElementRenderer? get renderer => const ShapeRenderer();

  @override
  List<PropertyDefinition> get options => ShapePanel.options;
}
