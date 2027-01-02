import 'dart:math' as math;
import 'package:flutter/material.dart';
import '../../../core/interfaces/editor_host.dart';
import '../../../core/interfaces/property_definition.dart';
import '../../../core/models/editor_element_model.dart';
import '../../../core/services/render_service.dart' show elementSize;
import '../../../shared/widgets/property_slider.dart';

/// Smallest / largest value of the single "Font Size" slider (1 – 200).
const double kFontSizeMin = 1;
const double kFontSizeMax = 200;

/// Sets [e]'s font size so that the layer's TOP-LEFT corner stays exactly
/// where it is: the text only grows towards the bottom-right (and shrinks back
/// towards the top-left). Works with rotation and layer scale, because the
/// corner is followed in canvas coordinates.
void setFontSizeKeepingTopLeft(EditorElement e, double v) {
  final before = elementSize(e);
  e.fontSize = v;
  final after = elementSize(e);
  final k = e.scale > 0 ? e.scale : 1.0;
  // Growth of the box (in canvas pixels), measured from the top-left corner.
  final dx = (after.width - before.width) * k / 2;
  final dy = (after.height - before.height) * k / 2;
  final c = math.cos(e.rotation), s = math.sin(e.rotation);
  e.x += dx * c - dy * s;
  e.y += dx * s + dy * c;
}

/// The one Font Size slider of a text layer (no separate size / scale slider).
class TextSize extends PropertyDefinition {
  const TextSize();

  @override
  String get toolId => 'size';

  @override
  Widget? build(BuildContext context, EditorHost host, EditorElement element) {
    return PropertySlider(
      host: host,
      label: 'Font Size',
      value: element.fontSize.clamp(kFontSizeMin, kFontSizeMax).toDouble(),
      min: kFontSizeMin,
      max: kFontSizeMax,
      onSet: (v) => setFontSizeKeepingTopLeft(element, v),
      fmt: (v) => v.round().toString(),
    );
  }
}
