import 'package:flutter/material.dart';
import '../../core/interfaces/editor_host.dart';
import '../../core/models/noise_model.dart';
import '../widgets/property_slider.dart';
import '../icons/icons.dart';

/// The ONE Noise panel body. A layer (Noise option of every toolbar) and the
/// canvas background (Background > Noise) use this same widget, so both behave
/// identically; they differ only in WHERE the settings are stored ([write] /
/// [clear]).
///
/// * Switch: Noise on / off (the values stay saved while it is off).
/// * Intensity: how strong the (coloured) grain is. There is no type list and
///   no Opacity slider.
/// * Shuffle moves the grain pattern, Reset removes the effect.
///
/// Every change is drawn live (`host.changed`) and each drag / tap is one Undo
/// step. Any change switches the noise on, like the other effect panels.
class NoiseControls extends StatelessWidget {
  const NoiseControls({
    super.key,
    required this.host,
    required this.spec,
    required this.write,
    required this.clear,
    this.note,
  });

  final EditorHost host;

  /// The current settings (defaults, switched off, when nothing is saved yet).
  final NoiseSpec spec;

  /// Stores [spec] (REPLACING the saved map, so Undo snapshots stay independent).
  final void Function(NoiseSpec spec) write;

  /// Removes the effect completely.
  final VoidCallback clear;

  /// Optional hint line under the switch.
  final String? note;

  void _commit() {
    spec.on = true;
    write(spec);
  }

  @override
  Widget build(BuildContext context) {
    final s = spec;
    final cs = Theme.of(context).colorScheme;

    Widget slider(String label, double v, void Function(double) set) => PropertySlider(
          host: host,
          stepButtons: true,
          label: label,
          value: v,
          min: 0,
          max: 100,
          onSet: (x) {
            set(x.roundToDouble());
            _commit();
          },
          fmt: (x) => '${x.round()}%',
        );

    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Row(
          children: [
            Switch(
              value: s.on,
              onChanged: (v) {
                host.checkpoint();
                s.on = v;
                write(s);
                host.changed();
              },
            ),
            const SizedBox(width: 4),
            Text(s.on ? 'Enabled' : 'Disabled', style: const TextStyle(fontSize: 13)),
            const Spacer(),
            IconButton(
              tooltip: 'Shuffle grain',
              icon: const AppIcon(AppIcons.sparkles),
              onPressed: () {
                host.checkpoint();
                s.seed = s.seed + 1;
                _commit();
                host.changed();
              },
            ),
            TextButton.icon(
              onPressed: () {
                host.checkpoint();
                clear();
                host.changed();
              },
              icon: const AppIcon(AppIcons.reset),
              label: const Text('Reset'),
            ),
          ],
        ),
        if (note != null)
          Padding(
            padding: const EdgeInsets.only(bottom: 6),
            child: Text(note!, style: TextStyle(fontSize: 12, color: cs.onSurfaceVariant)),
          ),
        slider('Intensity', s.intensity, (x) => s.intensity = x),
      ],
    );
  }
}
