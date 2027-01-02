import 'dart:math' as math;
import 'package:flutter/material.dart';
import '../../../core/interfaces/editor_host.dart';
import '../../../core/interfaces/property_definition.dart';
import '../../../core/models/editor_element_model.dart';
import '../../../shared/widgets/property_slider.dart';
import '../../../shared/icons/icons.dart';

/// Curve of a text layer, stored in `ext['curve'] = {a: -100..100}`.
///
/// 0 = straight (nothing stored). Positive = arch (the middle is higher, the
/// ends fall), negative = valley. 100 bends the text over 270 degrees.
/// The drawing itself is in `text_renderer.dart` (`_paintBent`).
class TextCurve {
  TextCurve._();

  static const String key = 'curve';

  /// Arc angle at |amount| = 100.
  static const double maxAngle = math.pi * 1.5;

  static double amount(EditorElement e) {
    final v = e.ext[key];
    if (v is! Map) return 0;
    final a = (v['a'] as num?)?.toDouble() ?? 0;
    return a.clamp(-100.0, 100.0).toDouble();
  }

  static void set(EditorElement e, double a) {
    final v = a.clamp(-100.0, 100.0).toDouble();
    if (v == 0) {
      e.ext.remove(key);
    } else {
      e.ext[key] = {'a': v};
    }
  }

  /// Signed arc angle (radians) of the text line for [amount].
  static double theta(double amount) => amount / 100 * maxAngle;

  /// Signed height of the arc over a line of width [w]: how far the ends are
  /// below (+) / above (-) the middle.
  static double sagitta(double w, double amount) {
    if (amount == 0) return 0;
    final t = theta(amount);
    return (w / t) * (1 - math.cos(t / 2));
  }
}

/// Curve option: bend the text along an arc (arch / valley).
class TextCurveOption extends PropertyDefinition {
  const TextCurveOption();

  @override
  String get toolId => 'curve';

  @override
  Widget? build(BuildContext context, EditorHost host, EditorElement element) {
    final a = TextCurve.amount(element);

    Widget preset(String label, double value) => Padding(
          padding: const EdgeInsets.only(right: 8),
          child: ChoiceChip(
            label: Text(label),
            selected: a == value,
            onSelected: (_) {
              host.checkpoint();
              TextCurve.set(element, value);
              host.changed();
            },
          ),
        );

    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Row(
          children: [
            Expanded(
              child: SingleChildScrollView(
                scrollDirection: Axis.horizontal,
                child: Row(children: [
                  preset('Straight', 0),
                  preset('Arch', 50),
                  preset('Valley', -50),
                  preset('Circle', 100),
                ]),
              ),
            ),
            TextButton.icon(
              onPressed: a == 0
                  ? null
                  : () {
                      host.checkpoint();
                      TextCurve.set(element, 0);
                      host.changed();
                    },
              icon: const AppIcon(AppIcons.reset),
              label: const Text('Reset'),
            ),
          ],
        ),
        PropertySlider(
          host: host,
          stepButtons: true,
          label: 'Curve',
          value: a,
          min: -100,
          max: 100,
          onSet: (v) => TextCurve.set(element, v.roundToDouble()),
          fmt: (v) => v.round() == 0 ? 'Straight' : (v > 0 ? 'Arch ${v.round()}' : 'Valley ${(-v).round()}'),
        ),
      ],
    );
  }
}
