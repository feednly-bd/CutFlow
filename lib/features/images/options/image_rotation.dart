import 'dart:math' as math;
import 'package:flutter/material.dart';
import '../../../core/interfaces/editor_host.dart';
import '../../../core/interfaces/property_definition.dart';
import '../../../core/models/editor_element_model.dart';
import '../../../shared/widgets/common_options.dart';
import '../../../shared/icons/icons.dart';

/// Rotation slider (tool) + 90° rotate button (used by the crop panel).
class ImageRotation extends PropertyDefinition {
  const ImageRotation();

  @override
  String get toolId => 'rotate';

  @override
  Widget? build(BuildContext context, EditorHost host, EditorElement element) =>
      CommonOptions.rotation(host, element);

  static Widget rotate90Button(EditorHost host, EditorElement e) => IconButton(
        tooltip: 'Rotate',
        icon: const AppIcon(AppIcons.rotateRight),
        onPressed: () {
          host.checkpoint();
          e.rotation += math.pi / 2;
          host.changed();
        },
      );
}
