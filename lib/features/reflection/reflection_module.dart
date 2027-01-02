import 'dart:math' as math;
import 'dart:ui' show BlendMode, Canvas, Color, Gradient, ImageFilter, Offset, Paint, Rect, TileMode;
import 'package:flutter/material.dart' hide Gradient;
import '../../core/interfaces/editor_feature.dart';
import '../../core/interfaces/editor_host.dart';
import '../../core/interfaces/element_extension.dart';
import '../../core/interfaces/element_renderer.dart';
import '../../core/interfaces/property_definition.dart';
import '../../core/models/editor_element_model.dart';
import '../../core/utils/element_bounds.dart';
import '../../shared/widgets/property_slider.dart';
import 'reflection_data.dart';
import '../../shared/icons/icons.dart';
import '../../app/theme/colors.dart';

/// Reflection (Text toolbar > Reflection): a mirrored, fading copy of the layer
/// under (or above) it, like a glossy floor.
///
/// Non-destructive: the data is `ext['reflection']`, the copy is drawn by an
/// [ElementExtension], so canvas, thumbnails, Merge and Export agree. It works
/// on every layer type; the layer's own pixels are never changed.
///
/// | Part | Role |
/// |---|---|
/// | `reflection_data.dart` | the saved values |
/// | this file | the drawing ([ReflectionExtension]) and the panel ([ReflectionOption]) |
class ReflectionModule extends EditorFeature {
  const ReflectionModule();

  @override
  String get id => 'reflection';

  @override
  ElementType? get elementType => null;

  @override
  ElementRenderer? get renderer => null;

  @override
  List<PropertyDefinition> get options => const [];

  @override
  List<PropertyDefinition> get overrideOptions => const [ReflectionOption()];

  @override
  List<ElementExtension> get extensions => const [ReflectionExtension()];
}

class ReflectionExtension extends ElementExtension {
  const ReflectionExtension();

  @override
  String get id => ReflectionData.key;

  @override
  double margin(EditorElement e) {
    final r = ReflectionData.of(e);
    if (!r.on) return 0;
    return math.max(0.0, r.gap) + elementLocalBounds(e).height * r.length + r.blur * 3;
  }

  @override
  bool paintElement(
    Canvas canvas,
    EditorElement e, {
    required String assetsDir,
    required bool original,
    required VoidCallback paint,
  }) {
    if (original) return false; // "compare with original" shows the plain layer
    final r = ReflectionData.of(e);
    if (!r.on) return false;

    paint(); // the layer itself

    final box = elementLocalBounds(e);
    // what the layer draws around its box (outline, blur, shadows)
    final side = e.strokeW + e.blur * 3 + e.shadowBlur * 2 + 8;
    final dir = r.below ? 1.0 : -1.0;
    final edge = r.below ? box.bottom : box.top;
    final y0 = edge + dir * r.gap; // where the reflection starts
    final y1 = y0 + dir * box.height * r.length; // where it has faded out
    final region = Rect.fromLTRB(box.left - side, math.min(y0, y1), box.right + side, math.max(y0, y1));

    final layerPaint = Paint();
    if (r.blur > 0) {
      layerPaint.imageFilter = ImageFilter.blur(sigmaX: r.blur, sigmaY: r.blur, tileMode: TileMode.decal);
    }
    canvas.saveLayer(region.inflate(r.blur * 3 + 1), layerPaint);
    canvas.save();
    canvas.clipRect(region);
    // mirror around the layer's edge: a point d inside the layer lands d + gap outside it
    canvas.translate(0, 2 * edge + dir * r.gap);
    canvas.scale(1, -1);
    paint();
    canvas.restore(); // mirror + clip
    // fade: full strength at the layer, nothing at the far end
    canvas.drawRect(
      region,
      Paint()
        ..blendMode = BlendMode.dstIn
        ..shader = Gradient.linear(
          Offset(0, y0),
          Offset(0, y1),
          [Color.fromRGBO(255, 255, 255, r.opacity), AppColors.whiteClear],
        ),
    );
    canvas.restore(); // layer
    return true;
  }
}

/// Reflection panel: On / Off + Reset, Below / Above, Distance, Opacity,
/// Length, Blur. Any change switches the reflection on.
class ReflectionOption extends PropertyDefinition {
  const ReflectionOption();

  @override
  String get toolId => 'reflection';

  @override
  Widget? build(BuildContext context, EditorHost host, EditorElement e) {
    final r = ReflectionData.of(e);

    void commit() {
      r.on = true;
      r.write(e);
    }

    Widget slider(String label, double v, double min, double max, void Function(double) set,
            {String unit = ''}) =>
        PropertySlider(
          host: host,
          stepButtons: true,
          label: label,
          value: v,
          min: min,
          max: max,
          onSet: (x) {
            set(x);
            commit();
          },
          fmt: (x) => '${x.round()}$unit',
        );

    Widget dirChip(String label, bool below) => Padding(
          padding: const EdgeInsets.only(right: 8),
          child: ChoiceChip(
            label: Text(label),
            selected: r.below == below,
            onSelected: (_) {
              host.checkpoint();
              r.below = below;
              commit();
              host.changed();
            },
          ),
        );

    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Row(
          children: [
            Switch(
              value: r.on,
              onChanged: (v) {
                host.checkpoint();
                r.on = v;
                r.write(e);
                host.changed();
              },
            ),
            const SizedBox(width: 4),
            Text(r.on ? 'Enabled' : 'Disabled', style: const TextStyle(fontSize: 13)),
            const Spacer(),
            TextButton.icon(
              onPressed: () {
                host.checkpoint();
                ReflectionData.clear(e);
                host.changed();
              },
              icon: const AppIcon(AppIcons.reset),
              label: const Text('Reset'),
            ),
          ],
        ),
        Row(children: [dirChip('Below', true), dirChip('Above', false)]),
        slider('Distance', r.gap, -40, 120, (v) => r.gap = v.roundToDouble()),
        slider('Opacity', r.opacity * 100, 0, 100, (v) => r.opacity = v / 100, unit: '%'),
        slider('Length', r.length * 100, 10, 100, (v) => r.length = v / 100, unit: '%'),
        slider('Blur', r.blur, 0, 30, (v) => r.blur = v.roundToDouble()),
      ],
    );
  }
}
