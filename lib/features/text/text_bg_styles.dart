import 'dart:math' as math;
import 'dart:ui';

/// Draws one prepared background shape.
typedef BgDraw = void Function(Canvas c);

/// A selectable text background style: its id (stored in the project) and the
/// label shown in the Style picker.
class TextBgStyle {
  const TextBgStyle(this.id, this.label);
  final String id, label;
}

/// The plain rounded box (what the background always was).
const String kBgSolid = 'solid';

/// Colour a background gets when a style is picked before any colour.
const int kDefaultTextBgColor = 0xFFFFD60A;

/// Every style of the Background > Style picker, in the order shown.
const List<TextBgStyle> kTextBgStyles = [
  TextBgStyle(kBgSolid, 'Solid Box'),
  TextBgStyle('brush', 'Brush Stroke'),
  TextBgStyle('grunge', 'Grunge Stroke'),
  TextBgStyle('watercolor', 'Watercolor'),
  TextBgStyle('ink', 'Ink Brush'),
  TextBgStyle('splash', 'Paint Splash'),
  TextBgStyle('marker', 'Marker Highlight'),
  TextBgStyle('rough', 'Rough Edge'),
  TextBgStyle('dry', 'Dry Brush'),
  TextBgStyle('spray', 'Spray Paint'),
  TextBgStyle('neon', 'Neon Highlight'),
  TextBgStyle('pill', 'Pill'),
  TextBgStyle('wavy', 'Wavy'),
  TextBgStyle('underline', 'Underline Stroke'),
];

/// true when [id] names a style of [kTextBgStyles].
bool isTextBgStyle(Object? id) => id is String && kTextBgStyles.any((s) => s.id == id);

/// Paints style [id] filling [rect] with [base] (a colour or a gradient paint).
/// The look is the same every time for the same [id], size and [seed].
void paintTextBgStyle(Canvas c, String id, Rect rect, Paint base, {int seed = 0}) =>
    buildTextBgStyle(id, rect, base, seed: seed)(c);

/// Prepares style [id] for [rect]: all the (random) geometry is made ONCE and
/// the returned function only draws it, so text on a curve (which draws the
/// same shape many times) stays fast.
BgDraw buildTextBgStyle(String id, Rect rect, Paint base, {int seed = 0}) {
  if (rect.width < 1 || rect.height < 1) return (Canvas c) {};
  final rnd = math.Random(_seedOf(id, rect) ^ seed);
  switch (id) {
    case 'brush':
      return _brush(rect, base, rnd);
    case 'grunge':
      return _grunge(rect, base, rnd);
    case 'watercolor':
      return _watercolor(rect, base, rnd);
    case 'ink':
      return _ink(rect, base, rnd);
    case 'splash':
      return _splash(rect, base, rnd);
    case 'marker':
      return _marker(rect, base);
    case 'rough':
      return _rough(rect, base, rnd);
    case 'dry':
      return _dry(rect, base, rnd);
    case 'spray':
      return _spray(rect, base, rnd);
    case 'neon':
      return _neon(rect, base);
    case 'pill':
      return _pill(rect, base);
    case 'wavy':
      return _wavy(rect, base);
    case 'underline':
      return _underline(rect, base, rnd);
    default:
      return _solid(rect, base);
  }
}

// ---------------------------------------------------------------- helpers

int _seedOf(String id, Rect r) {
  var h = 17;
  for (final u in id.codeUnits) {
    h = (h * 31 + u) & 0x7fffffff;
  }
  h = (h * 31 + (r.width * 3).round()) & 0x7fffffff;
  h = (h * 31 + (r.height * 5).round()) & 0x7fffffff;
  return h;
}

/// [base] with its opacity multiplied by [a] (works for colours and gradients).
Paint _tone(Paint base, double a) {
  final p = Paint()..isAntiAlias = true;
  final a1 = a.clamp(0.0, 1.0).toDouble();
  final sh = base.shader;
  if (sh != null) {
    p.shader = sh;
    p.color = Color.fromRGBO(0, 0, 0, a1);
  } else {
    final c = base.color;
    p.color = c.withOpacity((c.opacity * a1).clamp(0.0, 1.0).toDouble());
  }
  return p;
}

double _jit(math.Random r, double amp) => (r.nextDouble() * 2 - 1) * amp;

/// Smooth line through [pts] appended to [p] (starts with a moveTo when [first]).
void _smooth(Path p, List<Offset> pts, {required bool first}) {
  if (pts.isEmpty) return;
  if (first) {
    p.moveTo(pts.first.dx, pts.first.dy);
  } else {
    p.lineTo(pts.first.dx, pts.first.dy);
  }
  for (var i = 1; i < pts.length - 1; i++) {
    final m = Offset((pts[i].dx + pts[i + 1].dx) / 2, (pts[i].dy + pts[i + 1].dy) / 2);
    p.quadraticBezierTo(pts[i].dx, pts[i].dy, m.dx, m.dy);
  }
  p.lineTo(pts.last.dx, pts.last.dy);
}

/// A closed stroke-like shape: ragged top and bottom edges, uneven ends.
Path _raggedPath(Rect r, math.Random rnd, {required double amp, required double step, double flare = 0}) {
  final n = math.max(2, (r.width / math.max(1.0, step)).ceil());
  final top = <Offset>[], bot = <Offset>[];
  for (var i = 0; i <= n; i++) {
    final x = r.left + r.width * i / n;
    top.add(Offset(x, r.top + _jit(rnd, amp)));
    bot.add(Offset(x, r.bottom + _jit(rnd, amp)));
  }
  if (flare > 0) {
    top[0] = top[0].translate(-flare * rnd.nextDouble(), -amp * 0.6);
    bot[0] = bot[0].translate(-flare * rnd.nextDouble(), amp * 0.6);
    top[n] = top[n].translate(flare * rnd.nextDouble(), -amp * 0.6);
    bot[n] = bot[n].translate(flare * rnd.nextDouble(), amp * 0.6);
  }
  final p = Path();
  _smooth(p, top, first: true);
  _smooth(p, bot.reversed.toList(), first: false);
  p.close();
  return p;
}

// ----------------------------------------------------------------- styles

BgDraw _solid(Rect r, Paint base) {
  final rr = RRect.fromRectAndRadius(r, Radius.circular(r.height * 0.2));
  final p = _tone(base, 1);
  return (Canvas c) => c.drawRRect(rr, p);
}

BgDraw _pill(Rect r, Paint base) {
  final rr = RRect.fromRectAndRadius(r, Radius.circular(r.height / 2));
  final p = _tone(base, 1);
  return (Canvas c) => c.drawRRect(rr, p);
}

BgDraw _brush(Rect r, Paint base, math.Random rnd) {
  final h = r.height;
  final body = Rect.fromLTRB(r.left - h * 0.1, r.top + h * 0.06, r.right + h * 0.1, r.bottom - h * 0.06);
  final path = _raggedPath(body, rnd, amp: h * 0.08, step: h * 0.5, flare: h * 0.25);
  final under = path.shift(Offset(0, h * 0.05));
  final p1 = _tone(base, 0.45), p2 = _tone(base, 1);
  return (Canvas c) {
    c.drawPath(under, p1);
    c.drawPath(path, p2);
  };
}

BgDraw _grunge(Rect r, Paint base, math.Random rnd) {
  final h = r.height;
  final body = Rect.fromLTRB(r.left - h * 0.08, r.top + h * 0.04, r.right + h * 0.08, r.bottom - h * 0.04);
  final path = _raggedPath(body, rnd, amp: h * 0.13, step: h * 0.3, flare: h * 0.2);
  final holes = <Rect>[];
  final nHoles = (body.width * body.height / math.max(1.0, h * h * 0.05)).round().clamp(12, 90).toInt();
  for (var i = 0; i < nHoles; i++) {
    final s = h * (0.015 + rnd.nextDouble() * 0.06);
    holes.add(Rect.fromLTWH(
      body.left + rnd.nextDouble() * body.width,
      body.top + rnd.nextDouble() * body.height,
      s * (1 + rnd.nextDouble() * 2),
      s,
    ));
  }
  final specks = <Offset>[];
  final radii = <double>[];
  for (var i = 0; i < 26; i++) {
    final onTop = rnd.nextBool();
    specks.add(Offset(body.left + rnd.nextDouble() * body.width,
        (onTop ? body.top : body.bottom) + _jit(rnd, h * 0.22)));
    radii.add(h * (0.012 + rnd.nextDouble() * 0.035));
  }
  final fill = _tone(base, 1), dot = _tone(base, 0.8);
  final layer = body.inflate(h * 0.6);
  final clear = Paint()..blendMode = BlendMode.clear;
  return (Canvas c) {
    c.saveLayer(layer, Paint());
    c.drawPath(path, fill);
    for (final hole in holes) {
      c.drawRect(hole, clear);
    }
    c.restore();
    for (var i = 0; i < specks.length; i++) {
      c.drawCircle(specks[i], radii[i], dot);
    }
  };
}

BgDraw _watercolor(Rect r, Paint base, math.Random rnd) {
  final h = r.height;
  final blur = MaskFilter.blur(BlurStyle.normal, h * 0.07);
  final washes = <Path>[];
  for (var i = 0; i < 3; i++) {
    final body = Rect.fromLTRB(
      r.left - h * (0.05 + rnd.nextDouble() * 0.12),
      r.top + h * (0.02 + rnd.nextDouble() * 0.1),
      r.right + h * (0.05 + rnd.nextDouble() * 0.12),
      r.bottom - h * (0.02 + rnd.nextDouble() * 0.1),
    );
    washes.add(_raggedPath(body, rnd, amp: h * 0.12, step: h * 0.6, flare: h * 0.15));
  }
  final wash = _tone(base, 0.32)..maskFilter = blur;
  final edge = _tone(base, 0.4)
    ..style = PaintingStyle.stroke
    ..strokeWidth = math.max(1.0, h * 0.02);
  return (Canvas c) {
    for (final w in washes) {
      c.drawPath(w, wash);
    }
    c.drawPath(washes.first, edge);
  };
}

BgDraw _ink(Rect r, Paint base, math.Random rnd) {
  final h = r.height, w = r.width;
  final left = Offset(r.left - h * 0.15, r.center.dy + h * 0.1);
  final right = Offset(r.right + h * 0.15, r.center.dy - h * 0.12);
  final p = Path()
    ..moveTo(left.dx, left.dy)
    ..cubicTo(r.left + w * 0.2, r.top - h * 0.05, r.right - w * 0.25, r.top + h * 0.02, right.dx, right.dy)
    ..cubicTo(r.right - w * 0.2, r.bottom + h * 0.05, r.left + w * 0.25, r.bottom - h * 0.02, left.dx, left.dy)
    ..close();
  final drops = <Offset>[];
  final radii = <double>[];
  for (var i = 0; i < 5; i++) {
    final atRight = i.isEven;
    drops.add(Offset(
      atRight ? right.dx + h * (0.05 + rnd.nextDouble() * 0.2) : left.dx - h * (0.05 + rnd.nextDouble() * 0.2),
      r.center.dy + _jit(rnd, h * 0.4),
    ));
    radii.add(h * (0.02 + rnd.nextDouble() * 0.05));
  }
  final ink = _tone(base, 0.95);
  return (Canvas c) {
    c.drawPath(p, ink);
    for (var i = 0; i < drops.length; i++) {
      c.drawCircle(drops[i], radii[i], ink);
    }
  };
}

BgDraw _splash(Rect r, Paint base, math.Random rnd) {
  final h = r.height;
  final body = Rect.fromLTRB(r.left, r.top + h * 0.1, r.right, r.bottom - h * 0.1);
  final blob = _raggedPath(body, rnd, amp: h * 0.14, step: h * 0.35, flare: h * 0.3);
  final n = (8 + r.width / math.max(1.0, h) * 2).round().clamp(8, 30).toInt();
  final centres = <Offset>[];
  final radii = <double>[];
  for (var i = 0; i < n; i++) {
    centres.add(Offset(
      r.left - h * 0.3 + rnd.nextDouble() * (r.width + h * 0.6),
      r.top - h * 0.35 + rnd.nextDouble() * (h * 1.7),
    ));
    radii.add(h * (0.025 + rnd.nextDouble() * 0.07));
  }
  final fill = _tone(base, 1);
  return (Canvas c) {
    c.drawPath(blob, fill);
    for (var i = 0; i < centres.length; i++) {
      c.drawCircle(centres[i], radii[i], fill);
    }
  };
}

BgDraw _marker(Rect r, Paint base) {
  final h = r.height;
  final top = r.top + h * 0.3, bottom = r.bottom - h * 0.04, s = h * 0.1;
  final p = Path()
    ..moveTo(r.left + s, top)
    ..lineTo(r.right + s, top)
    ..lineTo(r.right - s, bottom)
    ..lineTo(r.left - s, bottom)
    ..close();
  final fill = _tone(base, 0.85);
  return (Canvas c) => c.drawPath(p, fill);
}

BgDraw _rough(Rect r, Paint base, math.Random rnd) {
  final h = r.height;
  final amp = h * 0.06, step = math.max(2.0, h * 0.14);
  final p = Path();
  final nx = math.max(2, (r.width / step).ceil());
  final ny = math.max(2, (r.height / step).ceil());
  p.moveTo(r.left + _jit(rnd, amp), r.top + _jit(rnd, amp));
  for (var i = 1; i <= nx; i++) {
    p.lineTo(r.left + r.width * i / nx, r.top + _jit(rnd, amp));
  }
  for (var i = 1; i <= ny; i++) {
    p.lineTo(r.right + _jit(rnd, amp), r.top + r.height * i / ny);
  }
  for (var i = nx - 1; i >= 0; i--) {
    p.lineTo(r.left + r.width * i / nx, r.bottom + _jit(rnd, amp));
  }
  for (var i = ny - 1; i > 0; i--) {
    p.lineTo(r.left + _jit(rnd, amp), r.top + r.height * i / ny);
  }
  p.close();
  final fill = _tone(base, 1);
  return (Canvas c) => c.drawPath(p, fill);
}

BgDraw _dry(Rect r, Paint base, math.Random rnd) {
  final h = r.height, w = r.width;
  const n = 9;
  final lines = <List<Offset>>[];
  final paints = <Paint>[];
  final bristle = h / n * 1.15;
  for (var i = 0; i < n; i++) {
    final y = r.top + h * (i + 0.5) / n;
    final x0 = r.left - h * 0.08 + rnd.nextDouble() * w * 0.06;
    final x1 = r.right + h * 0.08 - rnd.nextDouble() * w * 0.16;
    if (rnd.nextDouble() < 0.25 && w > h * 2) {
      final gap0 = x0 + w * (0.3 + rnd.nextDouble() * 0.3);
      final gap1 = gap0 + w * (0.04 + rnd.nextDouble() * 0.1);
      lines.add([Offset(x0, y), Offset(gap0, y)]);
      lines.add([Offset(math.min(gap1, x1), y), Offset(x1, y)]);
      paints.add(_tone(base, 0.65 + rnd.nextDouble() * 0.35)
        ..style = PaintingStyle.stroke
        ..strokeWidth = bristle);
      paints.add(_tone(base, 0.65 + rnd.nextDouble() * 0.35)
        ..style = PaintingStyle.stroke
        ..strokeWidth = bristle);
    } else {
      lines.add([Offset(x0, y), Offset(x1, y)]);
      paints.add(_tone(base, 0.65 + rnd.nextDouble() * 0.35)
        ..style = PaintingStyle.stroke
        ..strokeWidth = bristle);
    }
  }
  return (Canvas c) {
    for (var i = 0; i < lines.length; i++) {
      c.drawLine(lines[i][0], lines[i][1], paints[i]);
    }
  };
}

BgDraw _spray(Rect r, Paint base, math.Random rnd) {
  final h = r.height, w = r.width;
  final n = (w * h / math.max(1.0, h * h * 0.012)).round().clamp(60, 1100).toInt();
  double g() => (rnd.nextDouble() + rnd.nextDouble() + rnd.nextDouble()) / 3 * 2 - 1; // -1..1, bell shaped
  final a = <Offset>[], b = <Offset>[];
  for (var i = 0; i < n; i++) {
    final pt = Offset(r.center.dx + g() * (w / 2 + h * 0.15), r.center.dy + g() * (h * 0.55));
    (i.isEven ? a : b).add(pt);
  }
  final dot = math.max(1.0, h * 0.035);
  final p1 = _tone(base, 0.9)
    ..strokeWidth = dot
    ..strokeCap = StrokeCap.round;
  final p2 = _tone(base, 0.5)
    ..strokeWidth = dot * 1.6
    ..strokeCap = StrokeCap.round;
  final core = RRect.fromRectAndRadius(r.deflate(h * 0.08), Radius.circular(h * 0.3));
  final soft = _tone(base, 0.4)..maskFilter = MaskFilter.blur(BlurStyle.normal, h * 0.12);
  return (Canvas c) {
    c.drawRRect(core, soft);
    c.drawPoints(PointMode.points, b, p2);
    c.drawPoints(PointMode.points, a, p1);
  };
}

BgDraw _neon(Rect r, Paint base) {
  final h = r.height;
  final rr = RRect.fromRectAndRadius(r.deflate(h * 0.06), Radius.circular(h * 0.28));
  final fill = _tone(base, 0.22);
  final glow = _tone(base, 0.9)
    ..style = PaintingStyle.stroke
    ..strokeWidth = h * 0.09
    ..maskFilter = MaskFilter.blur(BlurStyle.normal, h * 0.1);
  final line = _tone(base, 1)
    ..style = PaintingStyle.stroke
    ..strokeWidth = h * 0.035;
  final core = Paint()
    ..isAntiAlias = true
    ..style = PaintingStyle.stroke
    ..strokeWidth = h * 0.014
    ..color = const Color(0xD9FFFFFF);
  return (Canvas c) {
    c.drawRRect(rr, fill);
    c.drawRRect(rr, glow);
    c.drawRRect(rr, line);
    c.drawRRect(rr, core);
  };
}

BgDraw _wavy(Rect r, Paint base) {
  final h = r.height;
  final period = math.max(4.0, h * 0.9), amp = h * 0.05;
  final n = math.max(8, (r.width / math.max(1.0, h * 0.08)).ceil());
  final p = Path();
  for (var i = 0; i <= n; i++) {
    final x = r.left + r.width * i / n;
    final y = r.top + math.sin((x - r.left) * 2 * math.pi / period) * amp;
    if (i == 0) {
      p.moveTo(x, y);
    } else {
      p.lineTo(x, y);
    }
  }
  for (var i = n; i >= 0; i--) {
    final x = r.left + r.width * i / n;
    p.lineTo(x, r.bottom + math.sin((x - r.left) * 2 * math.pi / period) * amp);
  }
  p.close();
  final fill = _tone(base, 1);
  return (Canvas c) => c.drawPath(p, fill);
}

BgDraw _underline(Rect r, Paint base, math.Random rnd) {
  final h = r.height;
  final bar = Rect.fromLTRB(r.left - h * 0.05, r.bottom - h * 0.28, r.right + h * 0.05, r.bottom - h * 0.06);
  final path = _raggedPath(bar, rnd, amp: h * 0.025, step: h * 0.4, flare: h * 0.12);
  final fill = _tone(base, 1);
  return (Canvas c) => c.drawPath(path, fill);
}
