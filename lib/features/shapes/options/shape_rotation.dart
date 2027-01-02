import 'dart:math' as math;
import 'package:flutter/material.dart';
import '../../../core/interfaces/editor_host.dart';
import '../../../core/interfaces/property_definition.dart';
import '../../../core/models/editor_element_model.dart';
import '../../../shared/widgets/property_slider.dart';

/// Rotation in degrees.
class ShapeRotation extends PropertyDefinition {
  const ShapeRotation();

  @override
  String get toolId => 'rotate';

  @override
  Widget? build(BuildContext context, EditorHost host, EditorElement element) => PropertySlider(
        host: host,
        stepButtons: true,
        label: 'rotation',
        value: element.rotation * 180 / math.pi,
        min: -180,
        max: 180,
        step: 1,
        onSet: (v) => element.rotation = v * math.pi / 180,
        fmt: (v) => '${v.round()}°',
      );
}
