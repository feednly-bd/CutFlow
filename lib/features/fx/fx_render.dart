import 'dart:math' as math;
import 'dart:typed_data';
import 'dart:ui';
import '../../core/interfaces/element_extension.dart';
import '../../core/interfaces/element_renderer.dart';
import '../../core/models/editor_element_model.dart';
import '../../core/utils/element_bounds.dart';
import 'fx_data.dart';
import 'fx_math.dart';
import '../../app/theme/colors.dart';

/// Plugs the layer effects into the render pipeline: wherever a layer is drawn
/// (canvas, layer thumbnails, Merge, Export) the effects are applied the same
/// way. The layer's own pixels / text / shape are never changed.
///
/// Order (back to front), all inside the 3D Rotate + Perspective transform:
///   3D Shadow -> Shadow -> 3D Text sides -> face (layer + Emboss + Inner Shadow)
class FxExtension extends ElementExtension {
  const FxExtension();

  @override
  String get id => FxStore.key;

  @override
  double margin(EditorElement e) {
    final fx = FxSet.of(e);
    if (!fx.any) return 0;
    return fx.margin(elementLocalBounds(e));
  }

  @override
  bool paintElement(
    Canvas canvas,
    EditorElement e, {
    required String assetsDir,
    required bool original,
    required VoidCallback paint,
  }) {
    if (original) return false; // "compare with original" shows the plain layer
    final fx = FxSet.of(e);
    if (!fx.any) return false;

    final box = elementLocalBounds(e);
    // What the plain layer itself draws around its box (outline, blur, old shadow).
    final content = box.inflate(e.strokeW + e.blur * 3 + e.shadowBlur * 2 + 8);

    // The face: the layer with Emboss and Inner Shadow on top.
    VoidCallback face = paint;
    if (fx.emboss != null || fx.inner != null) {
      face = () => _paintFace(canvas, content, paint, fx);
    }
    // Solid: face + the sides of the 3D Text.
    VoidCallback solid = face;
    final t3 = fx.t3d;
    if (t3 != null) {
      solid = () {
        _paintExtrude(canvas, content, paint, t3);
        face();
      };
    }

    // A layer with a plate behind it (a text background box): the shadow of the
    // content must fall ON the plate, never behind it. So the plate is drawn
    // first, then the shadow (cut to the plate), then the content on top.
    final renderer = ElementRendererRegistry.maybeOf(e.type);
    final plated = renderer != null && renderer.hasBacking(e) && (fx.shadow != null || fx.s3d != null);

    void body() {
      final s3 = fx.s3d;
      final sh = fx.shadow;
      if (plated) {
        final r = renderer!;
        void caster() => r.paintContent(canvas, e, assetsDir: assetsDir);
        void plate() => r.paintBacking(canvas, e, assetsDir: assetsDir);
        void plateMask() => r.paintBackingMask(canvas, e, assetsDir: assetsDir);
        VoidCallback faceOf(VoidCallback p) =>
            (fx.emboss != null || fx.inner != null) ? () => _paintFace(canvas, content, p, fx) : p;

        final area = content.inflate(32);
        faceOf(plate)();
        if (s3 != null) {
          _paintOnPlate(canvas, area, plateMask, () => _paintShadow3d(canvas, content, box, caster, s3));
        }
        if (sh != null) {
          _paintOnPlate(canvas, area, plateMask, () => _paintDropShadow(canvas, content, caster, sh));
        }
        if (t3 != null) _paintExtrude(canvas, content, caster, t3);
        faceOf(caster)();
        return;
      }
      if (s3 != null) _paintShadow3d(canvas, content, box, solid, s3);
      if (sh != null) _paintDropShadow(canvas, content, solid, sh);
      solid();
    }

    final m = fx.matrix(box);
    if (m != null) {
      canvas.save();
      canvas.transform(m);
      body();
      canvas.restore();
    } else {
      body();
    }
    return true;
  }
}

Color _rgb(int argb) => Color(0xFF000000 | (argb & 0xFFFFFF));

/// Layer paint that fades a group to [a] (0..1).
Paint _fade(double a) => Paint()..color = Color.fromRGBO(255, 255, 255, a.clamp(0.0, 1.0).toDouble());

Paint _blurPaint(double blur) => Paint()
  ..imageFilter = ImageFilter.blur(sigmaX: blur / 2, sigmaY: blur / 2, tileMode: TileMode.decal);

/// Draws the layer at [off], and (when [grow] > 0) also at a ring of offsets
/// around it, so its silhouette is "grown" by [grow] pixels.
void _drawGrown(Canvas c, VoidCallback paint, double grow, Offset off) {
  c.save();
  c.translate(off.dx, off.dy);
  paint();
  for (final o in ringOffsets(grow)) {
    c.save();
    c.translate(o.dx, o.dy);
    paint();
    c.restore();
  }
  c.restore();
}

// ───────────────────────── Shadow ─────────────────────────

/// Draws [shadow] and keeps only the part that lies on the plate ([plateMask]
/// draws the plate's shape in solid white), so it never spills outside it.
void _paintOnPlate(Canvas c, Rect area, VoidCallback plateMask, VoidCallback shadow) {
  c.saveLayer(area, Paint());
  shadow();
  c.saveLayer(area, Paint()..blendMode = BlendMode.dstIn);
  plateMask();
  c.restore();
  c.restore();
}

void _paintDropShadow(Canvas c, Rect content, VoidCallback paint, ShadowFx s) {
  final a = s.opacity * colorAlpha(s.color);
  if (a <= 0) return;
  final off = lightOffset(s.angle, s.dist);
  final b = content.inflate(s.dist + s.blur * 3 + s.spread + 8);
  c.saveLayer(b, _fade(a));
  if (s.blur > 0) c.saveLayer(b, _blurPaint(s.blur));
  c.saveLayer(b, Paint()..colorFilter = ColorFilter.mode(_rgb(s.color), BlendMode.srcIn));
  _drawGrown(c, paint, s.spread, off);
  c.restore();
  if (s.blur > 0) c.restore();
  c.restore();
}

// ───────────────────────── Face: Inner Shadow + Emboss ─────────────────────────

void _paintFace(Canvas c, Rect content, VoidCallback paint, FxSet fx) {
  // Group, so the passes below only ever touch the layer's own pixels.
  c.saveLayer(content, Paint());
  paint();
  final emb = fx.emboss;
  if (emb != null) {
    final hi = _rgb(emb.hiColor).withOpacity((emb.hiOpacity * colorAlpha(emb.hiColor)).clamp(0.0, 1.0).toDouble());
    final sh = _rgb(emb.shColor).withOpacity((emb.shOpacity * colorAlpha(emb.shColor)).clamp(0.0, 1.0).toDouble());
    // Raised: light edge towards the light, dark edge away. Deboss swaps them.
    final toLight = dirVector(emb.angle);
    final sign = emb.deboss ? -1.0 : 1.0;
    final hiOff = Offset(-toLight.dx * emb.depth * sign, -toLight.dy * emb.depth * sign);
    final shOff = Offset(toLight.dx * emb.depth * sign, toLight.dy * emb.depth * sign);
    _innerPass(c, content, paint, color: hi, blur: emb.soften, off: hiOff, choke: 0);
    _innerPass(c, content, paint, color: sh, blur: emb.soften, off: shOff, choke: 0);
  }
  final inn = fx.inner;
  if (inn != null) {
    final a = inn.opacity * colorAlpha(inn.color);
    if (a > 0) {
      _innerPass(c, content, paint,
          color: _rgb(inn.color).withOpacity(a.clamp(0.0, 1.0).toDouble()),
          blur: inn.blur,
          off: lightOffset(inn.angle, inn.dist),
          choke: inn.choke);
    }
  }
  c.restore();
}

/// One inside shadow: the area OUTSIDE the (shifted, grown) silhouette is
/// filled with [color], blurred, and laid on the layer only where the layer
/// has pixels (`srcATop`).
void _innerPass(
  Canvas c,
  Rect content,
  VoidCallback paint, {
  required Color color,
  required double blur,
  required Offset off,
  required double choke,
}) {
  if (color.alpha == 0) return;
  // Room for the blur so it does not fade out at the edge of the group.
  final b = content.inflate(blur * 3 + off.distance + choke + 8);
  c.saveLayer(b, Paint()..blendMode = BlendMode.srcATop);
  if (blur > 0) c.saveLayer(b, _blurPaint(blur));
  c.drawRect(b, Paint()..color = color);
  c.saveLayer(b, Paint()..blendMode = BlendMode.dstOut);
  _drawGrown(c, paint, choke, off);
  c.restore();
  if (blur > 0) c.restore();
  c.restore();
}

// ───────────────────────── 3D Text ─────────────────────────

void _paintExtrude(Canvas c, Rect content, VoidCallback paint, Text3dFx t) {
  final dir = dirVector(t.angle);
  final b = content.inflate(t.depth + 8);
  final base = _rgb(t.color);
  c.saveLayer(b, _fade(t.sideOpacity * colorAlpha(t.color)));
  if (t.shade <= 0) {
    // One flat colour: all copies in one group.
    final steps = extrudeSteps(t.depth);
    c.saveLayer(b, Paint()..colorFilter = ColorFilter.mode(base, BlendMode.srcIn));
    for (var i = steps; i >= 1; i--) {
      final f = i / steps;
      c.save();
      c.translate(dir.dx * t.depth * f, dir.dy * t.depth * f);
      paint();
      c.restore();
    }
    c.restore();
  } else {
    // Darker towards the back: one tinted copy per step (back to front).
    final steps = extrudeSteps(t.depth, maxSteps: 48);
    for (var i = steps; i >= 1; i--) {
      final f = i / steps;
      final col = Color.lerp(base, AppColors.black, (t.shade * f).clamp(0.0, 1.0).toDouble())!;
      c.saveLayer(b, Paint()..colorFilter = ColorFilter.mode(col, BlendMode.srcIn));
      c.translate(dir.dx * t.depth * f, dir.dy * t.depth * f);
      paint();
      c.restore();
    }
  }
  c.restore();
}

// ───────────────────────── 3D Shadow ─────────────────────────

void _paintShadow3d(Canvas c, Rect content, Rect box, VoidCallback paint, Shadow3dFx s) {
  final a = s.opacity * colorAlpha(s.color);
  if (a <= 0) return;
  final fade = s.fade.clamp(0.0, 1.0).toDouble();
  final tint = Paint()..colorFilter = ColorFilter.mode(_rgb(s.color), BlendMode.srcIn);
  Color white(double alpha) => Color.fromRGBO(255, 255, 255, alpha.clamp(0.0, 1.0).toDouble());

  if (s.style == 0) {
    // Long shadow: copies stacked along the direction, fading out.
    if (s.length <= 0) return;
    final dir = dirVector(s.angle);
    final b = content.inflate(s.length + s.blur * 3 + 8);
    final steps = extrudeSteps(s.length);
    c.saveLayer(b, _fade(a));
    if (s.blur > 0) c.saveLayer(b, _blurPaint(s.blur));
    c.saveLayer(b, Paint());
    c.saveLayer(b, tint);
    for (var i = 1; i <= steps; i++) {
      final f = i / steps;
      c.save();
      c.translate(dir.dx * s.length * f, dir.dy * s.length * f);
      paint();
      c.restore();
    }
    c.restore();
    if (fade > 0) {
      // Starts at the near edge of the layer, ends at the tip of the shadow.
      final half = (dir.dx.abs() * box.width + dir.dy.abs() * box.height) / 2;
      c.saveLayer(b, Paint()..blendMode = BlendMode.dstIn);
      c.drawRect(
        b,
        Paint()
          ..shader = Gradient.linear(
            Offset(dir.dx * half, dir.dy * half),
            Offset(dir.dx * (half + s.length), dir.dy * (half + s.length)),
            [white(1), white(1 - fade)],
          ),
      );
      c.restore();
    }
    c.restore();
    if (s.blur > 0) c.restore();
    c.restore();
    return;
  }

  // Floor shadow: the layer flipped under its bottom edge, squashed and leaned.
  final hf = (s.height / 100).clamp(0.05, 1.0).toDouble();
  final k = math.tan(s.lean.clamp(-75.0, 75.0) * math.pi / 180);
  final bottom = box.bottom;
  final reach = math.max(box.width, box.height) * 2 + s.gap.abs() + s.blur * 3 + 8;
  final b = content.inflate(reach);
  final m = Float64List.fromList(<double>[
    1, 0, 0, 0, //
    -k, -hf, 0, 0, //
    0, 0, 1, 0, //
    k * bottom, bottom * (1 + hf) + s.gap, 0, 1,
  ]);
  c.saveLayer(b, _fade(a));
  if (s.blur > 0) c.saveLayer(b, _blurPaint(s.blur));
  c.saveLayer(b, Paint());
  c.saveLayer(b, tint);
  c.save();
  c.transform(m);
  paint();
  c.restore();
  c.restore();
  if (fade > 0) {
    final y0 = bottom + s.gap;
    final y1 = y0 + math.max(1.0, box.height * hf);
    c.saveLayer(b, Paint()..blendMode = BlendMode.dstIn);
    c.drawRect(
      b,
      Paint()..shader = Gradient.linear(Offset(0, y0), Offset(0, y1), [white(1), white(1 - fade)]),
    );
    c.restore();
  }
  c.restore();
  if (s.blur > 0) c.restore();
  c.restore();
}
