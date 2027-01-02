import 'package:flutter/material.dart';
import '../../../core/interfaces/editor_host.dart';
import '../../../core/interfaces/property_definition.dart';
import '../../../core/models/editor_element_model.dart';
import '../../../core/services/render_service.dart';
import '../../../shared/color/paint_field.dart';
import '../../../shared/color/paint_slot.dart';
import '../../../shared/color/paint_value.dart';
import '../text_runs.dart';
import '../text_selection.dart';

/// Text colour.
///
/// Without a selection the whole text gets the colour (as before). After a long
/// press on the canvas some letters / a word are selected: then ONLY those
/// letters are coloured (a solid colour; gradients stay a whole-text feature).
/// With this option open, tapping another text layer switches to that layer.
class TextColor extends PropertyDefinition {
  const TextColor();

  @override
  String get toolId => 'color';

  @override
  Widget? build(BuildContext context, EditorHost host, EditorElement element) {
    final range = TextLetterSelection.instance.rangeFor(element);
    final origRuns = TextRuns.snapshot(element);

    if (range != null) {
      // Selected letters only.
      return PaintField(
        key: ValueKey('text-color-letters-${element.id}'),
        host: host,
        value: PaintValue.solid(TextRuns.uniformColor(element, range.start, range.end)),
        allowGradient: false,
        standalone: true,
        apply: (v) {
          final c = v.solid;
          if (c == null) return;
          TextRuns.setColor(element, range.start, range.end, c);
        },
        restore: () => TextRuns.restore(element, origRuns),
      );
    }

    // Whole text: replaces any letter colours, so "all text" really is all text.
    const slot = PaintSlot.textColor;
    final origSolid = slot.solidOf(element);
    final origGrad = element.gradients[slot.key]?.copy();
    final size = elementSize(element);
    return PaintField(
      key: ValueKey('text-color-all-${element.id}'),
      host: host,
      value: slot.read(element),
      aspect: size.height <= 0 ? 1 : size.width / size.height,
      standalone: true,
      apply: (v) {
        slot.write(element, v);
        TextRuns.clear(element);
      },
      restore: () {
        slot.setSolid(element, origSolid);
        if (origGrad == null) {
          element.gradients.remove(slot.key);
        } else {
          element.gradients[slot.key] = origGrad.copy();
        }
        TextRuns.restore(element, origRuns);
      },
    );
  }
}
