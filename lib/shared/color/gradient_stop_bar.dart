import 'package:flutter/material.dart';
import '../../core/models/gradient_model.dart';
import 'paint_thumb.dart';
import '../../app/theme/colors.dart';

/// Horizontal gradient bar with draggable colour-stop pins underneath.
/// Tap a pin to select it; tap the selected pin again to edit its colour.
class GradientStopBar extends StatefulWidget {
  const GradientStopBar({
    super.key,
    required this.spec,
    required this.selected,
    required this.onSelect,
    required this.onMove,
    required this.onEditColor,
  });

  final GradientSpec spec;
  final GradientStop? selected;
  final ValueChanged<GradientStop> onSelect;
  final void Function(GradientStop stop, double pos) onMove;
  final VoidCallback onEditColor;

  static const double _pad = 24;
  static const double barH = 34;

  @override
  State<GradientStopBar> createState() => _GradientStopBarState();
}

class _GradientStopBarState extends State<GradientStopBar> {
  GradientStop? _active;
  bool _wasSelected = false;
  bool _moved = false;

  @override
  Widget build(BuildContext context) {
    final spec = widget.spec;
    return LayoutBuilder(builder: (context, cons) {
      final w = cons.maxWidth;
      const pad = GradientStopBar._pad;
      double xOf(GradientStop s) => pad + s.pos * (w - 2 * pad);
      GradientStop nearest(double dx) {
        var best = spec.stops.first;
        for (final s in spec.stops) {
          if ((xOf(s) - dx).abs() < (xOf(best) - dx).abs()) best = s;
        }
        return best;
      }

      return GestureDetector(
        behavior: HitTestBehavior.opaque,
        onPanDown: (d) {
          _active = nearest(d.localPosition.dx);
          _wasSelected = identical(_active, widget.selected);
          _moved = false;
          widget.onSelect(_active!);
        },
        onPanUpdate: (d) {
          final s = _active;
          if (s == null) return;
          _moved = true;
          widget.onMove(s, ((d.localPosition.dx - pad) / (w - 2 * pad)).clamp(0.0, 1.0).toDouble());
        },
        onPanEnd: (_) => _active = null,
        onTapUp: (_) {
          if (_wasSelected && !_moved) widget.onEditColor();
        },
        child: SizedBox(
          height: GradientStopBar.barH + 46,
          width: w,
          child: CustomPaint(painter: _BarPainter(spec, widget.selected, Theme.of(context).colorScheme.primary)),
        ),
      );
    });
  }
}

class _BarPainter extends CustomPainter {
  _BarPainter(this.spec, this.selected, this.accent);
  final GradientSpec spec;
  final GradientStop? selected;
  final Color accent;

  @override
  void paint(Canvas canvas, Size size) {
    const pad = GradientStopBar._pad;
    final bar = Rect.fromLTWH(pad, 4, size.width - 2 * pad, GradientStopBar.barH);
    final rr = RRect.fromRectAndRadius(bar, const Radius.circular(8));
    canvas.save();
    canvas.clipRRect(rr);
    paintChecker(canvas, bar, cell: 8);
    final sorted = spec.stops.toList()..sort((a, b) => a.pos.compareTo(b.pos));
    canvas.drawRect(
      bar,
      Paint()
        ..shader = LinearGradient(
          colors: [for (final s in sorted) s.flutterColor],
          stops: [for (final s in sorted) s.pos],
        ).createShader(bar),
    );
    canvas.restore();
    canvas.drawRRect(rr, Paint()..style = PaintingStyle.stroke..color = AppColors.black40);

    // unselected first, selected on top
    final order = [...spec.stops.where((s) => !identical(s, selected)), ...spec.stops.where((s) => identical(s, selected))];
    for (final s in order) {
      final isSel = identical(s, selected);
      final x = pad + s.pos * bar.width;
      final top = bar.bottom + 2;
      final tri = Path()
        ..moveTo(x, top)
        ..lineTo(x - 7, top + 9)
        ..lineTo(x + 7, top + 9)
        ..close();
      canvas.drawPath(tri, Paint()..color = isSel ? accent : AppColors.inactiveGrey);
      final box = Rect.fromCenter(center: Offset(x, top + 9 + 14), width: isSel ? 30 : 26, height: isSel ? 30 : 26);
      final br = RRect.fromRectAndRadius(box, const Radius.circular(6));
      canvas.save();
      canvas.clipRRect(br);
      paintChecker(canvas, box, cell: 6);
      canvas.drawRect(box, Paint()..color = s.flutterColor);
      canvas.restore();
      canvas.drawRRect(
        br,
        Paint()
          ..style = PaintingStyle.stroke
          ..strokeWidth = isSel ? 3 : 1.5
          ..color = isSel ? accent : AppColors.inactiveGrey,
      );
    }
  }

  @override
  bool shouldRepaint(covariant _BarPainter old) => true;
}
