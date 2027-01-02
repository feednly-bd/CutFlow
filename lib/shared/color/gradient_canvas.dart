import 'dart:math' as math;
import 'package:flutter/material.dart';
import '../../core/models/gradient_model.dart';
import '../../core/services/paint_service.dart';
import 'paint_thumb.dart';
import '../../app/theme/colors.dart';

/// Large interactive gradient preview. Drag the two handles to move the
/// gradient line (linear) or the centre / radius (radial).
class GradientCanvas extends StatefulWidget {
  const GradientCanvas({
    super.key,
    required this.spec,
    required this.aspect,
    required this.onChanged,
    this.zoom = 0.88,
    this.selectedColor,
  });

  final GradientSpec spec;

  /// Width / height of the object being painted.
  final double aspect;
  final VoidCallback onChanged;

  /// Fraction (0.5..1) of the available area used by the preview.
  final double zoom;

  /// ARGB of the selected stop (drawn inside the active handle).
  final int? selectedColor;

  @override
  State<GradientCanvas> createState() => _GradientCanvasState();
}

class _GradientCanvasState extends State<GradientCanvas> {
  int _drag = -1; // 0 = start, 1 = end
  Offset _grab = Offset.zero;

  Rect _rect(Size s) {
    final maxW = s.width - 36, maxH = s.height - 36;
    var w = maxW, h = maxW / widget.aspect;
    if (h > maxH) {
      h = maxH;
      w = h * widget.aspect;
    }
    w *= widget.zoom;
    h *= widget.zoom;
    return Rect.fromCenter(center: s.center(Offset.zero), width: w, height: h);
  }

  Offset _px(Rect r, Offset n) => Offset(r.left + n.dx * r.width, r.top + n.dy * r.height);

  @override
  Widget build(BuildContext context) {
    return LayoutBuilder(builder: (context, cons) {
      final size = Size(cons.maxWidth, cons.maxHeight);
      final r = _rect(size);
      final g = widget.spec;

      void down(Offset p) {
        final a = _px(r, g.start), b = _px(r, g.end);
        _drag = (p - a).distance <= (p - b).distance ? 0 : 1;
        _grab = (_drag == 0 ? a : b) - p;
      }

      void move(Offset p) {
        if (_drag < 0) return;
        final t = p + _grab;
        final n = Offset(
          ((t.dx - r.left) / r.width).clamp(0.0, 1.0).toDouble(),
          ((t.dy - r.top) / r.height).clamp(0.0, 1.0).toDouble(),
        );
        if (_drag == 0) {
          g.start = n;
        } else {
          g.end = n;
        }
        widget.onChanged();
      }

      return GestureDetector(
        behavior: HitTestBehavior.opaque,
        onPanDown: (d) => down(d.localPosition),
        onPanUpdate: (d) => move(d.localPosition),
        onPanEnd: (_) => _drag = -1,
        onPanCancel: () => _drag = -1,
        child: CustomPaint(
          size: size,
          painter: _CanvasPainter(g, r, widget.selectedColor),
        ),
      );
    });
  }
}

class _CanvasPainter extends CustomPainter {
  _CanvasPainter(this.g, this.r, this.sel);
  final GradientSpec g;
  final Rect r;
  final int? sel;

  @override
  void paint(Canvas canvas, Size size) {
    paintChecker(canvas, r);
    canvas.drawRect(r, Paint()..shader = gradientShader(g, r));
    canvas.drawRect(r, Paint()..style = PaintingStyle.stroke..color = AppColors.black33);

    Offset px(Offset n) => Offset(r.left + n.dx * r.width, r.top + n.dy * r.height);
    final a = px(g.start), b = px(g.end);

    final dark = Paint()
      ..style = PaintingStyle.stroke
      ..strokeWidth = 4
      ..color = AppColors.black40;
    final light = Paint()
      ..style = PaintingStyle.stroke
      ..strokeWidth = 2
      ..color = Colors.white;

    if (g.kind == GradientKind.radial) {
      final rad = (b - a).distance;
      canvas.save();
      canvas.clipRect(r);
      canvas.drawCircle(a, rad, dark..strokeWidth = 3);
      canvas.drawCircle(a, rad, light..strokeWidth = 1.5);
      canvas.restore();
    }

    canvas.drawLine(a, b, dark..strokeWidth = 4);
    canvas.drawLine(a, b, light..strokeWidth = 2);

    // direction chevrons at 25 / 50 / 75 %
    final d = b - a;
    if (d.distance > 60) {
      final ang = math.atan2(d.dy, d.dx);
      for (final t in [0.3, 0.55, 0.8]) {
        final c = a + d * t;
        final p1 = c + Offset(math.cos(ang + 2.6), math.sin(ang + 2.6)) * 9;
        final p2 = c + Offset(math.cos(ang - 2.6), math.sin(ang - 2.6)) * 9;
        final path = Path()
          ..moveTo(p1.dx, p1.dy)
          ..lineTo(c.dx, c.dy)
          ..lineTo(p2.dx, p2.dy);
        canvas.drawPath(path, dark..strokeWidth = 4);
        canvas.drawPath(path, light..strokeWidth = 2);
      }
    }

    void handle(Offset c, Color fill) {
      canvas.drawCircle(c, 21, Paint()..color = AppColors.black27..maskFilter = const MaskFilter.blur(BlurStyle.normal, 4));
      canvas.drawCircle(c, 20, Paint()..color = AppColors.knobFill);
      canvas.drawCircle(c, 20, Paint()..style = PaintingStyle.stroke..color = AppColors.grey888);
      canvas.drawCircle(c, 8, Paint()..color = fill);
      canvas.drawCircle(c, 8, Paint()..style = PaintingStyle.stroke..strokeWidth = 2..color = AppColors.grey444);
    }

    handle(a, g.stops.first.flutterColor.withValues(alpha: 1));
    handle(b, g.stops.last.flutterColor.withValues(alpha: 1));
  }

  @override
  bool shouldRepaint(covariant _CanvasPainter old) => true;
}
