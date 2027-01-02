import 'dart:ui';
import '../../core/models/editor_element_model.dart';
import '../../core/services/paint_service.dart';
import 'bezier_geometry.dart';
import 'bezier_path.dart';
import '../../app/theme/colors.dart';

/// Draws one bezier layer in local coordinates (origin = the layer's centre).
/// This is THE drawing code of the layer: canvas, thumbnail, export and merge
/// all use it. Fill and stroke both take the global colour system's solid or
/// gradient values (slots 'fill' and 'stroke').
void paintBezier(Canvas canvas, EditorElement e) {
  final bp = BezierData.pathOf(e);
  if (bp.nodes.isEmpty) return;
  final path = BezierGeometry.toPath(bp);
  final flipped = e.flipH || e.flipV;
  if (flipped) {
    canvas.save();
    canvas.scale(e.flipH ? -1.0 : 1.0, e.flipV ? -1.0 : 1.0);
  }
  final bounds = path.getBounds();

  if (e.fillOp > 0) {
    final fg = e.gradients['fill'];
    final fp = Paint()
      ..style = PaintingStyle.fill
      ..isAntiAlias = true;
    if (fg != null && fg.stops.length >= 2) {
      fp.shader = gradientShader(fg, bounds);
    } else {
      fp.color = _withOpacity(e.fill, e.fillOp);
    }
    canvas.drawPath(path, fp);
  }

  if (e.strokeW > 0 && e.strokeOp > 0) {
    final sg = e.gradients['stroke'];
    final sp = Paint()
      ..style = PaintingStyle.stroke
      ..strokeWidth = e.strokeW
      ..strokeJoin = StrokeJoin.round
      ..strokeCap = StrokeCap.round
      ..isAntiAlias = true;
    if (sg != null && sg.stops.length >= 2) {
      sp.shader = gradientShader(sg, bounds.inflate(e.strokeW));
    } else {
      sp.color = _withOpacity(e.strokeColor, e.strokeOp);
    }
    canvas.drawPath(path, sp);
  }

  if (flipped) canvas.restore();
}

/// Colour with its own alpha multiplied by [op] (0..1).
Color _withOpacity(int argb, double op) {
  final base = ((argb >>> 24) & 0xFF) / 255.0;
  final a = (base * op).clamp(0.0, 1.0);
  return Color(((a * 255).round() << 24) | (argb & 0xFFFFFF));
}

/// Editing overlay (outline, handles, anchors) drawn in SCREEN pixels.
/// [toScreen] maps the path's own coordinates to screen pixels. [selected]
/// is the highlighted anchor index (-1 = none).
void paintPathOverlay(
  Canvas canvas,
  BezierPath bp,
  Offset Function(Offset) toScreen, {
  int selected = -1,
  bool handles = true,
}) {
  if (bp.nodes.isEmpty) return;
  final mapped = BezierPath(
    closed: bp.closed,
    nodes: [
      for (final n in bp.nodes)
        BezierNode(toScreen(n.p), inH: toScreen(n.inH), outH: toScreen(n.outH), smooth: n.smooth),
    ],
  );
  const blue = AppColors.bezierBlue;
  final line = Paint()
    ..style = PaintingStyle.stroke
    ..strokeWidth = 1.5
    ..isAntiAlias = true
    ..color = blue;
  canvas.drawPath(BezierGeometry.toPath(mapped), line);

  if (handles) {
    final handleLine = Paint()
      ..style = PaintingStyle.stroke
      ..strokeWidth = 1
      ..color = AppColors.bezierHandleGrey;
    final handleFill = Paint()
      ..style = PaintingStyle.fill
      ..color = AppColors.white;
    final handleRim = Paint()
      ..style = PaintingStyle.stroke
      ..strokeWidth = 1.2
      ..color = blue;
    for (final n in mapped.nodes) {
      if (n.hasIn) canvas.drawLine(n.p, n.inH, handleLine);
      if (n.hasOut) canvas.drawLine(n.p, n.outH, handleLine);
      for (final h in [if (n.hasIn) n.inH, if (n.hasOut) n.outH]) {
        canvas.drawCircle(h, 4, handleFill);
        canvas.drawCircle(h, 4, handleRim);
      }
    }
  }

  final anchorFill = Paint()
    ..style = PaintingStyle.fill
    ..color = AppColors.white;
  final anchorSel = Paint()
    ..style = PaintingStyle.fill
    ..color = blue;
  final anchorRim = Paint()
    ..style = PaintingStyle.stroke
    ..strokeWidth = 1.5
    ..color = blue;
  for (var i = 0; i < mapped.nodes.length; i++) {
    final n = mapped.nodes[i];
    final sel = i == selected;
    const r = 5.0;
    if (n.smooth) {
      canvas.drawCircle(n.p, r, sel ? anchorSel : anchorFill);
      canvas.drawCircle(n.p, r, anchorRim);
    } else {
      final rect = Rect.fromCenter(center: n.p, width: r * 2, height: r * 2);
      canvas.drawRect(rect, sel ? anchorSel : anchorFill);
      canvas.drawRect(rect, anchorRim);
    }
  }
}
