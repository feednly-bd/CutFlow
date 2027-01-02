import 'dart:math' as math;
import 'dart:ui';
import '../../core/interfaces/element_renderer.dart';
import '../../core/models/editor_element_model.dart';
import '../../core/services/image_service.dart';
import '../../core/services/paint_service.dart';
import '../../shared/texture/texture_spec.dart';
import '../images/options/image_adjustment.dart' show adjustFilter;
import 'setup/shape_resize_geometry.dart' show kShapeMinSize;

/// Draws shape layers (rect, circle, triangle, star, heart, arrow ...): fill /
/// picture, border, shadow and blur.
class ShapeRenderer extends ElementRenderer {
  const ShapeRenderer();

  /// The visible size: the shape's box minus whatever Shape Crop cut off.
  @override
  Size measure(EditorElement e) => shapeVisibleRect(e).size;

  @override
  void paint(Canvas canvas, EditorElement e, {required String assetsDir, required bool original}) =>
      paintShape(canvas, e, assetsDir: assetsDir);

  @override
  bool supportsFreeResize(EditorElement e, int hx, int hy) => true;

  /// Scaling w / h scales the visible part too (Shape Crop is stored as
  /// fractions of the box).
  @override
  void applyFreeResize(EditorElement e, EditorElement start, FreeResize r) {
    if (r.hx != 0) e.w = math.max(kShapeMinSize, start.w * r.sx);
    if (r.hy != 0) e.h = math.max(kShapeMinSize, start.h * r.sy);
  }
}

/// Polygon with every corner rounded by [radius] (clamped per corner so two
/// neighbouring roundings never overlap).
Path _roundedPolygon(List<Offset> pts, double radius) {
  final n = pts.length;
  final p = Path();
  if (radius <= 0.01) {
    p.moveTo(pts[0].dx, pts[0].dy);
    for (var i = 1; i < n; i++) {
      p.lineTo(pts[i].dx, pts[i].dy);
    }
    p.close();
    return p;
  }
  for (var i = 0; i < n; i++) {
    final cur = pts[i];
    final prev = pts[(i - 1 + n) % n];
    final next = pts[(i + 1) % n];
    final a = prev - cur;
    final b = next - cur;
    final la = a.distance, lb = b.distance;
    if (la < 0.001 || lb < 0.001) continue;
    final rr = math.min(radius, math.min(la, lb) / 2);
    final p1 = cur + a / la * rr;
    final p2 = cur + b / lb * rr;
    if (i == 0) {
      p.moveTo(p1.dx, p1.dy);
    } else {
      p.lineTo(p1.dx, p1.dy);
    }
    p.quadraticBezierTo(cur.dx, cur.dy, p2.dx, p2.dy);
  }
  p.close();
  return p;
}


/// Part of the shape's box that stays visible after Shape Crop, in the shape's
/// own frame (centred on the full box). Equals the whole box when not cropped.
Rect shapeVisibleRect(EditorElement e) {
  final w = e.w, h = e.h;
  final l = -w / 2 + e.scL * w;
  final t = -h / 2 + e.scT * h;
  final r = w / 2 - e.scR * w;
  final b = h / 2 - e.scB * h;
  // never collapse completely
  return Rect.fromLTRB(l, t, math.max(r, l + 0.01), math.max(b, t + 0.01));
}

/// Centre of [shapeVisibleRect] relative to the centre of the full box.
Offset shapeCropOffset(EditorElement e) => shapeVisibleRect(e).center;

bool shapeIsCropped(EditorElement e) => e.scL != 0 || e.scT != 0 || e.scR != 0 || e.scB != 0;

/// true for shapes whose outline has straight-edge corners that the Radius
/// slider can round (the others are curves or already smooth).
bool shapeHasCorners(ShapeKind k) {
  switch (k) {
    case ShapeKind.circle:
    case ShapeKind.heart:
    case ShapeKind.semicircle:
    case ShapeKind.ring:
    case ShapeKind.crescent:
    case ShapeKind.cloud:
    case ShapeKind.bubble:
      return false;
    default:
      return true;
  }
}

List<Offset> _ngon(int n, double w, double h, double start) => [
      for (var i = 0; i < n; i++)
        Offset(math.cos(start + i * 2 * math.pi / n) * w / 2, math.sin(start + i * 2 * math.pi / n) * h / 2),
    ];

List<Offset> _starPts(int tips, double inner, double w, double h) => [
      for (var i = 0; i < tips * 2; i++)
        Offset(
          math.cos(-math.pi / 2 + i * math.pi / tips) * (i.isEven ? 1.0 : inner) * w / 2,
          math.sin(-math.pi / 2 + i * math.pi / tips) * (i.isEven ? 1.0 : inner) * h / 2,
        ),
    ];

/// Points given in a -1..1 box, scaled to the shape's w x h.
List<Offset> _unit(List<List<double>> pts, double w, double h) =>
    [for (final p in pts) Offset(p[0] * w / 2, p[1] * h / 2)];

Path _heart(double w, double h) {
  // drawn in a 0..1 box, then centred
  Offset o(double x, double y) => Offset((x - 0.5) * w, (y - 0.5) * h);
  final p = Path()..moveTo(o(0.5, 0.95).dx, o(0.5, 0.95).dy);
  p.cubicTo(o(0.05, 0.62).dx, o(0.05, 0.62).dy, o(-0.02, 0.22).dx, o(-0.02, 0.22).dy, o(0.25, 0.08).dx, o(0.25, 0.08).dy);
  p.cubicTo(o(0.40, 0.00).dx, o(0.40, 0.00).dy, o(0.5, 0.12).dx, o(0.5, 0.12).dy, o(0.5, 0.25).dx, o(0.5, 0.25).dy);
  p.cubicTo(o(0.5, 0.12).dx, o(0.5, 0.12).dy, o(0.60, 0.00).dx, o(0.60, 0.00).dy, o(0.75, 0.08).dx, o(0.75, 0.08).dy);
  p.cubicTo(o(1.02, 0.22).dx, o(1.02, 0.22).dy, o(0.95, 0.62).dx, o(0.95, 0.62).dy, o(0.5, 0.95).dx, o(0.5, 0.95).dy);
  return p..close();
}

Path _union(List<Path> parts) {
  var out = parts.first;
  for (var i = 1; i < parts.length; i++) {
    out = Path.combine(PathOperation.union, out, parts[i]);
  }
  return out;
}

Path shapePath(EditorElement e) {
  final w = e.w, h = e.h;
  final rect = Rect.fromCenter(center: Offset.zero, width: w, height: h);
  final r = e.radius;
  switch (e.shape) {
    case ShapeKind.rect:
      return Path()..addRRect(RRect.fromRectAndRadius(rect, Radius.circular(r)));
    case ShapeKind.circle:
      return Path()..addOval(rect);
    case ShapeKind.triangle:
      return _roundedPolygon([Offset(0, -h / 2), Offset(w / 2, h / 2), Offset(-w / 2, h / 2)], r);
    case ShapeKind.star:
      return _roundedPolygon(_starPts(5, 0.45, w, h), r);
    case ShapeKind.star4:
      return _roundedPolygon(_starPts(4, 0.38, w, h), r);
    case ShapeKind.star6:
      return _roundedPolygon(_starPts(6, 0.55, w, h), r);
    case ShapeKind.diamond:
      return _roundedPolygon([Offset(0, -h / 2), Offset(w / 2, 0), Offset(0, h / 2), Offset(-w / 2, 0)], r);
    case ShapeKind.pentagon:
      return _roundedPolygon(_ngon(5, w, h, -math.pi / 2), r);
    case ShapeKind.hexagon:
      return _roundedPolygon(_ngon(6, w, h, 0), r);
    case ShapeKind.octagon:
      return _roundedPolygon(_ngon(8, w, h, math.pi / 8), r);
    case ShapeKind.rightTriangle:
      return _roundedPolygon([Offset(-w / 2, -h / 2), Offset(w / 2, h / 2), Offset(-w / 2, h / 2)], r);
    case ShapeKind.parallelogram:
      return _roundedPolygon(
          [Offset(-w / 2 + w * 0.25, -h / 2), Offset(w / 2, -h / 2), Offset(w / 2 - w * 0.25, h / 2), Offset(-w / 2, h / 2)], r);
    case ShapeKind.trapezoid:
      return _roundedPolygon(
          [Offset(-w / 2 + w * 0.2, -h / 2), Offset(w / 2 - w * 0.2, -h / 2), Offset(w / 2, h / 2), Offset(-w / 2, h / 2)], r);
    case ShapeKind.arrow:
      return _roundedPolygon(
          _unit(const [
            [-1, -0.35],
            [0.1, -0.35],
            [0.1, -1],
            [1, 0],
            [0.1, 1],
            [0.1, 0.35],
            [-1, 0.35],
          ], w, h),
          r);
    case ShapeKind.cross:
      return _roundedPolygon(
          _unit(const [
            [-0.34, -1],
            [0.34, -1],
            [0.34, -0.34],
            [1, -0.34],
            [1, 0.34],
            [0.34, 0.34],
            [0.34, 1],
            [-0.34, 1],
            [-0.34, 0.34],
            [-1, 0.34],
            [-1, -0.34],
            [-0.34, -0.34],
          ], w, h),
          r);
    case ShapeKind.chevron:
      return _roundedPolygon(
          _unit(const [
            [-1, -1],
            [0.3, -1],
            [1, 0],
            [0.3, 1],
            [-1, 1],
            [-0.3, 0],
          ], w, h),
          r);
    case ShapeKind.bolt:
      return _roundedPolygon(
          _unit(const [
            [0.25, -1],
            [-0.6, 0.1],
            [-0.05, 0.1],
            [-0.3, 1],
            [0.65, -0.2],
            [0.08, -0.2],
          ], w, h),
          r);
    case ShapeKind.heart:
      return _heart(w, h);
    case ShapeKind.semicircle:
      return Path()
        ..moveTo(-w / 2, h / 2)
        ..arcTo(Rect.fromLTWH(-w / 2, -h / 2, w, h * 2), math.pi, math.pi, false)
        ..close();
    case ShapeKind.ring:
      return Path()
        ..fillType = PathFillType.evenOdd
        ..addOval(rect)
        ..addOval(Rect.fromCenter(center: Offset.zero, width: w * 0.55, height: h * 0.55));
    case ShapeKind.crescent:
      return Path.combine(
        PathOperation.difference,
        Path()..addOval(rect),
        Path()..addOval(rect.shift(Offset(w * 0.28, 0)).deflate(math.min(w, h) * 0.04)),
      );
    case ShapeKind.bubble:
      final body = Rect.fromLTRB(-w / 2, -h / 2, w / 2, h * 0.3);
      final rr = RRect.fromRectAndRadius(body, Radius.circular(math.min(w, h) * 0.18));
      final tail = Path()
        ..moveTo(-w * 0.28, h * 0.2)
        ..lineTo(-w * 0.36, h / 2)
        ..lineTo(-w * 0.05, h * 0.2)
        ..close();
      return Path.combine(PathOperation.union, Path()..addRRect(rr), tail);
    case ShapeKind.cloud:
      return _union([
        Path()..addOval(Rect.fromLTWH(-w * 0.50, -h * 0.05, w * 0.42, h * 0.55)),
        Path()..addOval(Rect.fromLTWH(-w * 0.32, -h * 0.50, w * 0.46, h * 0.70)),
        Path()..addOval(Rect.fromLTWH(-w * 0.02, -h * 0.38, w * 0.42, h * 0.62)),
        Path()..addOval(Rect.fromLTWH(w * 0.12, -h * 0.05, w * 0.38, h * 0.55)),
        Path()..addRRect(RRect.fromRectAndRadius(Rect.fromLTWH(-w * 0.34, h * 0.05, w * 0.68, h * 0.45), Radius.circular(h * 0.2))),
      ]);
  }
}

/// Picture shown INSIDE the shape (Shape > Crop): the cropped part of the file,
/// flipped / turned as set, covering the shape's box and clipped to its outline.
void _paintShapeImage(Canvas c, EditorElement e, Path path, Rect bounds, String dir) {
  if (e.file.isEmpty) return;
  final img = ImageStore.get('$dir/${e.file}');
  if (img == null) return;
  final src = Rect.fromLTRB(
    img.width * e.cropL,
    img.height * e.cropT,
    img.width * (1 - e.cropR),
    img.height * (1 - e.cropB),
  );
  if (src.width < 1 || src.height < 1) return;
  final turns = e.imgTurns % 4;
  final odd = turns.isOdd;
  c.save();
  c.clipPath(path, doAntiAlias: true);
  if (turns != 0) c.rotate(turns * math.pi / 2);
  if (e.flipH || e.flipV) c.scale(e.flipH ? -1.0 : 1.0, e.flipV ? -1.0 : 1.0);
  // After a quarter turn the picture's own width runs along the box height.
  final dst = Rect.fromCenter(
    center: Offset.zero,
    width: odd ? bounds.height : bounds.width,
    height: odd ? bounds.width : bounds.height,
  );
  c.drawImageRect(img, src, dst, Paint()
    ..filterQuality = FilterQuality.high
    ..isAntiAlias = true);
  c.restore();
}

/// [assetsDir] is only needed to draw a picture inside the shape.
void paintShape(Canvas c, EditorElement e, {String? assetsDir}) {
  // Color Filters (brightness, contrast, ...) work like on a picture.
  final cf = adjustFilter(e);
  if (cf != null) {
    c.saveLayer(null, Paint()..colorFilter = cf);
    _paintShapeBody(c, e, assetsDir);
    c.restore();
    return;
  }
  _paintShapeBody(c, e, assetsDir);
}

void _paintShapeBody(Canvas c, EditorElement e, String? assetsDir) {
  if (!shapeIsCropped(e)) {
    _paintShapeFull(c, e, assetsDir);
    return;
  }
  // Shape Crop: the visible part is moved to the origin and everything else is
  // clipped away. Uncropped sides stay open so a border / shadow is not cut.
  final vis = shapeVisibleRect(e);
  final open = e.strokeW + e.shadowBlur * 2 + e.blur * 3 + 8;
  final clip = Rect.fromLTRB(
    e.scL == 0 ? vis.left - open : vis.left,
    e.scT == 0 ? vis.top - open : vis.top,
    e.scR == 0 ? vis.right + open : vis.right,
    e.scB == 0 ? vis.bottom + open : vis.bottom,
  );
  c.save();
  c.translate(-vis.center.dx, -vis.center.dy);
  c.clipRect(clip, doAntiAlias: true);
  _paintShapeFull(c, e, assetsDir);
  c.restore();
}

void _paintShapeFull(Canvas c, EditorElement e, String? assetsDir) {
  final path = shapePath(e);
  final bounds = Rect.fromCenter(center: Offset.zero, width: e.w, height: e.h);

  // Blur Radius: the whole shape (fill, picture, border, shadow) is blurred.
  final blurred = e.blur > 0;
  if (blurred) {
    c.saveLayer(
      bounds.inflate(e.blur * 3 + e.strokeW + e.shadowBlur * 2 + 8),
      Paint()..imageFilter = ImageFilter.blur(sigmaX: e.blur, sigmaY: e.blur, tileMode: TileMode.decal),
    );
  }

  final fillOp = e.fillOp.clamp(0.0, 1.0).toDouble();

  // Shadow belongs to the body of the shape, so it follows the FILL opacity.
  if (e.shadowBlur > 0 && fillOp > 0) {
    final shadowA = (((e.shadowColor >> 24) & 0xFF) * fillOp).round().clamp(0, 255).toInt();
    c.drawPath(
      path.shift(Offset(0, e.shadowBlur / 2)),
      Paint()
        ..color = Color((shadowA << 24) | (e.shadowColor & 0xFFFFFF))
        ..maskFilter = MaskFilter.blur(BlurStyle.normal, e.shadowBlur / 2),
    );
  }

  // Inside of the shape (colour / gradient + picture). Fill Opacity fades ONLY
  // this part; the border below has its own opacity.
  if (fillOp > 0) {
    final fadeFill = fillOp < 1;
    if (fadeFill) {
      c.saveLayer(
        bounds.inflate(4),
        Paint()..color = Color.fromRGBO(255, 255, 255, fillOp),
      );
    }
    c.drawPath(path, fillPaint(e.fill, e.gradients['fill'], bounds));
    if (assetsDir != null) _paintShapeTexture(c, e, path, bounds, assetsDir);
    if (assetsDir != null) _paintShapeImage(c, e, path, bounds, assetsDir);
    if (fadeFill) c.restore();
  }

  if (e.strokeW > 0) {
    // Border grows OUTWARD only: a line twice as wide is centred on the outline, then the
    // inside of the shape is wiped out of that layer, so only the outer half stays and the
    // inside keeps its size.
    //
    // This used to cut the border with `Path.combine(difference, ...)` + a clip on EVERY frame:
    // a boolean operation on the outline is slow CPU work (it got worse with every point / curve of
    // the shape and with the border width). Wiping the inside with BlendMode.clear needs no path
    // maths at all; the GPU does it.
    // Stroke Opacity: the layer fades the border as one piece (also for gradients).
    final op = e.strokeOp.clamp(0.0, 1.0).toDouble();
    c.saveLayer(
      bounds.inflate(e.strokeW * 2 + 16),
      Paint()..color = Color.fromRGBO(255, 255, 255, op),
    );
    c.drawPath(
      path,
      fillPaint(e.strokeColor, e.gradients['stroke'], bounds)
        ..style = PaintingStyle.stroke
        ..strokeWidth = e.strokeW * 2
        ..strokeJoin = StrokeJoin.round,
    );
    c.drawPath(
      path,
      Paint()
        ..style = PaintingStyle.fill
        ..blendMode = BlendMode.clear
        ..isAntiAlias = true,
    );
    c.restore();
  }

  if (blurred) c.restore();
}

/// Texture of the shape: the picture covers the shape's inside (above the
/// colour / gradient, below the picture inside and the border). Fill Opacity
/// already fades the whole inside; the texture's own opacity fades it further.
void _paintShapeTexture(Canvas c, EditorElement e, Path path, Rect bounds, String dir) {
  final shader = textureShader(e, bounds, dir);
  if (shader == null) return;
  final alpha = TextureSpec.of(e)?.alpha ?? 1.0;
  final layer = alpha < 1;
  if (layer) {
    c.saveLayer(bounds.inflate(4), Paint()..color = Color.fromRGBO(255, 255, 255, alpha));
  }
  c.drawPath(path, Paint()
    ..shader = shader
    ..isAntiAlias = true);
  if (layer) c.restore();
}
