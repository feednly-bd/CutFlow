import 'package:flutter/material.dart';
import '../../../core/interfaces/editor_host.dart';
import '../../../core/interfaces/property_definition.dart';
import '../../../core/models/editor_element_model.dart';
import '../../../shared/color/paint_field.dart';
import '../../../shared/color/paint_slot.dart';
import '../../../shared/widgets/property_slider.dart';

/// Outline width + colour.
class TextStroke extends PropertyDefinition {
  const TextStroke();

  @override
  String get toolId => 'stroke';

  @override
  Widget? build(BuildContext context, EditorHost host, EditorElement element) {
    final slider = PropertySlider(
        host: host,
        label: 'Outline',
        value: element.strokeW,
        min: 0,
        max: 24,
        onSet: (v) => element.strokeW = v,
        fmt: (v) => v.toStringAsFixed(1),
      );
    if (element.strokeW <= 0) return slider;
    return PaintField.forElement(
        host: host, element: element, slot: PaintSlot.stroke, above: [slider]);
  }
}
