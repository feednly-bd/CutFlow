import 'dart:math' as math;
import 'package:flutter/material.dart';
import '../../../core/interfaces/editor_host.dart';
import '../../../core/interfaces/property_definition.dart';
import '../../../core/models/editor_element_model.dart';
import '../../../core/models/gradient_model.dart';
import '../../filters/filter_panel.dart';

/// Colour adjustment (brightness / contrast / saturation / temperature).
///
/// The tool opens the shared filter panel (presets + sliders + compare).
class ImageAdjustment extends PropertyDefinition {
  const ImageAdjustment();

  @override
  String get toolId => 'color_filters';

  @override
  Widget? build(BuildContext context, EditorHost host, EditorElement element) =>
      FilterPanel(host: host, element: element);
}

List<double> _mul(List<double> b, List<double> a) {
  // result = apply `a` first, then `b`
  final r = List<double>.filled(20, 0);
  for (var i = 0; i < 4; i++) {
    for (var j = 0; j < 5; j++) {
      var s = 0.0;
      for (var k = 0; k < 4; k++) {
        s += b[i * 5 + k] * a[k * 5 + j];
      }
      if (j == 4) s += b[i * 5 + 4];
      r[i * 5 + j] = s;
    }
  }
  return r;
}

/// The gradient tint of a picture layer (Color > Tint > Gradient), or null when the tint is a
/// flat colour or switched off (Tint Amount 0). Stored in `EditorElement.gradients['tint']`.
GradientSpec? tintGradientOf(EditorElement e) {
  if (e.tintAmt <= 0) return null;
  final g = e.gradients['tint'];
  return (g != null && g.stops.length >= 2) ? g : null;
}

/// Builds the colour matrix for the element's adjustments, or null when all
/// adjustments are zero. Used by the image renderer (preview and export).
ColorFilter? adjustFilter(EditorElement e) {
  // A gradient tint is painted by the image renderer (`tintGradientOf`), so the
  // flat-colour tint step of the matrix is skipped for it.
  final flatTint = tintGradientOf(e) == null;
  if (e.brightness == 0 &&
      e.contrast == 0 &&
      e.saturation == 0 &&
      e.temperature == 0 &&
      e.hue == 0 &&
      (e.tintAmt == 0 || !flatTint)) {
    return null;
  }
  final s = (e.saturation + 1).clamp(0.0, 2.0).toDouble();
  const lr = 0.2126, lg = 0.7152, lb = 0.0722;
  final inv = 1 - s;
  final sat = <double>[
    lr * inv + s,
    lg * inv,
    lb * inv,
    0,
    0,
    lr * inv,
    lg * inv + s,
    lb * inv,
    0,
    0,
    lr * inv,
    lg * inv,
    lb * inv + s,
    0,
    0,
    0,
    0,
    0,
    1,
    0,
  ];
  final c = (e.contrast + 1).clamp(0.0, 2.0).toDouble();
  final off = 128 * (1 - c) + e.brightness * 128;
  final con = <double>[
    c,
    0,
    0,
    0,
    off,
    0,
    c,
    0,
    0,
    off,
    0,
    0,
    c,
    0,
    off,
    0,
    0,
    0,
    1,
    0,
  ];
  final t = e.temperature * 40;
  final tmp = <double>[
    1,
    0,
    0,
    0,
    t,
    0,
    1,
    0,
    0,
    0,
    0,
    0,
    1,
    0,
    -t,
    0,
    0,
    0,
    1,
    0,
  ];

  // Hue rotation (applied first), standard luminance-preserving matrix.
  final ang = e.hue * math.pi / 180;
  final cs = math.cos(ang), sn = math.sin(ang);
  final hueM = <double>[
    0.213 + cs * 0.787 - sn * 0.213,
    0.715 - cs * 0.715 - sn * 0.715,
    0.072 - cs * 0.072 + sn * 0.928,
    0,
    0,
    0.213 - cs * 0.213 + sn * 0.143,
    0.715 + cs * 0.285 + sn * 0.140,
    0.072 - cs * 0.072 - sn * 0.283,
    0,
    0,
    0.213 - cs * 0.213 - sn * 0.787,
    0.715 - cs * 0.715 + sn * 0.715,
    0.072 + cs * 0.928 + sn * 0.072,
    0,
    0,
    0,
    0,
    0,
    1,
    0,
  ];

  // Tint: mixes a flat colour over the picture by tintAmt (0..1), last step.
  final a = flatTint ? e.tintAmt.clamp(0.0, 1.0).toDouble() : 0.0;
  final tr = ((e.tintColor >> 16) & 0xFF) * a;
  final tg = ((e.tintColor >> 8) & 0xFF) * a;
  final tb = (e.tintColor & 0xFF) * a;
  final tint = <double>[
    1 - a,
    0,
    0,
    0,
    tr,
    0,
    1 - a,
    0,
    0,
    tg,
    0,
    0,
    1 - a,
    0,
    tb,
    0,
    0,
    0,
    1,
    0,
  ];

  return ColorFilter.matrix(_mul(tint, _mul(tmp, _mul(con, _mul(sat, hueM)))));
}
