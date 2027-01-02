import 'package:flutter/material.dart';
import '../../core/interfaces/editor_host.dart';
import 'app_slider.dart';
export 'app_slider.dart' show StepIconButton;
import 'property_input.dart';
import '../../shared/icons/icons.dart';

/// Labelled slider that records an Undo step when a drag starts and marks the
/// project changed on every update.
class PropertySlider extends StatelessWidget {
  const PropertySlider({
    super.key,
    required this.host,
    required this.label,
    required this.value,
    required this.min,
    required this.max,
    required this.onSet,
    this.fmt,
    this.stepButtons = false,
    this.step,
    this.exactInput = false,
  });

  /// With [stepButtons]: tapping the value opens a box to type an exact number.
  final bool exactInput;

  final EditorHost host;
  final String label;
  final double value;
  final double min;
  final double max;
  final void Function(double) onSet;
  final String Function(double)? fmt;

  /// true = label and value on top, then `−  slider  +`; the buttons nudge
  /// the value by [step] (each tap is its own Undo step).
  final bool stepButtons;
  final double? step;

  @override
  Widget build(BuildContext context) {
    if (stepButtons) return _withButtons(context);
    return AppSliderRow(
      label: label,
      value: value,
      min: min,
      max: max,
      valueText: fmt != null ? fmt!(value) : value.toStringAsFixed(2),
      minText: fmt != null ? fmt!(min) : null,
      maxText: fmt != null ? fmt!(max) : null,
      step: step,
      onChangeStart: host.checkpoint,
      onChanged: (x) {
        onSet(x);
        host.changed();
      },
    );
  }

  Widget _withButtons(BuildContext context) => StepSlider(
        label: label,
        value: value,
        min: min,
        max: max,
        step: step ?? 1,
        valueText: fmt != null ? fmt!(value) : value.toStringAsFixed(2),
        minText: fmt != null ? fmt!(min) : null,
        maxText: fmt != null ? fmt!(max) : null,
        onChangeStart: host.checkpoint,
        onValueTap: exactInput ? () => _typeValue(context) : null,
        onChanged: (x) {
          onSet(x);
          host.changed();
        },
      );

  Future<void> _typeValue(BuildContext context) async {
    final text = await askText(context, label, value.round().toString(),
        hint: '${min.round()} – ${max.round()}', number: true);
    final v = text == null ? null : double.tryParse(text.trim());
    if (v == null) return;
    host.checkpoint();
    onSet(v.clamp(min, max).toDouble());
    host.changed();
  }
}

/// `label : value` on top, then `−  slider  +`. The buttons nudge the value
/// by [step]; [onChangeStart] runs before every drag and every button tap.
/// Pure UI: it knows nothing about elements or Undo.
class StepSlider extends StatelessWidget {
  const StepSlider({
    super.key,
    required this.label,
    required this.value,
    required this.valueText,
    required this.min,
    required this.max,
    required this.onChanged,
    this.onChangeStart,
    this.step = 1,
    this.minText,
    this.maxText,
    this.onValueTap,
  });

  /// When set, tapping the `label : value` line calls it (exact number entry).
  final VoidCallback? onValueTap;
  final String? minText;
  final String? maxText;
  final String label;
  final double value;
  final String valueText;
  final double min;
  final double max;
  final double step;
  final VoidCallback? onChangeStart;
  final void Function(double) onChanged;

  void _nudge(double delta) {
    final next = (value + delta).clamp(min, max).toDouble();
    if (next == value) return;
    onChangeStart?.call();
    onChanged(next);
  }

  @override
  Widget build(BuildContext context) {
    final cs = Theme.of(context).colorScheme;
    return Padding(
      padding: const EdgeInsets.only(bottom: 2),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          InkWell(
            onTap: onValueTap,
            child: Row(mainAxisSize: MainAxisSize.min, children: [
              Text.rich(TextSpan(
                style: TextStyle(fontSize: 14, color: cs.onSurfaceVariant),
                children: [
                  TextSpan(text: '$label : '),
                  TextSpan(text: valueText, style: TextStyle(color: cs.primary)),
                ],
              )),
              if (onValueTap != null) ...[
                const SizedBox(width: 6),
                AppIcon(AppIcons.edit),
              ],
            ]),
          ),
          Row(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Padding(padding: const EdgeInsets.only(top: 3), child: StepIconButton(icon: AppIcons.minus, onTap: value > min ? () => _nudge(-step) : null)),
              Expanded(
                child: AppSlider(
                  value: value,
                  min: min,
                  max: max,
                  minText: minText,
                  maxText: maxText,
                  onChangeStart: onChangeStart,
                  onChanged: onChanged,
                ),
              ),
              Padding(padding: const EdgeInsets.only(top: 3), child: StepIconButton(icon: AppIcons.plus, onTap: value < max ? () => _nudge(step) : null)),
            ],
          ),
        ],
      ),
    );
  }
}
