import '../../../shared/widgets/app_slider.dart';
import 'package:flutter/material.dart';
import '../../../core/interfaces/editor_host.dart';
import '../../../core/interfaces/property_definition.dart';
import '../../../core/models/editor_element_model.dart';
import '../erase_stroke.dart';
import '../image_controller.dart';
import '../../../shared/icons/icons.dart';

/// Rub-out Eraser: the drawing happens on the canvas (`image_tools.dart`);
/// this panel holds the brush settings.
class ImageEraser extends PropertyDefinition {
  const ImageEraser();

  @override
  String get toolId => 'eraser';

  @override
  Widget? build(BuildContext context, EditorHost host, EditorElement element) =>
      ImageEraserPanel(host: host, element: element);
}

class ImageEraserPanel extends StatefulWidget {
  const ImageEraserPanel({super.key, required this.host, required this.element});
  final EditorHost host;
  final EditorElement element;

  @override
  State<ImageEraserPanel> createState() => _ImageEraserPanelState();
}

class _ImageEraserPanelState extends State<ImageEraserPanel> {
  Widget _slider(String label, double value, double min, double max, void Function(double) set, String Function(double) fmt) {
    return AppSliderRow(
      label: label,
      value: value,
      min: min,
      max: max,
      valueText: fmt(value),
      minText: fmt(min),
      maxText: fmt(max),
      onChanged: (v) => setState(() => set(v)),
    );
  }

  @override
  Widget build(BuildContext context) {
    final e = widget.element;
    final cs = Theme.of(context).colorScheme;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        if (e.locked) Text(
          e.locked ? 'Layer is locked — unlock it to erase' : 'Rub your finger over the image to erase parts (erased areas become transparent)',
          style: TextStyle(fontSize: 12, color: cs.onSurfaceVariant),
        ),
        _slider('Brush Size', EraserSettings.size, 8, 200, (v) => EraserSettings.size = v,
            (v) => v.round().toString()),
        _slider('Softness', EraserSettings.softness, 0, 1, (v) => EraserSettings.softness = v,
            (v) => '${(v * 100).round()}%'),
        Align(
          alignment: Alignment.centerLeft,
          child: TextButton.icon(
            onPressed: e.origFile.isNotEmpty
                ? () {
                    ImageController.restoreOriginal(widget.host, e);
                    setState(() {});
                  }
                : null,
            icon: const AppIcon(AppIcons.reset),
            label: const Text('Restore Original Image'),
          ),
        ),
      ],
    );
  }
}
