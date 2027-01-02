import 'package:flutter/painting.dart' show Color;
import '../../core/interfaces/editor_host.dart';
import '../../core/models/editor_element_model.dart';
import '../../core/utils/id_generator.dart';
import 'text_bg_runs.dart';
import 'text_model.dart';
import 'text_renderer.dart';
import 'text_run_styles.dart';
import 'text_runs.dart';
import 'text_selection.dart';

/// Text-specific operations.
class TextController {
  TextController._();

  /// Adds a new text layer in the middle of the canvas and returns it.
  static EditorElement addText(EditorHost host) {
    final p = host.project;
    // A transparent canvas is shown on a dark checkerboard: white text there.
    final dark = !p.isTransparentBg && Color(p.bg).computeLuminance() > 0.5;
    textCanvasWidth = p.cw;
    final e = EditorElement(
      id: uid(),
      type: ElementType.text,
      name: 'Text',
      x: p.cw / 2,
      y: p.ch / 2,
      w: p.cw * 0.8,
      text: 'Your text',
      fontSize: p.cw * 0.1,
      autoFit: true, // the border hugs the text
      align: kAlignCenter, // wrapped lines sit in the middle
      color: dark ? 0xFF111111 : 0xFFFFFFFF,
    );
    host.add(e);
    return e;
  }

  /// Replaces the text content (records an Undo step).
  static void setText(EditorHost host, EditorElement e, String text) {
    host.checkpoint();
    // Keep per-letter colours on the right letters; the old selection is void.
    TextRuns.adaptToEdit(e, e.text, text);
    TextRunStyles.adaptToEdit(e, e.text, text);
    TextBgRuns.adaptToEdit(e, e.text, text);
    TextLetterSelection.instance.clear();
    e.text = text;
    // Long text wraps at the canvas edge; a wrapped text is centred on the canvas.
    textCanvasWidth = host.project.cw;
    if (e.autoFit) {
      buildText(e);
      if (e.w * e.scale >= host.project.cw - 0.5) {
        e.align = kAlignCenter;
        e.x = host.project.cw / 2;
      }
    }
    host.changed();
  }
}
