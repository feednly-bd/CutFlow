import 'package:flutter/material.dart';
import '../../core/models/gradient_model.dart';
import '../../core/services/paint_service.dart';
import '../../shared/icons/icons.dart';
import '../../app/theme/colors.dart';

/// Paints the transparency checkerboard inside [r].
void paintChecker(Canvas canvas, Rect r, {double cell = 8}) {
  canvas.save();
  canvas.clipRect(r);
  canvas.drawRect(r, Paint()..color = AppColors.white);
  final dark = Paint()..color = AppColors.checkerGrey;
  var row = 0;
  for (var y = r.top; y < r.bottom; y += cell, row++) {
    var col = 0;
    for (var x = r.left; x < r.right; x += cell, col++) {
      if ((row + col).isOdd)
        canvas.drawRect(Rect.fromLTWH(x, y, cell, cell), dark);
    }
  }
  canvas.restore();
}

class _ThumbPainter extends CustomPainter {
  _ThumbPainter(this.solid, this.gradient);
  final int? solid;
  final GradientSpec? gradient;

  @override
  void paint(Canvas canvas, Size size) {
    final r = Offset.zero & size;
    paintChecker(canvas, r, cell: size.shortestSide > 40 ? 8 : 5);
    if (gradient != null) {
      canvas.drawRect(r, Paint()..shader = gradientShader(gradient!, r));
    } else if (solid != null) {
      canvas.drawRect(r, Paint()..color = Color(solid!));
    }
  }

  @override
  bool shouldRepaint(covariant _ThumbPainter old) =>
      old.solid != solid || old.gradient != gradient || gradient != null;
}

/// Small preview of a solid colour or gradient (with checkerboard behind).
class PaintThumb extends StatelessWidget {
  const PaintThumb({
    super.key,
    this.solid,
    this.gradient,
    this.size = 44,
    this.circle = false,
    this.radius = 10,
    this.selected = false,
    this.none = false,
  });

  final int? solid;
  final GradientSpec? gradient;
  final double size;
  final bool circle;
  final double radius;
  final bool selected;

  /// Draws the "no colour" mark instead of a colour.
  final bool none;

  @override
  Widget build(BuildContext context) {
    final cs = Theme.of(context).colorScheme;
    final shape = circle ? BoxShape.circle : BoxShape.rectangle;
    final br = circle ? null : BorderRadius.circular(radius);
    return Container(
      width: size,
      height: size,
      decoration: BoxDecoration(
        shape: shape,
        borderRadius: br,
        border: Border.all(
            color: selected
                ? AppPalette.of(context).primaryButton
                : cs.outlineVariant,
            width: selected ? 3 : 1),
      ),
      child: ClipPath(
        clipper: _ThumbClip(circle, radius),
        child: none
            ? Center(child: AppIcon(AppIcons.block))
            : CustomPaint(painter: _ThumbPainter(solid, gradient)),
      ),
    );
  }
}

class _ThumbClip extends CustomClipper<Path> {
  _ThumbClip(this.circle, this.radius);
  final bool circle;
  final double radius;

  @override
  Path getClip(Size size) => circle
      ? (Path()..addOval(Offset.zero & size))
      : (Path()
        ..addRRect(RRect.fromRectAndRadius(
            Offset.zero & size, Radius.circular(radius))));

  @override
  bool shouldReclip(covariant _ThumbClip old) =>
      old.circle != circle || old.radius != radius;
}
