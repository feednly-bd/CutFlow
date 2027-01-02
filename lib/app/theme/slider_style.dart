import 'package:flutter/material.dart';
import 'colors.dart';

/// THE one slider design of the app - every slider (Material `Slider` and the
/// custom painted ones) takes its sizes and colours from here. Change a value
/// in this file and every slider in the app changes with it.
///
/// - Rail (whole track): always visible, the accent colour at low strength.
/// - Active part (min -> thumb): the accent colour at full strength.
/// - Thumb: white disc with an accent ring and a soft shadow.

/// Thumb radius (logical pixels).
const double kSliderThumbRadius = 11;

/// Ring width of the thumb.
const double kSliderThumbRing = 2.5;

/// Thickness of the track.
const double kSliderTrackHeight = 6;

/// Height of the touch area of a slider.
const double kSliderHeight = 40;

/// Horizontal space left at both ends of the painted tracks so the thumb fits.
const double kSliderTrackPad = 16;

/// The light rail behind the active part (the "inactive" track).
Color sliderRailColor(ColorScheme cs) => cs.primary.withOpacity(0.26);

/// Paints the standard slider thumb centred on [c].
void paintSliderThumb(Canvas canvas, Offset c, Color accent, {double radius = kSliderThumbRadius}) {
  canvas.drawCircle(
    c.translate(0, 1),
    radius + 1.5,
    Paint()
      ..color = AppColors.black25
      ..maskFilter = const MaskFilter.blur(BlurStyle.normal, 2.5),
  );
  canvas.drawCircle(c, radius, Paint()..color = Colors.white);
  canvas.drawCircle(
    c,
    radius - kSliderThumbRing / 2,
    Paint()
      ..style = PaintingStyle.stroke
      ..strokeWidth = kSliderThumbRing
      ..color = accent,
  );
}

/// [paintSliderThumb] as a Material slider thumb.
class AppSliderThumbShape extends SliderComponentShape {
  const AppSliderThumbShape();

  @override
  Size getPreferredSize(bool isEnabled, bool isDiscrete) => const Size.fromRadius(kSliderThumbRadius);

  @override
  void paint(
    PaintingContext context,
    Offset center, {
    required Animation<double> activationAnimation,
    required Animation<double> enableAnimation,
    required bool isDiscrete,
    required TextPainter labelPainter,
    required RenderBox parentBox,
    required SliderThemeData sliderTheme,
    required TextDirection textDirection,
    required double value,
    required double textScaleFactor,
    required Size sizeWithOverflow,
  }) {
    final enabled = enableAnimation.value > 0.5;
    final accent = enabled
        ? (sliderTheme.activeTrackColor ?? AppColors.sliderFallback)
        : (sliderTheme.disabledActiveTrackColor ?? AppColors.inactiveGrey);
    paintSliderThumb(context.canvas, center, accent);
  }
}

/// The Material slider theme of the whole app (set in `AppTheme`).
SliderThemeData appSliderTheme(ColorScheme cs) {
  final rail = sliderRailColor(cs);
  return SliderThemeData(
    trackHeight: kSliderTrackHeight,
    trackShape: const RoundedRectSliderTrackShape(),
    thumbShape: const AppSliderThumbShape(),
    overlayShape: const RoundSliderOverlayShape(overlayRadius: 18),
    activeTrackColor: cs.primary,
    inactiveTrackColor: rail,
    disabledActiveTrackColor: cs.onSurface.withOpacity(0.38),
    disabledInactiveTrackColor: cs.onSurface.withOpacity(0.14),
    thumbColor: Colors.white,
    overlayColor: cs.primary.withOpacity(0.12),
    activeTickMarkColor: cs.onPrimary.withOpacity(0.6),
    inactiveTickMarkColor: cs.primary.withOpacity(0.45),
    valueIndicatorColor: cs.primary,
    valueIndicatorTextStyle: TextStyle(color: cs.onPrimary, fontSize: 12),
  );
}
