import 'package:flutter/material.dart';
import '../../../core/interfaces/editor_host.dart';
import '../../../core/interfaces/property_definition.dart';
import '../../../core/models/editor_element_model.dart';
import '../../../shared/widgets/property_slider.dart';

/// Shape (fill) Opacity, 0–100%, slider with − / + buttons. It fades ONLY the
/// inside of the shape; the border keeps its own Stroke Opacity.
class ShapeOpacity extends PropertyDefinition {
  const ShapeOpacity();

  @override
  String get toolId => 'opacity';

  @override
  Widget? build(BuildContext context, EditorHost host, EditorElement element) => PropertySlider(
        host: host,
        stepButtons: true,
        label: 'opacity',
        value: (element.fillOp * 100).clamp(0.0, 100.0).toDouble(),
        min: 0,
        max: 100,
        step: 1,
        onSet: (v) => element.fillOp = v / 100,
        fmt: (v) => '${v.round()}%',
      );
}
