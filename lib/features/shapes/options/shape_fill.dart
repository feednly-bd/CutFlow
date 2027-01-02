import 'package:flutter/material.dart';
import '../../../core/interfaces/editor_host.dart';
import '../../../core/interfaces/property_definition.dart';
import '../../../core/models/editor_element_model.dart';
import '../../../shared/color/paint_field.dart';
import '../../../shared/color/paint_slot.dart';

/// Fill colour (solid or gradient) through the shared Color & Gradient editor.
class ShapeFill extends PropertyDefinition {
  const ShapeFill();

  @override
  String get toolId => 'color';

  @override
  Widget? build(BuildContext context, EditorHost host, EditorElement element) =>
      PaintField.forElement(host: host, element: element, slot: PaintSlot.shapeFill);
}
