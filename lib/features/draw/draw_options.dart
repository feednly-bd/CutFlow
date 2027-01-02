import 'dart:ui' show Size;

import 'package:flutter/widgets.dart';

import '../../core/interfaces/editor_host.dart';
import '../../core/interfaces/property_definition.dart';
import '../../core/models/editor_element_model.dart';
import '../../core/utils/element_bounds.dart';
import '../../shared/color/paint_field.dart';
import '../../shared/color/paint_slot.dart';
import '../../shared/resize/resize_panel.dart';
import '../../shared/resize/resize_target.dart';
import '../../core/utils/constants.dart';

/// A layer option of a drawing layer, found by its tool id (`size`, `color`).
class DrawOption extends PropertyDefinition {
  const DrawOption(this.toolId, this._build);

  @override
  final String toolId;
  final Widget Function(EditorHost, EditorElement) _build;

  @override
  Widget? build(BuildContext context, EditorHost host, EditorElement element) => _build(host, element);
}

/// Size of a drawing layer: the same proportional scale as a picture, so the
/// strokes grow and shrink together with the layer.
Widget drawSizeBody(EditorHost host, EditorElement e) => ResizePanel(
      key: ValueKey('resize-${e.id}'),
      host: host,
      target: DrawResizeTarget(e),
    );

class DrawResizeTarget extends ResizeTarget {
  const DrawResizeTarget(this.e);
  final EditorElement e;

  double get _k => e.scale > 0 ? e.scale : 1.0;

  /// The drawing's own box (its strokes), unscaled.
  Size get _base {
    final r = elementLocalBounds(e);
    return Size(r.width, r.height);
  }

  @override
  Size get size => Size(_base.width * _k, _base.height * _k);

  @override
  bool get independentAxes => false;

  @override
  void apply(Size s) {
    if (_base.width <= 0) return;
    e.scale = (s.width / _base.width).clamp(0.001, kMaxLayerZoom).toDouble();
  }
}

/// Colour of a drawing layer: one solid colour or a gradient for the whole
/// drawing, using the app's single colour editor.
Widget drawColorBody(EditorHost host, EditorElement e) {
  final origSolid = e.color;
  final origGrad = e.gradients[PaintSlot.drawTint.key]?.copy();
  final origTint = e.ext['tint'];
  return PaintField(
    host: host,
    value: PaintSlot.drawTint.read(e),
    standalone: true,
    apply: (v) {
      PaintSlot.drawTint.write(e, v);
      e.ext['tint'] = true;
    },
    restore: () {
      PaintSlot.drawTint.setSolid(e, origSolid);
      if (origGrad == null) {
        e.gradients.remove(PaintSlot.drawTint.key);
      } else {
        e.gradients[PaintSlot.drawTint.key] = origGrad.copy();
      }
      if (origTint == null) {
        e.ext.remove('tint');
      } else {
        e.ext['tint'] = origTint;
      }
    },
  );
}
