import '../../core/interfaces/canvas_tool.dart';
import '../../core/interfaces/editor_feature.dart';
import '../../core/interfaces/element_renderer.dart';
import '../../core/interfaces/property_definition.dart';
import '../../core/models/editor_element_model.dart';
import 'image_panel.dart';
import 'image_tools.dart';
import 'image_renderer.dart';

/// Images feature: registers the image renderer and image options.
class ImageModule extends EditorFeature {
  const ImageModule();

  @override
  String get id => 'images';

  @override
  ElementType? get elementType => ElementType.image;

  @override
  ElementRenderer? get renderer => const ImageRenderer();

  @override
  List<PropertyDefinition> get options => ImagePanel.options;

  @override
  List<CanvasTool> get canvasTools => ImageEditTools.all;
}
