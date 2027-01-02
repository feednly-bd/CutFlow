import 'package:flutter/material.dart';
import '../../../core/interfaces/editor_host.dart';
import '../../../core/interfaces/property_definition.dart';
import '../../../core/models/editor_element_model.dart';
import '../../../shared/widgets/common_options.dart';

/// Size of the shape: the shared Resize panel (Maintain Ratio, Width, Height),
/// identical to the image / text / Ambient Mode size option.
class ShapeSize extends PropertyDefinition {
  const ShapeSize();

  @override
  String get toolId => 'size';

  @override
  Widget? build(BuildContext context, EditorHost host, EditorElement element) =>
      CommonOptions.scale(host, element);
}
