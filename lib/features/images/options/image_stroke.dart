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

/// Outline around the picture's visible shape (works with PNG transparency).
/// Uses the element's `strokeW` / `strokeColor` (alpha = outline opacity);
/// the drawing itself lives in `image_renderer.dart`.
///
/// The colour is chosen with the GLOBAL colour system (`shared/color/`,
/// [PaintField]) exactly like shape / text strokes. The only difference is
/// that the Gradient mode is hidden, because the outline renderer draws a
/// solid colour.
class ImageStroke extends PropertyDefinition {
  const ImageStroke();

  @override
  String get toolId => 'stroke';

  @override
  Widget? build(BuildContext context, EditorHost host, EditorElement element) {
    final e = element;
    final origW = e.strokeW;
    final origSolid = PaintSlot.stroke.solidOf(e);
    return PaintField(
          standalone: true,
          host: host,
          value: PaintValue.solid(origSolid),
          aspect: _aspect(e),
          allowGradient: false,
          apply: (v) {
            PaintSlot.stroke.write(e, v);
            // make a newly picked colour visible straight away
            if (e.strokeW <= 0) e.strokeW = 8;
          },
          restore: () {
            PaintSlot.stroke.setSolid(e, origSolid);
            e.strokeW = origW;
          },
          above: [
        PropertySlider(
          host: host,
          label: 'Outline',
          value: e.strokeW,
          min: 0,
          max: 60,
          onSet: (v) => e.strokeW = v,
          fmt: (v) => v.round().toString(),
        ),
          ],
          below: [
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
            label: const Text('Remove Outline'),
          ),
        ),
          ],
    );
  }

  static double _aspect(EditorElement e) {
    final s = elementSize(e);
    return s.height <= 0 ? 1 : s.width / s.height;
  }
}
