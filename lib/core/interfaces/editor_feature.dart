import 'package:flutter/widgets.dart';
import '../models/editor_element_model.dart';
import 'canvas_tool.dart';
import 'editor_host.dart';
import 'element_extension.dart';
import 'element_renderer.dart';
import 'property_definition.dart';

/// A pluggable feature module (Shapes, Text, Images, Filters, ...).
///
/// The Editor only knows this interface; modules are connected through
/// `FeatureRegistry`.
abstract class EditorFeature {
  const EditorFeature();

  String get id;

  /// Element type this feature owns, or null for features without elements.
  ElementType? get elementType;

  /// Renderer for [elementType], or null.
  ElementRenderer? get renderer;

  /// Customisation options (one per toolbar tool).
  List<PropertyDefinition> get options;

  /// Options that win over the layer type's own option with the same tool id,
  /// for EVERY layer type (the layer-effects module uses this: Shadow, Inner
  /// Shadow, Emboss, Perspective, 3D Rotate, 3D Text, 3D Shadow).
  List<PropertyDefinition> get overrideOptions => const [];

  /// Touch tools active while one of this feature's panels is open.
  List<CanvasTool> get canvasTools => const [];

  /// Add-ons that change how existing layers are drawn (Mask ...).
  List<ElementExtension> get extensions => const [];

  /// true when an implemented option answers to [toolId].
  bool hasTool(String toolId) => options.any((o) => o.toolId == toolId && o.isImplemented);

  /// Panel body for [toolId], or null when this feature has none.
  Widget? buildPanel(BuildContext context, EditorHost host, EditorElement element, String toolId) {
    for (final o in options) {
      if (o.toolId == toolId && o.isImplemented) return o.build(context, host, element);
    }
    return null;
  }
}
