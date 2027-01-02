import 'package:flutter/material.dart';
import '../../../core/interfaces/editor_host.dart';
import '../../../core/interfaces/property_definition.dart';
import '../../../core/models/editor_element_model.dart';
import '../shape_model.dart';
import '../shape_thumb.dart';

/// Switch the shape kind (rect, circle, triangle, star, heart, arrow ...).
class ShapeType extends PropertyDefinition {
  const ShapeType();

  @override
  String get toolId => 'shape';

  @override
  Widget? build(BuildContext context, EditorHost host, EditorElement element) {
    final cs = Theme.of(context).colorScheme;
    return Wrap(spacing: 8, runSpacing: 8, children: [
      for (final s in kShapeChoices)
        Tooltip(
          message: s.label,
          child: InkWell(
            borderRadius: BorderRadius.circular(10),
            onTap: () {
              host.checkpoint();
              element.shape = s.kind;
              host.changed();
            },
            child: Container(
              width: 54,
              height: 54,
              decoration: BoxDecoration(
                color: element.shape == s.kind ? cs.primaryContainer : cs.surface,
                borderRadius: BorderRadius.circular(10),
                border: Border.all(
                  color: element.shape == s.kind ? cs.primary : cs.outlineVariant,
                  width: element.shape == s.kind ? 1.6 : 0.6,
                ),
              ),
              child: Center(child: ShapeThumb(kind: s.kind, size: 34)),
            ),
          ),
        ),
    ]);
  }
}
