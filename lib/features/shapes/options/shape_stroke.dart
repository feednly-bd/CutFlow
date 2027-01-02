import 'package:flutter/material.dart';
import '../../../core/interfaces/editor_host.dart';
import '../../../core/interfaces/property_definition.dart';
import '../../../core/models/editor_element_model.dart';
import '../../../shared/color/paint_field.dart';
import '../../../shared/color/paint_slot.dart';
import '../../../shared/icons/icons.dart';
import '../../../shared/widgets/property_slider.dart';

/// Stroke Color: border colour.
class ShapeStroke extends PropertyDefinition {
  const ShapeStroke();

  @override
  String get toolId => 'stroke';

  @override
  Widget? build(BuildContext context, EditorHost host, EditorElement element) {
    // One Stroke panel (like a picture's): width, colour, opacity, remove.
    final e = element;
    return PaintField.forElement(
      host: host,
      element: e,
      slot: PaintSlot.stroke,
      above: [const ShapeStrokeWidth().build(context, host, e)!],
      below: [
        const ShapeStrokeOpacity().build(context, host, e)!,
        Align(
          alignment: Alignment.centerLeft,
          child: TextButton.icon(
            onPressed: e.strokeW > 0
                ? () {
                    host.checkpoint();
                    e.strokeW = 0;
                    host.changed();
                  }
                : null,
            icon: const AppIcon(AppIcons.block),
            label: const Text('Remove Stroke'),
          ),
        ),
      ],
    );
  }
}

/// Stroke Width: border thickness.
class ShapeStrokeWidth extends PropertyDefinition {
  const ShapeStrokeWidth();

  @override
  String get toolId => 'stroke_width';

  @override
  Widget? build(BuildContext context, EditorHost host, EditorElement element) => PropertySlider(
        host: host,
        stepButtons: true,
        label: 'stroke width',
        value: element.strokeW,
        min: 0,
        max: 40,
        step: 1,
        onSet: (v) => element.strokeW = v,
        fmt: (v) => v.round().toString(),
      );
}

/// Stroke Opacity: border transparency (0–100%), independent of the layer opacity.
class ShapeStrokeOpacity extends PropertyDefinition {
  const ShapeStrokeOpacity();

  @override
  String get toolId => 'stroke_opacity';

  @override
  Widget? build(BuildContext context, EditorHost host, EditorElement element) {
    return Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
      PropertySlider(
        host: host,
        stepButtons: true,
        label: 'stroke opacity',
        value: (element.strokeOp * 100).clamp(0.0, 100.0).toDouble(),
        min: 0,
        max: 100,
        step: 1,
        onSet: (v) => element.strokeOp = v / 100,
        fmt: (v) => '${v.round()}%',
      ),
    ]);
  }
}
