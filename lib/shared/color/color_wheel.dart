import 'dart:math' as math;
import 'package:flutter/gestures.dart';
import 'package:flutter/material.dart';
import '../../app/theme/colors.dart';

/// Radius of the white centre, as a share of the field's height. Inside it the
/// saturation grows from 0 (middle) to 1; outside it every point is full colour.
/// The painter and the touch maths both use it, so the colour picked is exactly
/// the colour under the thumb.
const double _kWhiteRadius = 0.36;

/// Wide rounded-rectangle hue / saturation field (reference design): every
/// hue around the centre, white in the middle, full colour at the edges.
/// Brightness (value) is a separate slider and never changes the field.
class ColorWheel extends StatefulWidget {
  const ColorWheel({super.key, required this.hsv, required this.onChanged});

  final HSVColor hsv;
  final ValueChanged<HSVColor> onChanged;

  @override
  State<ColorWheel> createState() => _ColorWheelState();
}

class _ColorWheelState extends State<ColorWheel> {
  int? _pointer;

  /// Where the finger last was (from the centre) and the colour it gave: the
  /// thumb stays under the finger, also outside the white centre.
  Offset _touch = Offset.zero;
  double? _hue, _sat;

  void _pick(Offset local, Size size) {
    final half = Offset(size.width / 2, size.height / 2);
    var v = local - half;
    v = Offset(v.dx.clamp(-half.dx, half.dx).toDouble(),
        v.dy.clamp(-half.dy, half.dy).toDouble());
    final sat =
        (v.distance / (size.height * _kWhiteRadius)).clamp(0.0, 1.0).toDouble();
    final hue = (math.atan2(v.dy, v.dx) * 180 / math.pi + 360) % 360;
    _touch = v;
    _hue = hue;
    _sat = sat;
    var next = widget.hsv.withHue(hue).withSaturation(sat);
    // Black or "no colour" would stay invisible whatever is picked here.
    if (next.value < 0.05) next = next.withValue(1);
    if (next.alpha == 0) next = next.withAlpha(1);
    widget.onChanged(next);
  }

  Offset _thumb(Size size) {
    final hsv = widget.hsv;
    final half = Offset(size.width / 2, size.height / 2);
    if (hsv.hue == _hue && hsv.saturation == _sat) return half + _touch;
    // Set from outside (slider, HEX, eyedropper).
    final a = hsv.hue * math.pi / 180;
    final r = hsv.saturation * size.height * _kWhiteRadius;
    return half + Offset(math.cos(a) * r, math.sin(a) * r);
  }

  @override
  Widget build(BuildContext context) {
    return LayoutBuilder(builder: (context, cons) {
      final w = cons.maxWidth;
      final size = Size(w, w * 0.52);
      return RawGestureDetector(
        // Takes the touch at once: no drag "slop", nothing else can steal it.
        gestures: <Type, GestureRecognizerFactory>{
          EagerGestureRecognizer:
              GestureRecognizerFactoryWithHandlers<EagerGestureRecognizer>(
                  EagerGestureRecognizer.new, (_) {}),
        },
        child: Listener(
          behavior: HitTestBehavior.opaque,
          onPointerDown: (d) {
            if (_pointer != null) return;
            _pointer = d.pointer;
            _pick(d.localPosition, size);
          },
          onPointerMove: (d) {
            if (d.pointer == _pointer) _pick(d.localPosition, size);
          },
          onPointerUp: (d) {
            if (d.pointer == _pointer) _pointer = null;
          },
          onPointerCancel: (d) {
            if (d.pointer == _pointer) _pointer = null;
          },
          child: SizedBox.fromSize(
            size: size,
            child: Stack(clipBehavior: Clip.none, children: [
              const Positioned.fill(
                child: RepaintBoundary(
                    child: CustomPaint(painter: _FieldPainter())),
              ),
              Positioned.fill(
                child: CustomPaint(painter: _ThumbPainter(_thumb(size))),
              ),
            ]),
          ),
        ),
      );
    });
  }
}

/// The colour field itself: never changes, so it is painted only once.
class _FieldPainter extends CustomPainter {
  const _FieldPainter();

  @override
  void paint(Canvas canvas, Size size) {
    final rect = Offset.zero & size;
    final hues = [
      for (var i = 0; i <= 6; i++)
        HSVColor.fromAHSV(1, (i * 60) % 360, 1, 1).toColor()
    ];
    canvas.save();
    canvas.clipRRect(
        RRect.fromRectAndRadius(rect, const Radius.circular(20)));
    canvas.drawRect(
        rect, Paint()..shader = SweepGradient(colors: hues).createShader(rect));
    final white = Rect.fromCircle(
        center: rect.center, radius: size.height * _kWhiteRadius);
    canvas.drawRect(
      rect,
      Paint()
        ..shader = RadialGradient(
          colors: [Colors.white, Colors.white.withValues(alpha: 0)],
        ).createShader(white),
    );
    canvas.restore();
  }

  @override
  bool shouldRepaint(covariant _FieldPainter old) => false;
}

/// White disc with a thin dark outline (reference design).
class _ThumbPainter extends CustomPainter {
  const _ThumbPainter(this.at);
  final Offset at;

  @override
  void paint(Canvas canvas, Size size) {
    canvas.drawCircle(at, 16.5, Paint()..color = Colors.white);
    canvas.drawCircle(
      at,
      16.5,
      Paint()
        ..style = PaintingStyle.stroke
        ..strokeWidth = 1.4
        ..color = AppColors.grey444,
    );
  }

  @override
  bool shouldRepaint(covariant _ThumbPainter old) => old.at != at;
}
