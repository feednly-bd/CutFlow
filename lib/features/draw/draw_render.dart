import 'dart:math' as math;
import 'dart:ui' as ui;
import 'dart:ui' show BlendMode, BlurStyle, Canvas, Color, MaskFilter, Offset, Paint, PaintingStyle, Path, Rect, StrokeCap, StrokeJoin;
import '../../core/models/editor_element_model.dart';
import '../../core/services/paint_service.dart';
import 'draw_data.dart';
import 'draw_session.dart';

/// The drawing engine: ONE function ([paintDrawStroke]) draws a stroke, and the
/// canvas, the layer thumbnail, Merge, Export and the panel previews all use it,
/// so a stroke looks the same everywhere.
///
/// Every tool has its own look:
///  - Brush  : soft round line (blurred edge).
///  - Pencil : thin, crisp, hard-edged line.
///  - Marker : flat square-tipped ink, drawn with "multiply" so strokes that
///             cross darken each other like real marker ink.
///  - Eraser : removes alpha from what is below it (inside the drawing layer).
///
/// Opacity is applied to the WHOLE stroke at once, so a stroke that crosses
/// itself never gets darker where it overlaps.

/// Area a stroke can touch (blur and caps included), in layer units.
Rect drawStrokeBounds(DrawStroke s) {
  var minX = double.infinity, minY = double.infinity;
  var maxX = -double.infinity, maxY = -double.infinity;
  for (final p in s.pts) {
    minX = math.min(minX, p.dx);
    maxX = math.max(maxX, p.dx);
    minY = math.min(minY, p.dy);
    maxY = math.max(maxY, p.dy);
  }
  if (minX.isInfinite) return Rect.zero;
  final r = s.size * 1.2 + 4;
  return Rect.fromLTRB(minX - r, minY - r, maxX + r, maxY + r);
}

bool _isDot(List<Offset> p) {
  if (p.length < 2) return true;
  for (var i = 1; i < p.length; i++) {
    if ((p[i] - p[0]).distance > 0.01) return false;
  }
  return true;
}

/// Smooth line through [p] (quadratic curves between the mid points).
Path drawSmoothPath(List<Offset> p) {
  final path = Path()..moveTo(p.first.dx, p.first.dy);
  if (p.length == 2) {
    path.lineTo(p[1].dx, p[1].dy);
    return path;
  }
  for (var i = 1; i < p.length - 1; i++) {
    final mid = Offset((p[i].dx + p[i + 1].dx) / 2, (p[i].dy + p[i + 1].dy) / 2);
    path.quadraticBezierTo(p[i].dx, p[i].dy, mid.dx, mid.dy);
  }
  path.lineTo(p.last.dx, p.last.dy);
  return path;
}

/// Draws [s] onto [c] (layer coordinates). Must run inside the drawing layer's
/// own group (`saveLayer`), because the Eraser removes what is already there.
void paintDrawStroke(Canvas c, DrawStroke s) {
  if (s.pts.isEmpty || s.size <= 0) return;
  final a = s.opacity.clamp(0.0, 1.0).toDouble();
  final dot = _isDot(s.pts);
  final first = s.pts.first;

  if (s.tool == DrawTool.eraser) {
    final ep = Paint()
      ..blendMode = BlendMode.dstOut
      ..color = Color.fromRGBO(0, 0, 0, a)
      ..isAntiAlias = true
      ..maskFilter = MaskFilter.blur(BlurStyle.normal, math.max(0.3, s.size * 0.045));
    if (dot) {
      c.drawCircle(first, s.size * 0.43, ep);
    } else {
      ep
        ..style = PaintingStyle.stroke
        ..strokeWidth = s.size * 0.86
        ..strokeCap = StrokeCap.round
        ..strokeJoin = StrokeJoin.round;
      c.drawPath(drawSmoothPath(s.pts), ep);
    }
    return;
  }

  final rgb = Color(0xFF000000 | (s.color & 0xFFFFFF));
  final bounds = drawStrokeBounds(s);
  final group = Paint()..color = Color.fromRGBO(255, 255, 255, a);
  if (s.tool == DrawTool.marker) group.blendMode = BlendMode.multiply;
  c.saveLayer(bounds, group);

  final p = Paint()
    ..color = rgb
    ..isAntiAlias = true;
  switch (s.tool) {
    case DrawTool.brush:
      p.maskFilter = MaskFilter.blur(BlurStyle.normal, math.max(0.3, s.size * 0.12));
      if (dot) {
        c.drawCircle(first, s.size * 0.4, p);
      } else {
        p
          ..style = PaintingStyle.stroke
          ..strokeWidth = s.size * 0.8
          ..strokeCap = StrokeCap.round
          ..strokeJoin = StrokeJoin.round;
        c.drawPath(drawSmoothPath(s.pts), p);
      }
      break;
    case DrawTool.pencil:
      if (dot) {
        c.drawCircle(first, s.size / 2, p);
      } else {
        p
          ..style = PaintingStyle.stroke
          ..strokeWidth = s.size
          ..strokeCap = StrokeCap.round
          ..strokeJoin = StrokeJoin.round;
        c.drawPath(drawSmoothPath(s.pts), p);
      }
      break;
    case DrawTool.marker:
      if (dot) {
        c.drawRect(Rect.fromCenter(center: first, width: s.size, height: s.size), p);
      } else {
        p
          ..style = PaintingStyle.stroke
          ..strokeWidth = s.size
          ..strokeCap = StrokeCap.square
          ..strokeJoin = StrokeJoin.bevel;
        c.drawPath(drawSmoothPath(s.pts), p);
      }
      break;
    case DrawTool.eraser:
      break; // handled above
  }
  c.restore();
}

class _Entry {
  _Entry(this.rev, this.strokes, this.picture, this.bounds, this.content);
  final String rev;
  final List<DrawStroke> strokes;

  /// All finished strokes, recorded once (null = nothing drawn yet).
  final ui.Picture? picture;
  final Rect bounds;

  /// Box of the strokes only (Rect.zero when nothing is drawn).
  final Rect content;
}

/// Parsed strokes + a recorded picture per drawing layer, rebuilt only when the
/// layer's `rev` changes, so a long drawing does not get slower to repaint
/// while the next stroke is being drawn.
class DrawCache {
  DrawCache._();
  static final Map<String, _Entry> _m = {};

  static _Entry _of(EditorElement e) {
    final rev = DrawData.rev(e);
    final cached = _m[e.id];
    if (cached != null && cached.rev == rev) return cached;

    final strokes = DrawData.strokes(e);
    var bounds = Rect.fromCenter(center: Offset.zero, width: math.max(1, e.w), height: math.max(1, e.h));
    ui.Picture? pic;
    if (strokes.isNotEmpty) {
      for (final s in strokes) {
        final b = drawStrokeBounds(s);
        if (!b.isEmpty) bounds = bounds.expandToInclude(b);
      }
      final rec = ui.PictureRecorder();
      final c = Canvas(rec);
      c.saveLayer(bounds, Paint());
      for (final s in strokes) {
        paintDrawStroke(c, s);
      }
      c.restore();
      pic = rec.endRecording();
    }
    var content = Rect.zero;
    for (final s in strokes) {
      final b = drawStrokeBounds(s);
      if (!b.isEmpty) content = content.isEmpty ? b : content.expandToInclude(b);
    }
    final entry = _Entry(rev, strokes, pic, bounds, content);
    _m[e.id] = entry;
    return entry;
  }

  /// Box covered by the drawing itself (the empty canvas around it is not part
  /// of the layer's selection).
  static Rect contentBounds(EditorElement e) => _of(e).content;

  /// Number of finished strokes of [e] (cached).
  static int count(EditorElement e) => _of(e).strokes.length;
}

/// Draws the whole drawing layer [e] (finished strokes + the live stroke).
void paintDrawLayer(Canvas canvas, EditorElement e) {
  final flipped = e.flipH || e.flipV;
  if (flipped) {
    canvas.save();
    canvas.scale(e.flipH ? -1.0 : 1.0, e.flipV ? -1.0 : 1.0);
  }
  final g = e.gradients['draw'];
  final gradient = g != null && g.stops.length >= 2 ? g : null;
  final tinted = gradient != null || e.ext['tint'] == true;
  if (!tinted) {
    _paintDrawContent(canvas, e);
  } else {
    // Colour set for the whole drawing: keep the drawn pixels (srcIn) and
    // fill them with the chosen colour or gradient.
    final entry = DrawCache._of(e);
    final live = DrawSessions.liveFor(e.id);
    var b = entry.bounds;
    if (live != null) {
      final lb = drawStrokeBounds(live);
      if (!lb.isEmpty) b = b.expandToInclude(lb);
    }
    canvas.saveLayer(b, Paint());
    _paintDrawContent(canvas, e);
    final tint = Paint()..blendMode = BlendMode.srcIn;
    if (gradient != null) {
      tint.shader = gradientShader(gradient, b);
    } else {
      tint.color = Color(0xFF000000 | (e.color & 0xFFFFFF));
    }
    canvas.drawRect(b, tint);
    canvas.restore();
  }
  if (flipped) canvas.restore();
}

void _paintDrawContent(Canvas canvas, EditorElement e) {
  final entry = DrawCache._of(e);
  final live = DrawSessions.liveFor(e.id);
  final pic = entry.picture;
  if (live == null) {
    if (pic != null) canvas.drawPicture(pic);
    return;
  }
  var b = entry.bounds;
  final lb = drawStrokeBounds(live);
  if (!lb.isEmpty) b = b.expandToInclude(lb);
  // One group, so the live Eraser can remove what the finished strokes drew.
  canvas.saveLayer(b, Paint());
  if (pic != null) canvas.drawPicture(pic);
  paintDrawStroke(canvas, live);
  canvas.restore();
}
