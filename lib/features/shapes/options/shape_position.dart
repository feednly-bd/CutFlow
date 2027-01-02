import 'package:flutter/material.dart';
import '../../../core/interfaces/editor_host.dart';
import '../../../core/interfaces/property_definition.dart';
import '../../../core/models/editor_element_model.dart';
import '../../../shared/widgets/common_options.dart';

/// Centre the shape horizontally / vertically on the canvas.
class ShapePosition extends PropertyDefinition {
  const ShapePosition();

  @override
  String get toolId => 'position';

  @override
  Widget? build(BuildContext context, EditorHost host, EditorElement element) =>
      CommonOptions.position(host, element);
}
