import 'package:flutter/material.dart';
import '../../app/theme/colors.dart';
import '../../core/models/editor_element_model.dart';
import 'shape_renderer.dart';

/// Small outline drawing of a shape kind (used by the shape picker and the
/// Shape type chooser). Drawn with the same path code as the canvas.
class ShapeThumb extends StatelessWidget {
  const ShapeThumb({super.key, required this.kind, this.size = 40, this.color});

  final ShapeKind kind;
  final double size;
  final Color? color;

  @override
  Widget build(BuildContext context) => SizedBox(
        width: size,
        height: size,
        child: CustomPaint(
          painter: _ThumbPainter(kind, color ?? AppColors.shapeGallery),
        ),
      );
}

class _ThumbPainter extends CustomPainter {
  _ThumbPainter(this.kind, this.color);
  final ShapeKind kind;
  final Color color;

  @override
  void paint(Canvas canvas, Size size) {
    final box = size.shortestSide * 0.82;
    final e = EditorElement(id: 't', type: ElementType.shape, w: box, h: box, shape: kind);
    canvas.translate(size.width / 2, size.height / 2);
    canvas.drawPath(shapePath(e), Paint()..color = color);
  }

  @override
  bool shouldRepaint(covariant _ThumbPainter old) => old.kind != kind || old.color != color;
}
