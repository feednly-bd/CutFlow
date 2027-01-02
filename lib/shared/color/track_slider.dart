import 'package:flutter/material.dart';
import '../widgets/thumb_drag.dart';
import 'paint_thumb.dart';
import '../../app/theme/colors.dart';

/// One bar of the colour popup (reference design): a round − button, a track
/// showing a colour ramp with a white thumb (value 0..1), a round + button.
class TrackSlider extends StatelessWidget {
  const TrackSlider({
    super.key,
    required this.value,
    required this.colors,
    required this.onChanged,
    this.checker = false,
    this.step = 0.01,
  });

  final double value;
  final List<Color> colors;
  final ValueChanged<double> onChanged;
  final bool checker;

  /// How far one tap on − / + moves the value.
  final double step;

  static const double height = 32.6;
  static const double _pad = 16;
  static const double _trackInset = 48;

  void _nudge(double d) {
    final next = ((value + d) * 1e6).round() / 1e6;
    onChanged(next.clamp(0.0, 1.0).toDouble());
  }

  @override
  Widget build(BuildContext context) {
    return SizedBox(
      height: height,
      child: Stack(
        clipBehavior: Clip.none,
        children: [
          Positioned(
            left: 0,
            top: 0,
            child: _StepButton(
                plus: false,
                onTap: value > 0 ? () => _nudge(-step) : null),
          ),
          Positioned(
            right: 0,
            top: 0,
            child: _StepButton(
                plus: true, onTap: value < 1 ? () => _nudge(step) : null),
          ),
          Positioned(
            left: _trackInset - _pad,
            right: _trackInset - _pad,
            top: 0,
            bottom: 0,
            child: ThumbDrag(
              thumbX: (w) => _pad + value.clamp(0.0, 1.0) * (w - 2 * _pad),
              onMove: (x, w) => onChanged(
                  ((x - _pad) / (w - 2 * _pad)).clamp(0.0, 1.0).toDouble()),
              child: CustomPaint(
                  size: Size.infinite,
                  painter: _TrackPainter(value, colors, checker)),
            ),
          ),
        ],
      ),
    );
  }
}

class _StepButton extends StatelessWidget {
  const _StepButton({required this.plus, required this.onTap});
  final bool plus;
  final VoidCallback? onTap;

  @override
  Widget build(BuildContext context) => Semantics(
        button: true,
        label: plus ? 'Increase' : 'Decrease',
        child: GestureDetector(
          behavior: HitTestBehavior.opaque,
          onTap: onTap,
          child: CustomPaint(
            size: const Size.square(TrackSlider.height),
            painter: _StepPainter(plus, onTap != null),
          ),
        ),
      );
}

class _StepPainter extends CustomPainter {
  _StepPainter(this.plus, this.enabled);
  final bool plus, enabled;

  @override
  void paint(Canvas canvas, Size size) {
    final c = size.center(Offset.zero);
    canvas.drawCircle(
      c,
      size.width / 2 - 0.5,
      Paint()
        ..style = PaintingStyle.stroke
        ..color = AppColors.labelGrey.withValues(alpha: 0.12),
    );
    final line = Paint()
      ..strokeWidth = 1.8
      ..strokeCap = StrokeCap.round
      ..color = AppColors.labelGrey.withValues(alpha: enabled ? 1 : 0.3);
    canvas.drawLine(c.translate(-11.5, 0), c.translate(11.5, 0), line);
    if (plus) {
      canvas.drawLine(c.translate(0, -11.5), c.translate(0, 11.5), line);
    }
  }

  @override
  bool shouldRepaint(covariant _StepPainter old) =>
      old.enabled != enabled || old.plus != plus;
}

class _TrackPainter extends CustomPainter {
  _TrackPainter(this.value, this.colors, this.checker);
  final double value;
  final List<Color> colors;
  final bool checker;

  @override
  void paint(Canvas canvas, Size size) {
    const pad = TrackSlider._pad;
    final track = Rect.fromLTWH(
        pad, size.height / 2 - 12.5, size.width - 2 * pad, 25);
    final rr = RRect.fromRectAndRadius(track, const Radius.circular(5));
    canvas.save();
    canvas.clipRRect(rr);
    if (checker) paintChecker(canvas, track, cell: 6.5);
    canvas.drawRect(track,
        Paint()..shader = LinearGradient(colors: colors).createShader(track));
    canvas.restore();
    canvas.drawRRect(
        rr,
        Paint()
          ..style = PaintingStyle.stroke
          ..color = AppColors.black20);
    final at = Offset(
        pad + value.clamp(0.0, 1.0) * track.width, size.height / 2);
    canvas.drawCircle(
      at.translate(0, 1),
      16,
      Paint()
        ..color = AppColors.black25
        ..maskFilter = const MaskFilter.blur(BlurStyle.normal, 2.5),
    );
    canvas.drawCircle(at, 15.4, Paint()..color = Colors.white);
    canvas.drawCircle(
      at,
      14.3,
      Paint()
        ..style = PaintingStyle.stroke
        ..strokeWidth = 2.3
        ..color = AppColors.labelGrey,
    );
  }

  @override
  bool shouldRepaint(covariant _TrackPainter old) =>
      old.value != value ||
      old.checker != checker ||
      old.colors.first != colors.first ||
      old.colors.last != colors.last;
}
