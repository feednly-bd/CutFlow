import 'package:flutter/material.dart';
import '../../../core/interfaces/editor_host.dart';
import '../../../core/interfaces/property_definition.dart';
import '../../../core/models/editor_element_model.dart';
import '../../../shared/widgets/common_options.dart';

/// Blend mode.
class ShapeBlend extends PropertyDefinition {
  const ShapeBlend();

  @override
  String get toolId => 'blend';

  @override
  Widget? build(BuildContext context, EditorHost host, EditorElement element) =>
      CommonOptions.blend(host, element);
}
