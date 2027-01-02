import 'package:flutter/material.dart';
import '../../../core/interfaces/editor_host.dart';
import '../../../core/interfaces/property_definition.dart';
import '../../../core/models/editor_element_model.dart';
import '../../../shared/widgets/property_slider.dart';

/// Letter spacing.
class TextSpacing extends PropertyDefinition {
  const TextSpacing();

  @override
  String get toolId => 'spacing';

  @override
  Widget? build(BuildContext context, EditorHost host, EditorElement element) => PropertySlider(
        host: host,
        label: 'Letter Spacing',
        value: element.letterSpacing,
        min: -3,
        max: 30,
        onSet: (v) => element.letterSpacing = v,
        fmt: (v) => v.toStringAsFixed(1),
      );
}

/// Line height.
class TextLineSpacing extends PropertyDefinition {
  const TextLineSpacing();

  @override
  String get toolId => 'line_spacing';

  @override
  Widget? build(BuildContext context, EditorHost host, EditorElement element) => PropertySlider(
        host: host,
        label: 'Line Spacing',
        value: element.lineHeight,
        min: 0.8,
        max: 2.5,
        onSet: (v) => element.lineHeight = v,
      );
}
