import '../../core/interfaces/editor_feature.dart';
import '../../core/interfaces/element_renderer.dart';
import '../../core/interfaces/property_definition.dart';
import '../../core/models/editor_element_model.dart';
import 'text_panel.dart';
import 'text_renderer.dart';

/// Text feature: registers the text renderer and text options.
class TextModule extends EditorFeature {
  const TextModule();

  @override
  String get id => 'text';

  @override
  ElementType? get elementType => ElementType.text;

  @override
  ElementRenderer? get renderer => const TextRenderer();

  @override
  List<PropertyDefinition> get options => TextPanel.options;
}
