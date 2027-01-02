import 'package:flutter/material.dart';
import '../../../core/interfaces/editor_host.dart';
import '../../../core/interfaces/property_definition.dart';
import '../../../core/models/editor_element_model.dart';
import '../../../shared/widgets/common_options.dart';

/// Layer opacity.
class ImageOpacity extends PropertyDefinition {
  const ImageOpacity();

  @override
  String get toolId => 'opacity';

  @override
  Widget? build(BuildContext context, EditorHost host, EditorElement element) =>
      CommonOptions.opacity(host, element);
}
