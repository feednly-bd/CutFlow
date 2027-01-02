import 'package:flutter/material.dart';
import '../../core/models/editor_element_model.dart';
import '../../core/services/render_service.dart';
import 'layer_geometry.dart';
import '../../app/theme/colors.dart';

/// Every layer preview has exactly this size.
const double kLayerThumbW = 56;
const double kLayerThumbH = 56;

/// Live preview of one layer: the real drawing code of the canvas, scaled to
/// fit (aspect ratio kept) on a checkerboard so transparency is visible.
///
/// It is rebuilt with the layer list on every editor change, so it can never
/// show an old picture.
class LayerThumb extends StatelessWidget {
  const LayerThumb({super.key, required this.element, required this.assetsDir});

  final EditorElement element;
  final String assetsDir;

  @override
  Widget build(BuildContext context) {
    final cs = Theme.of(context).colorScheme;
    return RepaintBoundary(
      child: Container(
        width: kLayerThumbW,
        height: kLayerThumbH,
        decoration: BoxDecoration(
          border: Border.all(color: cs.outline, width: 1),
        ),
        child: ClipRect(
          child: CustomPaint(
            size: const Size(kLayerThumbW - 2, kLayerThumbH - 2),
            painter: _ThumbPainter(element, assetsDir),
          ),
        ),
      ),
    );
  }
}

class _ThumbPainter extends CustomPainter {
  _ThumbPainter(this.e, this.dir);

  final EditorElement e;
  final String dir;

  static const double _cell = 7;
  static const double _pad = 3;

  @override
  void paint(Canvas canvas, Size size) {
    _checker(canvas, size);
    final b = layerPaintBounds(e);
    if (!b.isFinite || b.width <= 0 || b.height <= 0) return;
    final box = Rect.fromLTWH(_pad, _pad, size.width - 2 * _pad, size.height - 2 * _pad);
    final k = fitScale(b.width, b.height, box.width, box.height);
    canvas.save();
    canvas.clipRect(Offset.zero & size);
    canvas.translate(box.center.dx, box.center.dy);
    canvas.scale(k);
    canvas.translate(-b.center.dx, -b.center.dy);
    paintElement(canvas, e, dir);
    canvas.restore();
  }

  void _checker(Canvas canvas, Size size) {
    final a = Paint()..color = AppColors.checkerLight;
    final d = Paint()..color = AppColors.checkerDark;
    canvas.drawRect(Offset.zero & size, a);
    for (var y = 0; y * _cell < size.height; y++) {
      for (var x = 0; x * _cell < size.width; x++) {
        if ((x + y).isOdd) {
          canvas.drawRect(Rect.fromLTWH(x * _cell, y * _cell, _cell, _cell), d);
        }
      }
    }
  }

  // The layer is edited in place, so identity says nothing: always repaint.
  @override
  bool shouldRepaint(covariant _ThumbPainter old) => true;
}
