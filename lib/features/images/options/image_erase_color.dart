import 'package:flutter/material.dart';
import '../../../core/interfaces/editor_host.dart';
import '../../../core/interfaces/property_definition.dart';
import '../../../core/models/editor_element_model.dart';
import '../../../core/services/image_service.dart';
import '../../../shared/widgets/property_slider.dart' show StepSlider;
import '../erase_color_session.dart';
import '../../../shared/icons/icons.dart';

/// Selective Color Eraser (toolbar: Erase Color).
///
/// 1. Opening this panel switches the mode on: the canvas is locked (see
///    `ColorPickCanvasTool.locksCanvas`) and a Color Picker appears ON the
///    layer. NOTHING is removed yet: no colour is picked until the finger
///    touches the picture.
/// 2. Touch / drag on the picture: the colour under the picker is detected and
///    shown as a preview (HEX / RGB here, and live on the picture itself).
/// 3. Close and Done are the option's normal header buttons (drawn by the
///    editor). As soon as a colour is picked, Done reads Remove: it makes that
///    colour (within the Tolerance) transparent in THIS picture only.
///
/// The lock exists only while this panel is open: whichever way it closes
/// (Remove, Close, another tool, another tab) the canvas is free again.
class ImageEraseColor extends PropertyDefinition {
  const ImageEraseColor();

  @override
  String get toolId => 'erase_color';

  @override
  Widget? build(BuildContext context, EditorHost host, EditorElement element) =>
      ImageEraseColorPanel(host: host, element: element);
}

class ImageEraseColorPanel extends StatefulWidget {
  const ImageEraseColorPanel({super.key, required this.host, required this.element});
  final EditorHost host;
  final EditorElement element;

  @override
  State<ImageEraseColorPanel> createState() => _ImageEraseColorPanelState();
}

class _ImageEraseColorPanelState extends State<ImageEraseColorPanel> {
  late final String _id = widget.element.id;
  late final ColorEraseSession _s = ColorEraseSession.of(_id);

  @override
  void initState() {
    super.initState();
    _s.addListener(_onChange);
    // The Color Picker is shown on the layer right away (layer centre) - it
    // only looks at a pixel once the finger touches it.
    _s.marker ??= Offset(widget.element.x, widget.element.y);
    _loadSource();
  }

  /// The picture may not be in the cache (e.g. after Undo): load it, otherwise
  /// the colour under the finger could never be read.
  Future<void> _loadSource() async {
    final path = '${widget.host.assets}/${widget.element.file}';
    final img = ImageStore.get(path) ?? await ImageStore.load(path);
    if (img != null && mounted) _s.loadSource(img);
  }

  void _onChange() {
    if (!mounted) return;
    setState(() {});
    widget.host.changed(); // repaint the canvas (preview / cursor)
  }

  @override
  void dispose() {
    _s.removeListener(_onChange);
    ColorEraseSession.discard(_id); // closing the panel without Remove = Cancel
    super.dispose();
  }

  /// Reset: no colour picked, default Tolerance, picker back in the middle.
  void _reset() {
    _s.reset();
    _s.marker = Offset(widget.element.x, widget.element.y);
    widget.host.changed();
  }

  static String _hex(int c) =>
      '#${(c & 0xFFFFFF).toRadixString(16).padLeft(6, '0').toUpperCase()}';

  /// One line that shrinks instead of wrapping (narrow side dock).
  static Widget _line(String text, TextStyle style) => FittedBox(
        fit: BoxFit.scaleDown,
        alignment: Alignment.centerLeft,
        child: Text(text, maxLines: 1, style: style),
      );

  @override
  Widget build(BuildContext context) {
    final cs = Theme.of(context).colorScheme;
    final s = _s;
    final color = s.color;
    final canReset = color != null || s.tolerance != ColorEraseSession.kDefaultTolerance;

    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Row(
          children: [
            Container(
              width: 40,
              height: 40,
              alignment: Alignment.center,
              decoration: BoxDecoration(
                borderRadius: BorderRadius.circular(10),
                border: Border.all(color: cs.outlineVariant, width: 1),
              ),
              child: const AppIcon(AppIcons.pipette),
            ),
            const SizedBox(width: 12),
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  _line(
                    color == null ? '#\u2014\u2014\u2014' : _hex(color),
                    const TextStyle(fontSize: 17, fontWeight: FontWeight.w600),
                  ),
                  _line(
                    color == null
                        ? 'RGB \u2014, \u2014, \u2014'
                        : 'RGB ${(color >> 16) & 0xFF}, ${(color >> 8) & 0xFF}, ${color & 0xFF}',
                    TextStyle(fontSize: 13, color: cs.onSurfaceVariant),
                  ),
                ],
              ),
            ),
            if (s.computing || !s.ready)
              const SizedBox(width: 16, height: 16, child: CircularProgressIndicator(strokeWidth: 2)),
            TextButton.icon(
              style: TextButton.styleFrom(padding: const EdgeInsets.symmetric(horizontal: 8)),
              onPressed: canReset ? _reset : null,
              icon: const AppIcon(AppIcons.reset),
              label: const Text('Reset', style: TextStyle(fontSize: 17, fontWeight: FontWeight.w600)),
            ),
          ],
        ),
        const SizedBox(height: 4),
        // Which pixels count as "the same colour" (the preview follows it).
        StepSlider(
          label: 'Tolerance',
          value: s.tolerance,
          min: 0,
          max: 100,
          step: 1,
          valueText: '${s.tolerance.round()}%',
          onChanged: (v) => s.setTolerance(v.roundToDouble()),
        ),
      ],
    );
  }
}
