import 'package:flutter/material.dart';
import 'property_slider.dart';
import '../icons/icons.dart';

/// Ambient Mode switch + Blur slider (0..100) for a photo background.
///
/// The SAME widget is used by every Background option that shows a photo
/// (Background > Ambient tool, the Image mode of the Color / Gradient editor),
/// so Ambient Mode and Blur always look and behave the same. Pure UI: the
/// caller decides where the values are stored.
///
/// Blur: `−  slider  +` with the current value shown as `Blur : N` on the
/// 0..100 scale. The buttons nudge by [step]; dragging is continuous (whole
/// numbers). 0 = no blur, 100 = maximum blur.
class AmbientControls extends StatelessWidget {
  const AmbientControls({
    super.key,
    required this.ambient,
    required this.blur,
    required this.onAmbient,
    required this.onBlur,
    this.onBlurStart,
    this.onReset,
    this.step = 5,
    this.locked = false,
  });

  final bool ambient;
  final double blur;
  final ValueChanged<bool> onAmbient;
  final void Function(double) onBlur;

  /// Runs before every drag / button tap (e.g. to record an Undo step).
  final VoidCallback? onBlurStart;
  final double step;
  final VoidCallback? onReset;

  /// true = the photo does not fit the canvas, so Ambient Mode is forced on and
  /// the switch cannot be turned off.
  final bool locked;

  @override
  Widget build(BuildContext context) {
    final value = blur.clamp(0.0, 100.0).roundToDouble();
    return Column(
      mainAxisSize: MainAxisSize.min,
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Row(
          children: [
            Switch(value: ambient, onChanged: locked ? null : onAmbient),
            const SizedBox(width: 10),
            const Expanded(
              child: Text('Ambient Mode',
                  style: TextStyle(fontWeight: FontWeight.w600)),
            ),
            if (onReset != null)
              TextButton.icon(
                onPressed: onReset,
                icon: const AppIcon(AppIcons.reset),
                label: const Text('Reset'),
              ),
          ],
        ),
        // Without Ambient Mode there is nothing to blur: shown, but dimmed.
        IgnorePointer(
          ignoring: !ambient,
          child: Opacity(
            opacity: ambient ? 1 : 0.4,
            child: StepSlider(
              label: 'Blur',
              value: value,
              min: 0,
              max: 100,
              step: step,
              valueText: '${value.round()} / 100',
              onChangeStart: onBlurStart,
              onChanged: (x) => onBlur(x.roundToDouble()),
            ),
          ),
        ),
      ],
    );
  }
}
