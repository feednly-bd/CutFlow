import 'dart:ui' show Canvas, VoidCallback;
import 'package:flutter/widgets.dart';
import '../../core/interfaces/editor_feature.dart';
import '../../core/interfaces/editor_host.dart';
import '../../core/interfaces/element_extension.dart';
import '../../core/interfaces/element_renderer.dart';
import '../../core/interfaces/property_definition.dart';
import '../../core/models/editor_element_model.dart';
import '../../core/models/noise_model.dart';
import '../../core/services/noise_render.dart';
import '../../core/utils/element_bounds.dart';
import '../../shared/noise/noise_controls.dart';

/// Noise effect (toolbar id `noise`): grain over a WHOLE layer, switchable,
/// with an Intensity slider (coloured grain only). The background has the same effect
/// (Background > Noise, `Project.bgNoise`), drawn by `paintCanvasBackground`.
///
/// Every layer keeps its OWN settings in `ext['noise']`, so a change on one
/// layer never touches another layer or the background. Non-destructive: the
/// layer's pixels are never changed, an [ElementExtension] draws the grain, so
/// canvas, thumbnails, Merge and Export always agree.
///
/// | Part | Role |
/// |---|---|
/// | `core/models/noise_model.dart` | the saved values (`NoiseSpec`) |
/// | `core/services/noise_render.dart` | noise pictures + `paintWithNoise` (layers and background) |
/// | `shared/noise/noise_controls.dart` | the panel (one widget for layers and background) |
/// | this file | the layer extension and the registration |
class NoiseModule extends EditorFeature {
  const NoiseModule();

  @override
  String get id => 'noise';

  @override
  ElementType? get elementType => null;

  @override
  ElementRenderer? get renderer => null;

  @override
  List<PropertyDefinition> get options => const [];

  @override
  List<PropertyDefinition> get overrideOptions => const [NoiseOption()];

  @override
  List<ElementExtension> get extensions => const [NoiseExtension()];
}

class NoiseExtension extends ElementExtension {
  const NoiseExtension();

  @override
  String get id => NoiseSpec.key;

  @override
  bool paintElement(
    Canvas canvas,
    EditorElement e, {
    required String assetsDir,
    required bool original,
    required VoidCallback paint,
  }) {
    if (original) return false; // "compare with original" shows the plain layer
    final n = NoiseSpec.fromMap(e.ext[NoiseSpec.key]);
    if (n == null || !n.active) return false;

    // Everything the plain layer draws: its box plus outline, blur, shadow and
    // a text background that reaches outside the text box.
    final side = e.strokeW + e.blur * 3 + e.shadowBlur * 2 + 8 + (e.type == ElementType.text ? textBgGrowMax(e) : 0.0);
    return paintWithNoise(
      canvas,
      elementLocalBounds(e).inflate(side),
      n,
      unit: noiseUnitFor(noiseCanvasSide),
      localScale: e.scale,
      paint: paint,
    );
  }
}

/// Noise panel of a layer.
class NoiseOption extends PropertyDefinition {
  const NoiseOption();

  @override
  String get toolId => 'noise';

  @override
  Widget? build(BuildContext context, EditorHost host, EditorElement e) => NoiseControls(
        host: host,
        spec: NoiseSpec.fromMap(e.ext[NoiseSpec.key]) ?? NoiseSpec(),
        write: (s) => e.ext[NoiseSpec.key] = s.toMap(),
        clear: () => e.ext.remove(NoiseSpec.key),
      );
}
