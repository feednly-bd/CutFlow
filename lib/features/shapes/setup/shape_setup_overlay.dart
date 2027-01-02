import 'dart:math' as math;
import 'package:flutter/material.dart';
import '../shape_renderer.dart';
import 'shape_resize_geometry.dart';
import 'shape_setup_session.dart';
import '../../../app/theme/colors.dart';

/// Touch layer + drawing for the setup screen. Covers the WHOLE canvas area
/// (not only the artboard) so handles near the edge stay reachable.
///
/// Same handle rules as the canvas:
/// - middle handles = Width or Height only
/// - bottom-right handle = overall size only (ratio kept)
/// - drag inside the box = move
class ShapeSetupOverlay extends StatefulWidget {
  const ShapeSetupOverlay({
    super.key,
    required this.session,
    required this.origin,
    required this.viewScale,
    this.assetsDir,
  });

  /// Project assets folder (a shape may hold a picture).
  final String? assetsDir;

  final ShapeSetupSession session;

  /// Top-left of the artboard inside this overlay (screen pixels).
  final Offset origin;

  /// Screen pixels per canvas pixel.
  final double viewScale;

  @override
  State<ShapeSetupOverlay> createState() => _ShapeSetupOverlayState();
}

class _ShapeSetupOverlayState extends State<ShapeSetupOverlay> {
  static const double _hitRadius = 28; // screen px

  int? _pointer;
  ResizeAnchor? _anchor;
  bool _moving = false;

  // Captured at pointer-down so the box never "jumps" under the finger.
  Rect _r0 = Rect.zero;
  Offset _c0 = Offset.zero;
  double _rot = 0;
  Offset _grab = Offset.zero;

  Offset _toCanvas(Offset local) => (local - widget.origin) / widget.viewScale;

  void _down(PointerDownEvent e) {
    if (_pointer != null) return;
    final s = widget.session;
    _c0 = s.center;
    _rot = s.rotation;
    _r0 = s.localRect;
    final pl = rotateOffset(_toCanvas(e.localPosition) - _c0, -_rot);

    // Tiny shapes (a few pixels) would be all handle: the middle of the box
    // then moves the shape and only the corners / sides far enough out resize.
    final boxScreen = math.min(_r0.width, _r0.height) * widget.viewScale;
    final tiny = boxScreen < _hitRadius * 1.6;
    final centreZone = tiny ? (_hitRadius * 0.55) / widget.viewScale : 0.0;

    ResizeAnchor? best;
    var bestD = _hitRadius / widget.viewScale;
    if (!(tiny && pl.distance <= centreZone)) {
      for (final a in _anchors) {
        final d = (a.pointOn(_r0) - pl).distance;
        if (d < bestD) {
          bestD = d;
          best = a;
        }
      }
    }

    if (best != null) {
      _anchor = best;
      _moving = false;
      _grab = pl - best.pointOn(_r0);
    } else if (_r0.inflate(tiny ? _hitRadius / widget.viewScale : 0).contains(pl)) {
      _anchor = null;
      _moving = true;
      _grab = _toCanvas(e.localPosition) - _c0;
    } else {
      return; // touched empty space
    }
    _pointer = e.pointer;
  }

  void _move(PointerMoveEvent e) {
    if (e.pointer != _pointer) return;
    final s = widget.session;
    final pc = _toCanvas(e.localPosition);

    final a = _anchor;
    if (a != null) {
      final pl = rotateOffset(pc - _c0, -_rot) - _grab;
      final r1 = resizeRect(
        _r0,
        a,
        pl,
        keepRatio: a.isCorner, // bottom-right = size only; middle = Width/Height
        maxSize: s.maxSize,
      );
      // r1 is in the shape's own frame; the opposite edge is unchanged there,
      // so it is unchanged on screen as well after rotating back.
      s.setGeometry(_c0 + rotateOffset(r1.center, _rot), r1.size);
    } else if (_moving) {
      s.setGeometry(pc - _grab, s.size);
    }
  }

  void _end(PointerEvent e) {
    if (e.pointer != _pointer) return;
    _pointer = null;
    _anchor = null;
    _moving = false;
  }

  @override
  Widget build(BuildContext context) {
    final s = widget.session;
    return Stack(
      fit: StackFit.expand,
      children: [
        Listener(
          behavior: HitTestBehavior.opaque,
          onPointerDown: _down,
          onPointerMove: _move,
          onPointerUp: _end,
          onPointerCancel: _end,
          child: CustomPaint(
            size: Size.infinite,
            painter: _SetupPainter(s, widget.origin, widget.viewScale, widget.assetsDir),
          ),
        ),
        Positioned(
          top: 8,
          left: 0,
          right: 0,
          child: IgnorePointer(
            child: Center(
              child: ListenableBuilder(
                listenable: s,
                builder: (context, _) => Container(
                  padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 5),
                  decoration: BoxDecoration(
                    color: Colors.black87,
                    borderRadius: BorderRadius.circular(14),
                  ),
                  child: Text(
                    '${_fmt(s.size.width)} × ${_fmt(s.size.height)}',
                    style: const TextStyle(color: Colors.white, fontSize: 12, fontWeight: FontWeight.w600),
                  ),
                ),
              ),
            ),
          ),
        ),
      ],
    );
  }
}

/// Handles shown in setup: the four middles + bottom-right (same as canvas).
const List<ResizeAnchor> _anchors = [
  ResizeAnchor.topCenter,
  ResizeAnchor.middleLeft,
  ResizeAnchor.middleRight,
  ResizeAnchor.bottomCenter,
  ResizeAnchor.bottomRight,
];

/// Whole pixels for normal sizes, one decimal for tiny ones.
String _fmt(double v) => v < 10 ? v.toStringAsFixed(1) : v.round().toString();

class _SetupPainter extends CustomPainter {
  _SetupPainter(this.s, this.origin, this.vs, this.assetsDir) : super(repaint: s);

  final String? assetsDir;

  final ShapeSetupSession s;
  final Offset origin;
  final double vs;

  @override
  void paint(Canvas canvas, Size size) {
    final e = s.preview;
    canvas.save();
    canvas.translate(origin.dx + e.x * vs, origin.dy + e.y * vs);
    canvas.rotate(e.rotation);

    // Live preview of the shape itself (same drawing code as the canvas).
    canvas.save();
    canvas.scale(vs * e.scale);
    paintShape(canvas, e, assetsDir: assetsDir);
    canvas.restore();

    // Box + handles, drawn in screen pixels so they keep a constant size.
    final box = Rect.fromCenter(
      center: Offset.zero,
      width: e.w * e.scale * vs,
      height: e.h * e.scale * vs,
    );
    final line = Paint()
      ..style = PaintingStyle.stroke
      ..strokeWidth = 1.6
      ..color = AppColors.selectionBlue;
    canvas.drawRect(box, line);
    for (final a in _anchors) {
      final p = a.pointOn(box);
      canvas.drawCircle(p, 8, Paint()..color = Colors.white);
      canvas.drawCircle(p, 8, line..strokeWidth = 2);
    }
    canvas.restore();
  }

  @override
  bool shouldRepaint(covariant _SetupPainter old) =>
      old.s != s || old.origin != origin || old.vs != vs;
}
