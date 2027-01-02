import 'dart:math' as math;
import 'dart:ui' as ui;
import 'package:flutter/gestures.dart';
import 'package:flutter/material.dart';
import 'freeform_crop_controller.dart';
import 'freeform_crop_geometry.dart';
import '../../app/theme/colors.dart';

enum _Mode { none, handle, move, pan, pinch }

class _Hit {
  const _Hit(this.mode, [this.handle]);
  final _Mode mode;
  final CropHandle? handle;
}

/// The crop canvas: picture, dimmed outside, 3x3 grid and 8 draggable handles.
///
/// Uses raw pointer events, so touch (Android / iPhone / tablet), stylus and
/// mouse all work the same way. Inside the box = move it, on a handle / side =
/// resize, outside = pan (when zoomed), two fingers or mouse wheel = zoom.
class FreeformCropView extends StatefulWidget {
  const FreeformCropView({super.key, required this.controller, required this.image});

  final FreeformCropController controller;
  final ui.Image image;

  @override
  State<FreeformCropView> createState() => _FreeformCropViewState();
}

class _FreeformCropViewState extends State<FreeformCropView> {
  FreeformCropController get c => widget.controller;

  final Map<int, Offset> _ptrs = {};
  _Mode _mode = _Mode.none;
  CropHandle? _handle;
  Rect _startCrop = const Rect.fromLTRB(0, 0, 1, 1);
  Offset _startPos = Offset.zero;
  double _startScale = 1;
  Offset _lastPos = Offset.zero;
  double _lastDist = 1;
  Offset _lastCenter = Offset.zero;
  MouseCursor _cursor = SystemMouseCursors.basic;

  // ───────────── hit testing ─────────────

  _Hit _hit(Offset p) {
    final r = c.cropScreen;
    final minSide = math.min(r.width, r.height);
    // Big enough for a finger, but never so big that handles overlap.
    final hitR = (minSide / 3).clamp(18.0, 30.0).toDouble();

    CropHandle? best;
    var bestD = double.infinity;
    for (final h in CropHandle.values) {
      final d = (handlePoint(r, h) - p).distance;
      if (d < bestD) {
        bestD = d;
        best = h;
      }
    }
    if (best != null && bestD <= hitR) return _Hit(_Mode.handle, best);

    // A thin band along each side also resizes (easier than hitting the middle dot).
    final band = math.min(hitR * 0.7, minSide / 4);
    if (r.inflate(band).contains(p) && !r.deflate(band).contains(p)) {
      final dl = (p.dx - r.left).abs();
      final dr = (p.dx - r.right).abs();
      final dt = (p.dy - r.top).abs();
      final db = (p.dy - r.bottom).abs();
      final m = math.min(math.min(dl, dr), math.min(dt, db));
      if (m == dl) return const _Hit(_Mode.handle, CropHandle.left);
      if (m == dr) return const _Hit(_Mode.handle, CropHandle.right);
      if (m == dt) return const _Hit(_Mode.handle, CropHandle.top);
      return const _Hit(_Mode.handle, CropHandle.bottom);
    }

    if (r.contains(p)) return const _Hit(_Mode.move);
    if (c.zoom > 1.001) return const _Hit(_Mode.pan);
    return const _Hit(_Mode.none);
  }

  MouseCursor _cursorFor(_Hit h) {
    switch (h.mode) {
      case _Mode.move:
        return SystemMouseCursors.move;
      case _Mode.pan:
        return SystemMouseCursors.grab;
      case _Mode.handle:
        final k = h.handle!;
        if (k == CropHandle.topLeft || k == CropHandle.bottomRight) {
          return SystemMouseCursors.resizeUpLeftDownRight;
        }
        if (k == CropHandle.topRight || k == CropHandle.bottomLeft) {
          return SystemMouseCursors.resizeUpRightDownLeft;
        }
        if (k == CropHandle.top || k == CropHandle.bottom) return SystemMouseCursors.resizeUpDown;
        return SystemMouseCursors.resizeLeftRight;
      default:
        return SystemMouseCursors.basic;
    }
  }

  // ───────────── pointer events ─────────────

  void _beginPinch() {
    final pts = _ptrs.values.take(2).toList();
    _lastDist = math.max(1.0, (pts[0] - pts[1]).distance);
    _lastCenter = (pts[0] + pts[1]) / 2;
    _mode = _Mode.pinch;
    _handle = null;
  }

  void _down(PointerDownEvent e) {
    _ptrs[e.pointer] = e.localPosition;
    if (_ptrs.length == 2) {
      _beginPinch();
      return;
    }
    if (_ptrs.length > 2) return;
    final hit = _hit(e.localPosition);
    _mode = hit.mode;
    _handle = hit.handle;
    _startPos = e.localPosition;
    _lastPos = e.localPosition;
    _startCrop = c.crop;
    _startScale = c.scale;
  }

  void _move(PointerMoveEvent e) {
    if (!_ptrs.containsKey(e.pointer)) return;
    _ptrs[e.pointer] = e.localPosition;
    switch (_mode) {
      case _Mode.pinch:
        if (_ptrs.length < 2) return;
        final pts = _ptrs.values.take(2).toList();
        final dist = math.max(1.0, (pts[0] - pts[1]).distance);
        final center = (pts[0] + pts[1]) / 2;
        c.zoomBy(dist / _lastDist, focal: center);
        c.panBy(center - _lastCenter);
        _lastDist = dist;
        _lastCenter = center;
        break;
      case _Mode.handle:
        final d = (e.localPosition - _startPos) / _startScale;
        c.resizeFrom(_startCrop, _handle!, d);
        break;
      case _Mode.move:
        final d = (e.localPosition - _startPos) / _startScale;
        c.moveFrom(_startCrop, d);
        break;
      case _Mode.pan:
        c.panBy(e.localPosition - _lastPos);
        _lastPos = e.localPosition;
        break;
      case _Mode.none:
        break;
    }
  }

  void _up(PointerEvent e) {
    _ptrs.remove(e.pointer);
    // After a pinch the remaining finger must not start a drag (it would jump).
    _mode = _Mode.none;
    _handle = null;
  }

  void _hover(PointerHoverEvent e) {
    final cur = _cursorFor(_hit(e.localPosition));
    if (cur != _cursor) setState(() => _cursor = cur);
  }

  void _signal(PointerSignalEvent s) {
    if (s is PointerScrollEvent) {
      c.zoomBy(s.scrollDelta.dy < 0 ? 1.1 : 1 / 1.1, focal: s.localPosition);
    }
  }

  @override
  Widget build(BuildContext context) {
    return LayoutBuilder(
      builder: (context, cons) {
        c.setViewport(Size(cons.maxWidth, cons.maxHeight));
        return MouseRegion(
          cursor: _cursor,
          onHover: _hover,
          child: Listener(
            behavior: HitTestBehavior.opaque,
            onPointerDown: _down,
            onPointerMove: _move,
            onPointerUp: _up,
            onPointerCancel: _up,
            onPointerSignal: _signal,
            child: ClipRect(
              child: CustomPaint(
                size: Size.infinite,
                painter: _CropPainter(c, widget.image),
              ),
            ),
          ),
        );
      },
    );
  }
}

class _CropPainter extends CustomPainter {
  _CropPainter(this.c, this.image) : super(repaint: c);

  final FreeformCropController c;
  final ui.Image image;

  @override
  void paint(Canvas canvas, Size size) {
    c.setViewport(size);
    final ir = c.imageRect;

    // 1. The picture: flips first, then the quarter turns.
    final turned = c.turns.isOdd;
    final dw = turned ? ir.height : ir.width;
    final dh = turned ? ir.width : ir.height;
    canvas.save();
    canvas.clipRect(Offset.zero & size);
    canvas.translate(ir.center.dx, ir.center.dy);
    canvas.rotate(c.turns * math.pi / 2);
    canvas.scale(c.flipH ? -1.0 : 1.0, c.flipV ? -1.0 : 1.0);
    canvas.drawImageRect(
      image,
      Rect.fromLTWH(0, 0, image.width.toDouble(), image.height.toDouble()),
      Rect.fromCenter(center: Offset.zero, width: dw, height: dh),
      Paint()
        ..filterQuality = FilterQuality.high
        ..isAntiAlias = true,
    );
    canvas.restore();

    final cr = c.cropScreen;

    // 2. Dim everything outside the box (only over the picture). With a corner
    // radius the box itself is drawn rounded, so the result can be seen live.
    final rr = RRect.fromRectAndRadius(cr, Radius.circular(c.radiusPct / 100 * math.min(cr.width, cr.height) / 2));
    canvas.drawPath(
      Path()
        ..fillType = PathFillType.evenOdd
        ..addRect(ir.intersect(Offset.zero & size))
        ..addRRect(rr),
      Paint()..color = AppColors.scrim,
    );

    // 3. Rule-of-thirds grid + border.
    final grid = Paint()
      ..color = AppColors.white67
      ..style = PaintingStyle.stroke
      ..strokeWidth = 1;
    final gridShadow = Paint()
      ..color = AppColors.black27
      ..style = PaintingStyle.stroke
      ..strokeWidth = 2;
    for (var i = 1; i <= 2; i++) {
      final x = cr.left + cr.width * i / 3;
      final y = cr.top + cr.height * i / 3;
      canvas.drawLine(Offset(x, cr.top), Offset(x, cr.bottom), gridShadow);
      canvas.drawLine(Offset(cr.left, y), Offset(cr.right, y), gridShadow);
      canvas.drawLine(Offset(x, cr.top), Offset(x, cr.bottom), grid);
      canvas.drawLine(Offset(cr.left, y), Offset(cr.right, y), grid);
    }
    canvas.drawRRect(
      rr,
      Paint()
        ..color = Colors.white
        ..style = PaintingStyle.stroke
        ..strokeWidth = 1.5,
    );

    // 4. The 8 handles: corner brackets + side bars.
    final minSide = math.min(cr.width, cr.height);
    final cl = math.min(22.0, minSide / 3); // corner arm length
    final bl = math.min(28.0, minSide / 3); // side bar length
    final p = Path();
    for (final h in CropHandle.values) {
      final pt = handlePoint(cr, h);
      if (h.isCorner) {
        final sx = h.hasLeft ? 1.0 : -1.0;
        final sy = h.hasTop ? 1.0 : -1.0;
        p
          ..moveTo(pt.dx + sx * cl, pt.dy)
          ..lineTo(pt.dx, pt.dy)
          ..lineTo(pt.dx, pt.dy + sy * cl);
      } else if (h == CropHandle.top || h == CropHandle.bottom) {
        p
          ..moveTo(pt.dx - bl / 2, pt.dy)
          ..lineTo(pt.dx + bl / 2, pt.dy);
      } else {
        p
          ..moveTo(pt.dx, pt.dy - bl / 2)
          ..lineTo(pt.dx, pt.dy + bl / 2);
      }
    }
    canvas.drawPath(
      p,
      Paint()
        ..color = AppColors.black40
        ..style = PaintingStyle.stroke
        ..strokeWidth = 7
        ..strokeCap = StrokeCap.round
        ..strokeJoin = StrokeJoin.round,
    );
    canvas.drawPath(
      p,
      Paint()
        ..color = Colors.white
        ..style = PaintingStyle.stroke
        ..strokeWidth = 4
        ..strokeCap = StrokeCap.round
        ..strokeJoin = StrokeJoin.round,
    );
  }

  @override
  bool shouldRepaint(covariant _CropPainter old) => true;
}
