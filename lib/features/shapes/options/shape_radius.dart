import 'dart:math' as math;
import 'package:flutter/material.dart';
import '../../../core/interfaces/editor_host.dart';
import '../../../core/interfaces/property_definition.dart';
import '../../../core/models/editor_element_model.dart';
import '../../../shared/widgets/option_tile.dart';
import '../../../shared/widgets/property_slider.dart';
import '../shape_renderer.dart';

/// Corner radius, shown as a percentage: 0% = sharp corners, 100% = the
/// largest rounding the shape's box allows. Works for rectangles, triangles
/// and stars (a circle has no corners). The element keeps storing pixels
/// (`radius`), so saved projects look exactly the same.
class ShapeRadius extends PropertyDefinition {
  const ShapeRadius();

  @override
  String get toolId => 'corner_radius';

  @override
  Widget? build(BuildContext context, EditorHost host, EditorElement element) {
    final e = element;
    if (!shapeHasCorners(e.shape)) {
      return const OptionHint('Radius does not apply to this shape (it has no straight corners)');
    }
    final maxPx = math.max(1.0, math.min(e.w, e.h) / 2);
    return PropertySlider(
      host: host,
      stepButtons: true,
      label: 'radius',
      value: (e.radius / maxPx * 100).clamp(0.0, 100.0).toDouble(),
      min: 0,
      max: 100,
      step: 1,
      onSet: (v) => e.radius = v / 100 * maxPx,
      fmt: (v) => '${v.round()}%',
    );
  }
}
