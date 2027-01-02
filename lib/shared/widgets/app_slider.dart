import 'package:flutter/material.dart';
import '../../app/theme/colors.dart';
import '../../app/theme/slider_style.dart';
import '../icons/icons.dart';
import 'thumb_drag.dart';

/// "12" for whole numbers, "0.35" otherwise - the default Min / Max / value text.
String sliderNumberText(double v) =>
    (v - v.roundToDouble()).abs() < 1e-9 ? '${v.round()}' : v.toStringAsFixed(2);

/// Step of the − / + buttons when a slider does not name one: fine for small
/// ranges (0..1 -> 0.01), whole numbers for the usual ranges.
double autoSliderStep(double min, double max) {
  final r = (max - min).abs();
  if (r <= 1.5) return 0.01;
  if (r <= 10) return 0.1;
  if (r <= 400) return 1;
  return (r / 200).roundToDouble();
}

double _cleanNum(double v) => (v * 1e6).round() / 1e6;

/// THE slider of the app. Every option that needs a slider uses this one
/// component (directly or through [AppSliderRow], [PropertySlider],
/// [StepSlider]); the look lives in `slider_style.dart`.
///
/// Only the round handle moves the value (press + drag). Anywhere else on the
/// track a long press is needed first, then the finger can drag - see
/// [ThumbDrag]. Under the track it shows the Min and Max value ([showRange]).
class AppSlider extends StatelessWidget {
  const AppSlider({
    super.key,
    required this.value,
    required this.min,
    required this.max,
    required this.onChanged,
    this.onChangeStart,
    this.onChangeEnd,
    this.divisions,
    this.label,
    this.minText,
    this.maxText,
    this.showRange = true,
  });

  final double value;
  final double min;
  final double max;
  final ValueChanged<double>? onChanged;
  final VoidCallback? onChangeStart;
  final VoidCallback? onChangeEnd;
  final int? divisions;

  /// Kept for compatibility (the value is shown next to the slider).
  final String? label;

  /// Texts for the two ends; default = the plain numbers.
  final String? minText;
  final String? maxText;
  final bool showRange;

  @override
  Widget build(BuildContext context) {
    final cs = Theme.of(context).colorScheme;
    final lo = min, hi = max > min ? max : min + 1e-6;
    final enabled = onChanged != null;
    final v = value.clamp(lo, hi).toDouble();
    final t = (v - lo) / (hi - lo);
    const pad = kSliderTrackPad;
    final slider = SizedBox(
      height: kSliderHeight,
      child: Semantics(
        slider: true,
        value: sliderNumberText(v),
        child: ThumbDrag(
          enabled: enabled,
          thumbX: (w) => pad + t * (w - 2 * pad),
          onStart: onChangeStart,
          onEnd: onChangeEnd,
          onMove: (x, w) {
            final span = w - 2 * pad;
            if (span <= 0) return;
            final nt = ((x - pad) / span).clamp(0.0, 1.0).toDouble();
            var nv = lo + nt * (hi - lo);
            final d = divisions;
            if (d != null && d > 0) {
              final st = (hi - lo) / d;
              nv = lo + ((nv - lo) / st).round() * st;
            }
            onChanged?.call(nv.clamp(lo, hi).toDouble());
          },
          child: CustomPaint(
            size: Size.infinite,
            painter: _AppSliderPainter(
              t: t,
              active: enabled ? cs.primary : cs.onSurface.withOpacity(0.38),
              rail: enabled ? sliderRailColor(cs) : cs.onSurface.withOpacity(0.14),
            ),
          ),
        ),
      ),
    );
    if (!showRange) return slider;
    final small = TextStyle(fontSize: 10.5, height: 1, color: cs.onSurfaceVariant);
    return Column(
      mainAxisSize: MainAxisSize.min,
      children: [
        slider,
        Padding(
          padding: const EdgeInsets.fromLTRB(kSliderTrackPad - 4, 0, kSliderTrackPad - 4, 2),
          child: Row(
            mainAxisAlignment: MainAxisAlignment.spaceBetween,
            children: [
              Text(minText ?? sliderNumberText(min), style: small),
              Text(maxText ?? sliderNumberText(max), style: small),
            ],
          ),
        ),
      ],
    );
  }
}

class _AppSliderPainter extends CustomPainter {
  _AppSliderPainter({required this.t, required this.active, required this.rail});
  final double t;
  final Color active, rail;

  @override
  void paint(Canvas canvas, Size size) {
    const pad = kSliderTrackPad;
    final x0 = pad, x1 = size.width - pad;
    if (x1 <= x0) return;
    final cy = size.height / 2;
    final xt = x0 + (x1 - x0) * t;
    final bar = Paint()
      ..strokeCap = StrokeCap.round
      ..strokeWidth = kSliderTrackHeight;
    canvas.drawLine(Offset(x0, cy), Offset(x1, cy), bar..color = rail);
    canvas.drawLine(Offset(x0, cy), Offset(xt, cy), bar..color = active);
    paintSliderThumb(canvas, Offset(xt, cy), active);
  }

  @override
  bool shouldRepaint(covariant _AppSliderPainter o) => o.t != t || o.active != active || o.rail != rail;
}

/// Round − / + button shared by every stepper slider.
class StepIconButton extends StatelessWidget {
  const StepIconButton({super.key, required this.icon, required this.onTap});
  final AppIconData icon;
  final VoidCallback? onTap;

  @override
  Widget build(BuildContext context) {
    final cs = Theme.of(context).colorScheme;
    return Material(
      color: cs.surface,
      shape: CircleBorder(side: BorderSide(color: cs.outlineVariant, width: 0.6)),
      child: InkWell(
        customBorder: const CircleBorder(),
        onTap: onTap,
        child: SizedBox(
          width: 34,
          height: 34,
          child: AppIcon(icon, size: 22, color: onTap == null ? AppColors.iconFor(Theme.of(context).brightness).withValues(alpha: 0.3) : null),
        ),
      ),
    );
  }
}

/// `label : value` on top, then `−  ───•───  +`, built on [AppSlider]. The −
/// and + buttons nudge the value by [step] (default: [autoSliderStep]); every
/// button tap is its own Undo step ([onChangeStart] runs first). [trailing]
/// is shown at the right of the top line (e.g. a tappable box).
class AppSliderRow extends StatelessWidget {
  const AppSliderRow({
    super.key,
    required this.label,
    required this.value,
    required this.min,
    required this.max,
    required this.onChanged,
    this.onChangeStart,
    this.onChangeEnd,
    this.valueText,
    this.minText,
    this.maxText,
    this.trailing,
    this.divisions,
    this.sliderLabel,
    this.step,
    this.labelWidth = 84,
    this.valueWidth = 44,
    this.labelStyle = const TextStyle(fontSize: 13),
  });

  final String label;
  final double value;
  final double min;
  final double max;
  final ValueChanged<double>? onChanged;
  final VoidCallback? onChangeStart;
  final VoidCallback? onChangeEnd;
  final String? valueText;
  final String? minText;
  final String? maxText;
  final Widget? trailing;
  final int? divisions;
  final String? sliderLabel;

  /// Amount of one − / + tap; null = [autoSliderStep].
  final double? step;

  // Kept so existing callers still compile; the layout no longer needs them.
  final double labelWidth;
  final double valueWidth;
  final TextStyle labelStyle;

  @override
  Widget build(BuildContext context) {
    final cs = Theme.of(context).colorScheme;
    final st = step ?? autoSliderStep(min, max);
    final enabled = onChanged != null;
    void nudge(double d) {
      final next = _cleanNum((value + d).clamp(min, max).toDouble());
      if (next == value) return;
      onChangeStart?.call();
      onChanged?.call(next);
      onChangeEnd?.call();
    }

    final base = TextStyle(fontSize: 14, color: cs.onSurfaceVariant).merge(labelStyle);
    return Padding(
      padding: const EdgeInsets.only(bottom: 2),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(children: [
            Expanded(
              child: Text.rich(TextSpan(style: base, children: [
                TextSpan(text: '$label : '),
                TextSpan(text: valueText ?? sliderNumberText(value), style: TextStyle(color: cs.primary)),
              ])),
            ),
            if (trailing != null) trailing!,
          ]),
          Row(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Padding(
                padding: const EdgeInsets.only(top: 3),
                child: StepIconButton(icon: AppIcons.minus, onTap: enabled && value > min ? () => nudge(-st) : null),
              ),
              Expanded(
                child: AppSlider(
                  value: value,
                  min: min,
                  max: max,
                  divisions: divisions,
                  label: sliderLabel,
                  minText: minText,
                  maxText: maxText,
                  onChangeStart: onChangeStart,
                  onChangeEnd: onChangeEnd,
                  onChanged: onChanged,
                ),
              ),
              Padding(
                padding: const EdgeInsets.only(top: 3),
                child: StepIconButton(icon: AppIcons.plus, onTap: enabled && value < max ? () => nudge(st) : null),
              ),
            ],
          ),
        ],
      ),
    );
  }
}
