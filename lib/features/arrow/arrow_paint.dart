import 'dart:math' as math;
import 'dart:ui';
import '../../core/models/editor_element_model.dart';
import '../../core/services/paint_service.dart';
import 'arrow_geometry.dart';
import 'arrow_kind.dart';
import '../../app/theme/colors.dart';

/// Draws one arrow layer in local coordinates (origin = the layer's centre,
/// the box is `w x h`). This is THE arrow drawing code: the canvas, the layer
/// thumbnail, the export and the panel previews all use it.
void paintArrow(Canvas canvas, EditorElement e) {
  final kind = ArrowData.kindOf(e);
  final w = math.max(e.w, 1.0);
  final h = math.max(e.h, 1.0);
  final thickness = ArrowData.thicknessOf(e);
  final flipped = e.flipH || e.flipV;
  if (flipped) {
    canvas.save();
    canvas.scale(e.flipH ? -1.0 : 1.0, e.flipV ? -1.0 : 1.0);
  }
  final g = e.gradients['arrow'];
  if (g != null && g.stops.length >= 2) {
    // Gradient: draw the arrow into its own group, keep only the arrow's own
    // pixels (srcIn) and fill them with the gradient.
    final area = Rect.fromCenter(center: Offset.zero, width: w, height: h).inflate(thickness + 2);
    canvas.saveLayer(area, Paint());
    paintArrowShape(canvas, kind: kind, w: w, h: h, thickness: thickness, color: ArrowData.colorOf(e));
    canvas.drawRect(area, Paint()
      ..shader = gradientShader(g, area)
      ..blendMode = BlendMode.srcIn);
    canvas.restore();
  } else {
    paintArrowShape(
      canvas,
      kind: kind,
      w: w,
      h: h,
      thickness: thickness,
      color: ArrowData.colorOf(e),
    );
  }
  if (flipped) canvas.restore();
}

/// Same as [paintArrow] for explicit values (used by the panel previews).
void paintArrowShape(
  Canvas canvas, {
  required ArrowKind kind,
  required double w,
  required double h,
  required double thickness,
  required Color color,
}) {
  if (kind.isBlock) {
    _block(canvas, kind, w, h, color);
  } else if (kind.isOutline) {
    _outline(canvas, kind, w, h, thickness, color);
  } else {
    _line(canvas, kind, w, h, thickness, color);
  }
}

// ───────────────────────────── boxes ─────────────────────────────

void _outline(Canvas canvas, ArrowKind k, double w, double h, double t, Color color) {
  final rect = Rect.fromCenter(
    center: Offset.zero,
    width: math.max(1.0, w - t),
    height: math.max(1.0, h - t),
  );
  final p = Paint()
    ..style = PaintingStyle.stroke
    ..strokeWidth = t
    ..strokeJoin = StrokeJoin.round
    ..isAntiAlias = true
    ..color = color;
  if (k == ArrowKind.circle || k == ArrowKind.oval) {
    canvas.drawOval(rect, p);
  } else {
    canvas.drawRect(rect, p);
  }
}

Path _blockPath(ArrowKind k, double w, double h) {
  final vertical = k == ArrowKind.up || k == ArrowKind.down;
  final bw = vertical ? w : h; // width across the arrow
  final bh = vertical ? h : w; // length along the arrow
  final headH = math.min(bh * 0.5, bw * 0.9);
  final sh = bw * 0.24; // half width of the shaft
  final up = <Offset>[
    Offset(0, -bh / 2),
    Offset(bw / 2, -bh / 2 + headH),
    Offset(sh, -bh / 2 + headH),
    Offset(sh, bh / 2),
    Offset(-sh, bh / 2),
    Offset(-sh, -bh / 2 + headH),
    Offset(-bw / 2, -bh / 2 + headH),
  ];
  Offset map(Offset o) {
    switch (k) {
      case ArrowKind.down:
        return Offset(-o.dx, -o.dy);
      case ArrowKind.right:
        return Offset(-o.dy, o.dx);
      case ArrowKind.left:
        return Offset(o.dy, -o.dx);
      default:
        return o;
    }
  }

  final path = Path()..moveTo(map(up.first).dx, map(up.first).dy);
  for (final o in up.skip(1)) {
    final m = map(o);
    path.lineTo(m.dx, m.dy);
  }
  return path..close();
}

void _block(Canvas canvas, ArrowKind k, double w, double h, Color color) {
  final path = _blockPath(k, w, h);
  canvas.drawPath(path, Paint()..color = color..isAntiAlias = true);
  // A thin same-colour outline softens the corners a little.
  canvas.drawPath(
    path,
    Paint()
      ..style = PaintingStyle.stroke
      ..strokeWidth = 1.5
      ..strokeJoin = StrokeJoin.round
      ..color = color,
  );
}

// ───────────────────────────── lines ─────────────────────────────

void _line(Canvas canvas, ArrowKind k, double w, double h, double t, Color color) {
  final ew = ArrowGeometry.effWidth(k, t);
  final len = w;
  var hl = ArrowGeometry.headLen(k, t);
  var hh = ArrowGeometry.headHalf(k, t);
  if (hl > len * 0.6) {
    // a very short arrow: shrink the head with it, so the line stays visible
    final f = len * 0.6 / hl;
    hl *= f;
    hh *= f;
  }

  // The line the arrow follows (tail -> tip).
  final List<Offset> pts;
  Offset tipDir;
  if (k == ArrowKind.curved) {
    final p0 = Offset(-w / 2, h / 2), p1 = Offset(0, -1.5 * h), p2 = Offset(w / 2, h / 2);
    pts = [
      for (var i = 0; i <= 48; i++) _quad(p0, p1, p2, i / 48),
    ];
    tipDir = _unit(p2 - p1);
  } else {
    pts = [Offset(-w / 2, 0), Offset(w / 2, 0)];
    tipDir = const Offset(1, 0);
  }
  final tail = pts.first, tip = pts.last;
  final tailDir = _unit(pts[0] - pts[1]); // pointing out of the tail

  final fill = Paint()
    ..color = color
    ..isAntiAlias = true;
  Paint stroke(double width, {StrokeCap cap = StrokeCap.round}) => Paint()
    ..style = PaintingStyle.stroke
    ..strokeWidth = width
    ..strokeCap = cap
    ..strokeJoin = StrokeJoin.round
    ..isAntiAlias = true
    ..color = color;

  switch (k) {
    case ArrowKind.thin:
      canvas.drawPath(_poly(pts), stroke(ew));
      _openHead(canvas, tip, tipDir, hl, stroke(ew));
      break;
    case ArrowKind.thick:
    case ArrowKind.straight:
    case ArrowKind.curved:
      canvas.drawPath(_poly(_trim(pts, hl * 0.7)), stroke(ew, cap: StrokeCap.butt));
      _filledHead(canvas, tip, tipDir, hl, hh, fill);
      break;
    case ArrowKind.doubleHeaded:
      final shaft = _trim(_trim(pts, hl * 0.7).reversed.toList(), hl * 0.7);
      canvas.drawPath(_poly(shaft), stroke(ew, cap: StrokeCap.butt));
      _filledHead(canvas, tip, tipDir, hl, hh, fill);
      _filledHead(canvas, tail, tailDir, hl, hh, fill);
      break;
    case ArrowKind.line:
      canvas.drawPath(_poly(pts), stroke(ew));
      break;
    case ArrowKind.dashed:
      canvas.drawPath(
          _dash(_poly(_trim(pts, hl * 0.7)), ew * 2.4, ew * 1.6), stroke(ew, cap: StrokeCap.butt));
      _filledHead(canvas, tip, tipDir, hl, hh, fill);
      break;
    case ArrowKind.dotted:
      canvas.drawPath(
          _dash(_poly(_trim(pts, hl * 0.7)), 0.01, ew * 2.2), stroke(ew, cap: StrokeCap.round));
      _filledHead(canvas, tip, tipDir, hl, hh, fill);
      break;
    case ArrowKind.pointer:
      // A tapered wedge: wide at the tail, a sharp point at the tip.
      final wedge = Path()
        ..moveTo(tail.dx, tail.dy - hh)
        ..lineTo(tail.dx, tail.dy + hh)
        ..lineTo(tip.dx, tip.dy)
        ..close();
      canvas.drawPath(wedge, fill);
      canvas.drawPath(wedge, stroke(2));
      break;
    case ArrowKind.marker:
      final r = ArrowGeometry.markerDot(t);
      canvas.drawPath(_poly(_trim(pts, hl * 0.5)), stroke(ew));
      canvas.drawCircle(tail, r, fill);
      // diamond head
      final c = tip - tipDir * (hl / 2);
      final nrm = Offset(-tipDir.dy, tipDir.dx);
      final diamond = Path()
        ..moveTo(tip.dx, tip.dy)
        ..lineTo(c.dx + nrm.dx * hh, c.dy + nrm.dy * hh)
        ..lineTo(tip.dx - tipDir.dx * hl, tip.dy - tipDir.dy * hl)
        ..lineTo(c.dx - nrm.dx * hh, c.dy - nrm.dy * hh)
        ..close();
      canvas.drawPath(diamond, fill);
      break;
    case ArrowKind.highlight:
      // One flat, see-through band: drawn solid into a layer and faded as a
      // whole, so the line and the head do not get darker where they overlap.
      final pad = ew * 4;
      canvas.saveLayer(
        Rect.fromCenter(center: Offset.zero, width: w + pad, height: h + pad),
        Paint()..color = AppColors.white45,
      );
      canvas.drawPath(_poly(_trim(pts, hl * 0.7)), stroke(ew, cap: StrokeCap.butt));
      _filledHead(canvas, tip, tipDir, hl, hh, fill);
      canvas.restore();
      break;
    case ArrowKind.direction:
      // A row of chevrons pointing the way (no line).
      final cs = hl;
      final sp = cs * 1.15;
      final arm = cs * 0.75;
      final count = math.max(1, math.min(12, ((len - arm) / sp).floor() + 1));
      final chevron = stroke(ew);
      for (var i = 0; i < count; i++) {
        final x = w / 2 - i * sp;
        final path = Path()
          ..moveTo(x - arm, -arm)
          ..lineTo(x, 0)
          ..lineTo(x - arm, arm);
        canvas.drawPath(path, chevron);
      }
      break;
    default:
      break;
  }
}

Offset _quad(Offset a, Offset b, Offset c, double t) {
  final u = 1 - t;
  return a * (u * u) + b * (2 * u * t) + c * (t * t);
}

Offset _unit(Offset v) {
  final d = v.distance;
  return d == 0 ? const Offset(1, 0) : v / d;
}

Path _poly(List<Offset> pts) {
  final p = Path()..moveTo(pts.first.dx, pts.first.dy);
  for (final o in pts.skip(1)) {
    p.lineTo(o.dx, o.dy);
  }
  return p;
}

/// [pts] without its last [dist] units (walks back along the line).
List<Offset> _trim(List<Offset> pts, double dist) {
  final out = List<Offset>.of(pts);
  var left = dist;
  while (out.length > 2) {
    final seg = (out[out.length - 1] - out[out.length - 2]).distance;
    if (seg > left) break;
    left -= seg;
    out.removeLast();
  }
  final a = out[out.length - 2], b = out.last;
  final seg = (b - a).distance;
  if (seg > 0) {
    final k = math.min(left, seg * 0.95) / seg;
    out[out.length - 1] = b + (a - b) * k;
  }
  return out;
}

Path _dash(Path src, double dash, double gap) {
  final out = Path();
  for (final m in src.computeMetrics()) {
    var d = 0.0;
    while (d < m.length) {
      out.addPath(m.extractPath(d, math.min(d + dash, m.length)), Offset.zero);
      d += dash + gap;
    }
  }
  return out;
}

void _filledHead(Canvas canvas, Offset tip, Offset dir, double hl, double hh, Paint fill) {
  final n = Offset(-dir.dy, dir.dx);
  final base = tip - dir * hl;
  final path = Path()
    ..moveTo(tip.dx, tip.dy)
    ..lineTo(base.dx + n.dx * hh, base.dy + n.dy * hh)
    ..lineTo(base.dx - n.dx * hh, base.dy - n.dy * hh)
    ..close();
  canvas.drawPath(path, fill);
}

void _openHead(Canvas canvas, Offset tip, Offset dir, double hl, Paint stroke) {
  const a = 0.5; // about 28 degrees
  for (final s in const [-1.0, 1.0]) {
    final ca = math.cos(a * s), sa = math.sin(a * s);
    final v = Offset(-dir.dx * ca + dir.dy * sa, -dir.dx * sa - dir.dy * ca) * hl;
    canvas.drawLine(tip, tip + v, stroke);
  }
}
