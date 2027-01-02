import 'package:flutter/material.dart';
import '../../../core/interfaces/editor_host.dart';
import '../../../core/interfaces/property_definition.dart';
import '../../../core/models/editor_element_model.dart';
import '../../../shared/widgets/property_slider.dart';

/// Blur Radius: softens the whole shape (fill, picture, border, shadow).
/// Stored in the element's existing `blur` field.
class ShapeBlur extends PropertyDefinition {
  const ShapeBlur();

  @override
  String get toolId => 'blur';

  @override
  Widget? build(BuildContext context, EditorHost host, EditorElement element) => PropertySlider(
        host: host,
        stepButtons: true,
        label: 'blur radius',
        value: element.blur,
        min: 0,
        max: 50,
        step: 1,
        onSet: (v) => element.blur = v,
        fmt: (v) => v.round().toString(),
      );
}
