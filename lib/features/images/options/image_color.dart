import 'package:flutter/material.dart';
import '../../../core/interfaces/editor_host.dart';
import '../../../core/interfaces/property_definition.dart';
import '../../../core/models/editor_element_model.dart';
import '../../../core/services/render_service.dart';
import '../../../shared/color/paint_field.dart';
import '../../../shared/color/paint_slot.dart';
import '../../../shared/color/paint_value.dart';
import '../../../shared/widgets/property_slider.dart';
import '../../../shared/icons/icons.dart';

/// "Color" tool of a picture (PIP) layer: hue, saturation, brightness,
/// contrast, temperature and a colour tint (solid or gradient), each slider with − / + buttons.
/// Order: the Color field (solid / gradient) and its Amount slider first, then the other sliders.
///
/// Uses the same element fields as "Color Filters" (`brightness`, `contrast`,
/// `saturation`, `temperature`) plus `hue`, `tintColor`, `tintAmt`; the drawing
/// is `adjustFilter` in `image_adjustment.dart`, so preview and export match.
class ImageColor extends PropertyDefinition {
  const ImageColor();

  @override
  String get toolId => 'color';

  @override
  Widget? build(BuildContext context, EditorHost host, EditorElement element) {
    final e = element;
    String pct(double v) => '${(v * 100).round()}%';
    final origTint = e.tintColor;
    final origAmt = e.tintAmt;
    final origGrad = e.gradients['tint']?.copy();
    const slot = PaintSlot.imageTint;

    PropertySlider adj(String label, double value, double min, double max, double step,
            void Function(double) onSet, String Function(double) fmt) =>
        PropertySlider(
          host: host,
          stepButtons: true,
          label: label,
          value: value,
          min: min,
          max: max,
          step: step,
          onSet: onSet,
          fmt: fmt,
        );

    return PaintField(
          host: host,
          standalone: true,
          value: slot.read(e),
          aspect: _aspect(e),
          allowGradient: true,
          apply: (v) {
            slot.write(e, v);
            // make a newly picked colour / gradient visible straight away
            if (e.tintAmt <= 0) e.tintAmt = 0.5;
          },
          restore: () {
            e.tintColor = origTint;
            e.tintAmt = origAmt;
            if (origGrad == null) {
              e.gradients.remove(slot.key);
            } else {
              e.gradients[slot.key] = origGrad.copy();
            }
          },
          below: [
        adj('Color Amount', e.tintAmt, 0, 1, 0.01, (v) => e.tintAmt = v, pct),
        const SizedBox(height: 4),
        adj('Hue', e.hue, -180, 180, 1, (v) => e.hue = v, (v) => '${v.round()}°'),
        adj('Saturation', e.saturation, -1, 1, 0.01, (v) => e.saturation = v, pct),
        adj('Brightness', e.brightness, -1, 1, 0.01, (v) => e.brightness = v, pct),
        adj('Contrast', e.contrast, -1, 1, 0.01, (v) => e.contrast = v, pct),
        adj('Temperature', e.temperature, -1, 1, 0.01, (v) => e.temperature = v, pct),
        Align(
          alignment: Alignment.centerLeft,
          child: TextButton.icon(
            onPressed: _isDefault(e)
                ? null
                : () {
                    host.checkpoint();
                    e.hue = 0;
                    e.saturation = 0;
                    e.brightness = 0;
                    e.contrast = 0;
                    e.temperature = 0;
                    e.tintAmt = 0;
                    host.changed();
                  },
            icon: const AppIcon(AppIcons.reset),
            label: const Text('Reset color'),
          ),
        ),
      ],
    );
  }

  static bool _isDefault(EditorElement e) =>
      e.hue == 0 &&
      e.saturation == 0 &&
      e.brightness == 0 &&
      e.contrast == 0 &&
      e.temperature == 0 &&
      e.tintAmt == 0;

  static double _aspect(EditorElement e) {
    final s = elementSize(e);
    return s.height <= 0 ? 1 : s.width / s.height;
  }
}
