import 'dart:convert' show jsonEncode;
import 'dart:math' as math;
import 'package:flutter/material.dart';
import '../../core/interfaces/element_renderer.dart';
import '../../core/models/editor_element_model.dart';
import '../../core/services/font_service.dart';
import '../../core/services/paint_service.dart';
import '../../core/utils/raster_cache.dart';
import '../../shared/texture/texture_spec.dart';
import 'options/text_curve.dart';
import 'text_bg_runs.dart';
import 'text_bg_styles.dart';
import 'text_run_styles.dart';
import 'text_runs.dart';
import '../../app/theme/colors.dart';

/// Draws text layers (fill, outline, shadow, background box).
class TextRenderer extends ElementRenderer {
  const TextRenderer();

  @override
  Size measure(EditorElement e) {
    final h = buildText(e).height; // (also fits e.w to the text when autoFit)
    return Size(e.w, h + TextCurve.sagitta(e.w, TextCurve.amount(e)).abs());
  }

  @override
  void paint(Canvas canvas, EditorElement e, {required String assetsDir, required bool original}) =>
      paintText(canvas, e, assetsDir: assetsDir);

  @override
  bool hasBacking(EditorElement e) => e.bgColor != 0 || e.gradients['bg'] != null;

  @override
  void paintBacking(Canvas canvas, EditorElement e, {required String assetsDir}) =>
      paintText(canvas, e, assetsDir: assetsDir, part: TextPart.backing);

  @override
  void paintBackingMask(Canvas canvas, EditorElement e, {required String assetsDir}) =>
      paintText(canvas, e, assetsDir: assetsDir, part: TextPart.mask);

  @override
  void paintContent(Canvas canvas, EditorElement e, {required String assetsDir}) =>
      paintText(canvas, e, assetsDir: assetsDir, part: TextPart.content);

  /// Corners and the other side handles scale the whole text proportionally. The
  /// Right Middle handle changes only the WIDTH of the box: the font stays the
  /// same and the lines break again (more / fewer lines).
  @override
  bool supportsFreeResize(EditorElement e, int hx, int hy) => hx == 1 && hy == 0;

  @override
  void applyFreeResize(EditorElement e, EditorElement start, FreeResize r) {
    // localW is the whole box (text + Left / Right padding): the text gets the rest.
    final pad = textPadActive(start) ? start.padL + start.padR : 0.0;
    e.autoFit = false; // a fixed width from now on: the text re-wraps inside it
    // Never wider than the text itself: when the whole text already fits on
    // one line, dragging further out must not add empty space inside the box.
    final natural = naturalTextWidth(start);
    e.w = math.max(kMinTextWidth, math.min(r.localW - pad, math.max(kMinTextWidth, natural)));
  }
}

/// Width of the widest line of [e]'s text when nothing forces it to wrap (only
/// real line breaks do): the widest the box can usefully be.
double naturalTextWidth(EditorElement e) {
  final copy = EditorElement.fromJson(e.toJson())..autoFit = true;
  final saved = textCanvasWidth;
  textCanvasWidth = 0; // no canvas limit: measure the unwrapped text
  try {
    buildText(copy);
  } finally {
    textCanvasWidth = saved;
  }
  return copy.w.ceilToDouble();
}

/// Narrowest line the Right Middle handle may leave.
const double kMinTextWidth = 20;

/// One stretch of text drawn with one look (see [_segments]).
class _Seg {
  const _Seg(this.start, this.end, this.color, this.style);
  final int start;
  final int end;

  /// Own ARGB colour from `TextRuns`, or null.
  final int? color;

  /// Own style from `TextRunStyles`, or null.
  final TextRunStyle? style;
}

/// Cuts the text of [e] at every border of a letter colour or letter style.
/// With [geometryOnly] (the outline pass) colour runs are ignored: the outline
/// only has to follow the shape of the letters (font, size, spacing ...).
List<_Seg> _segments(EditorElement e, {required bool geometryOnly}) {
  final colors = geometryOnly ? const <TextRun>[] : TextRuns.read(e);
  final styles = TextRunStyles.read(e);
  if (colors.isEmpty && styles.isEmpty) return const <_Seg>[];
  final len = e.text.length;
  final cuts = <int>{0, len};
  for (final r in colors) {
    cuts..add(r.start)..add(r.end);
  }
  for (final r in styles) {
    cuts..add(r.start)..add(r.end);
  }
  final pts = cuts.where((x) => x >= 0 && x <= len).toList()..sort();
  final out = <_Seg>[];
  for (var i = 0; i + 1 < pts.length; i++) {
    final a = pts[i], b = pts[i + 1];
    if (b <= a) continue;
    int? col;
    for (final r in colors) {
      if (a >= r.start && a < r.end) col = r.color;
    }
    TextRunStyle? st;
    for (final r in styles) {
      if (a >= r.start && a < r.end) st = r;
    }
    out.add(_Seg(a, b, col, st));
  }
  return out;
}

/// Shader of the own texture of some letters (a `TextureSpec` map), or null.
typedef RunTextureShader = Shader? Function(Map<String, dynamic> tex);

/// [shader] (optional) paints the glyphs (or the outline when [stroke]) with a gradient / texture.
///
/// Letters / words that have their own look (picked on the canvas and edited
/// with Color, Font, Style, Size, Spacing, Opacity or Texture) are drawn with
/// it; everything else keeps the layer's settings. The outline pass always
/// covers the whole text (with the letters' own font / size / spacing).
///
/// [plainShader]: paint of letters that switched the layer texture off (the
/// layer gradient, or null for the plain colour). [runShader]: builds the
/// shader of letters with a texture of their own.
TextPainter buildText(
  EditorElement e, {
  bool stroke = false,
  Shader? shader,
  Shader? plainShader,
  RunTextureShader? runShader,
}) {
  TextStyle styleFor(_Seg? seg) {
    final st = seg?.style;
    final runColor = seg?.color;
    final size = st?.size ?? e.fontSize;
    final bold = st?.bold ?? e.bold;
    final italic = st?.italic ?? e.italic;
    final underline = st?.underline ?? e.underline;
    final alpha = (st?.alpha ?? 1.0).clamp(0.0, 1.0).toDouble();

    Color? color;
    Paint? fg;
    if (stroke) {
      fg = Paint()
        ..style = PaintingStyle.stroke
        ..strokeWidth = e.strokeW * 2
        ..strokeJoin = StrokeJoin.round
        ..color = Color(e.strokeColor)
        ..shader = shader;
    } else if (runColor != null) {
      final c = Color(runColor);
      color = alpha < 1 ? c.withOpacity((c.opacity * alpha).clamp(0.0, 1.0).toDouble()) : c;
    } else {
      Shader? eff = shader;
      var a = alpha;
      final tx = st?.tex;
      if (tx is Map) {
        final own = runShader?.call(Map<String, dynamic>.from(tx));
        if (own != null) {
          eff = own;
          final o = tx['opacity'];
          if (o is num) a *= (o.toDouble().clamp(0.0, 100.0).toDouble() / 100);
        }
      } else if (tx == false) {
        eff = plainShader;
      }
      if (eff != null) {
        fg = Paint()
          ..shader = eff
          ..color = Color.fromRGBO(255, 255, 255, a);
      } else {
        final c = Color(e.color);
        color = a < 1 ? c.withOpacity((c.opacity * a).clamp(0.0, 1.0).toDouble()) : c;
      }
    }

    return TextStyle(
      fontSize: size,
      fontFamily: resolveFontFamily(st?.font ?? e.font),
      fontWeight: bold ? FontWeight.bold : FontWeight.normal,
      fontStyle: italic ? FontStyle.italic : FontStyle.normal,
      decoration: (!stroke && underline) ? TextDecoration.underline : TextDecoration.none,
      letterSpacing: st?.spacing ?? e.letterSpacing,
      height: e.lineHeight,
      color: fg == null ? color : null,
      foreground: fg,
      shadows: (!stroke && e.shadowBlur > 0)
          ? [
              Shadow(
                color: Color(e.shadowColor),
                blurRadius: e.shadowBlur,
                offset: Offset(0, e.shadowBlur / 3),
              )
            ]
          : null,
    );
  }

  final segs = _segments(e, geometryOnly: stroke);
  final InlineSpan span;
  if (segs.isEmpty) {
    span = TextSpan(text: e.text, style: styleFor(null));
  } else {
    // Every piece carries its full style (no inheritance), so a piece with its
    // own colour / texture never mixes with the paint of the pieces around it.
    span = TextSpan(children: [
      for (final g in segs) TextSpan(text: e.text.substring(g.start, g.end), style: styleFor(g)),
    ]);
  }
  final tp = TextPainter(
    text: span,
    textAlign: TextAlign.values[e.align.clamp(0, TextAlign.values.length - 1).toInt()],
    textDirection: TextDirection.ltr,
  );
  if (e.autoFit) {
    // The box hugs the text: width = the widest line, whatever the font,
    // size, spacing or text is.
    // ... but never wider than the canvas: longer text wraps into more lines.
    final limit = textCanvasWidth > 0 ? math.max(20.0, textCanvasWidth / (e.scale <= 0 ? 1.0 : e.scale)) : double.infinity;
    tp.layout(minWidth: 0, maxWidth: limit);
    e.w = math.max(1.0, math.min(tp.width, limit));
    tp.layout(minWidth: e.w, maxWidth: e.w);
    return tp;
  }
  tp.layout(minWidth: e.w, maxWidth: e.w);
  return tp;
}

/// Shader for the own texture [tex] of some letters, over [bounds].
Shader? _runTextureShader(Map<String, dynamic> tex, Rect bounds, String? dir) {
  final probe = EditorElement(id: '_run', type: ElementType.text, ext: {TextureSpec.key: tex});
  return textureShader(probe, bounds, dir);
}

/// The background box: the text box plus the padding plus the Background size
/// growth of each side (negative = cut into the text, large = past the canvas).
/// Every side moves on its own; the box never gets thinner than 1 px.
Rect textBgRect(EditorElement e, Rect textRect) {
  final l = textRect.left - e.padL - textBgGrow(e, 'l');
  final t = textRect.top - e.padT - textBgGrow(e, 't');
  final r = textRect.right + e.padR + textBgGrow(e, 'r');
  final b = textRect.bottom + e.padB + textBgGrow(e, 'b');
  return Rect.fromLTRB(l, t, math.max(r, l + 1), math.max(b, t + 1));
}

/// Which part of a text layer is drawn: everything, only the background box
/// (`backing`), everything but the box (`content`), or the box as a solid white
/// shape (`mask`, to cut a shadow to the box).
enum TextPart { all, backing, content, mask }

void paintText(Canvas c, EditorElement e, {String? assetsDir, TextPart part = TextPart.all}) {
  final k = TextCurve.amount(e);
  // Text WITH an outline (Stroke) and curved text are expensive to draw: the outline is a second
  // layout and a second, much slower pass over every glyph, and the Curve would repeat all of it in
  // 24-160 strips. Both are drawn ONCE into an image (while only the position / rotation / zoom
  // change) and later frames only copy it. Plain text keeps drawing directly (always sharp).
  if (k == 0 && e.strokeW <= 0) {
    _textPlan(e, assetsDir).draw(c, part);
    return;
  }

  // The key holds everything the drawing depends on except where the layer is (position and
  // rotation are applied by the canvas around it).
  String key;
  try {
    final j = e.toJson();
    for (final f in const ['id', 'name', 'x', 'y', 'rotation', 'opacity', 'visible', 'locked', 'blend']) {
      j.remove(f);
    }
    key = 'text|$part|${assetsDir ?? ''}|${textCanvasWidth.toStringAsFixed(1)}|${FontService.instance.revision}|${jsonEncode(j)}';
  } catch (_) {
    key = '';
  }

  ({void Function(Canvas, TextPart) draw, double height})? plan;
  ({void Function(Canvas, TextPart) draw, double height}) planOf() => plan ??= _textPlan(e, assetsDir);

  final ras = key.isEmpty
      ? null
      : RasterCache.get(
          key,
          () => _bentRect(e, planOf().height),
          RasterCache.scaleOf(c),
          (cv) {
            planOf().draw(cv, part);
            return planOf().height;
          },
        );
  if (ras != null) {
    if (k == 0) {
      c.drawImageRect(
        ras.image,
        Rect.fromLTWH(0, 0, ras.image.width.toDouble(), ras.image.height.toDouble()),
        ras.bounds,
        Paint()..filterQuality = FilterQuality.medium,
      );
    } else {
      _paintBent(c, e, k, null, ras.meta, ras: ras);
    }
    return;
  }
  final p = planOf();
  if (k == 0) {
    p.draw(c, part);
  } else {
    _paintBent(c, e, k, (cc) => p.draw(cc, part), p.height);
  }
}

/// The area the flat text drawing needs around its box (outline, shadow, background, padding),
/// i.e. everything the Curve has to bend.
Rect _bentRect(EditorElement e, double h) {
  final pad = textPadActive(e) ? math.max(math.max(e.padL, e.padR), math.max(e.padT, e.padB)) : 0.0;
  final ex = e.strokeW + e.shadowBlur * 3 + e.blur * 3 + 8 + pad + textBgGrowMax(e) + (TextBgRuns.hasAny(e) ? e.fontSize * 0.7 : 0.0);
  final half = e.w / 2 + ex;
  final v = h / 2 + ex;
  return Rect.fromLTRB(-half, -v, half, v);
}

/// Text on an arc (Curve option): the finished, flat text is drawn in thin
/// vertical strips, every strip moved and turned onto the circle. Everything
/// the flat text has (colours, letter colours, gradient, texture, outline,
/// background box, shadow) bends with it, because the strips are cut out of
/// the very same drawing.
///
/// [k] -100..100: positive = arch (ends lower), negative = valley.
/// [draw] draws the flat text; with [ras] the strips copy the slice of that finished image instead.
void _paintBent(Canvas c, EditorElement e, double k, void Function(Canvas)? draw, double h, {RasterEntry? ras}) {
  final w = e.w;
  final r = w / TextCurve.theta(k); // signed radius
  final sag = TextCurve.sagitta(w, k);
  final rb = _bentRect(e, h);
  final half = rb.right;
  final v = rb.bottom;
  final n = (half * 2 / 3).ceil().clamp(24, 160).toInt();
  final sw = half * 2 / n;
  final img = ras?.image;
  final stripPaint = Paint()..filterQuality = FilterQuality.medium;
  for (var i = 0; i < n; i++) {
    final xc = -half + (i + 0.5) * sw;
    final phi = xc / r;
    c.save();
    c.translate(r * math.sin(phi), r * (1 - math.cos(phi)) - sag / 2);
    c.rotate(phi);
    c.translate(-xc, 0);
    final strip = Rect.fromLTRB(xc - sw / 2 - 0.5, -v, xc + sw / 2 + 0.5, v);
    c.clipRect(strip, doAntiAlias: false);
    if (img != null) {
      final kx = img.width / rb.width;
      c.drawImageRect(
        img,
        Rect.fromLTRB((strip.left - rb.left) * kx, 0, (strip.right - rb.left) * kx, img.height.toDouble()),
        strip,
        stripPaint,
      );
    } else {
      draw!(c);
    }
    c.restore();
  }
}

/// Everything that is laid out ONCE per drawing (the Curve draws it many times).
({void Function(Canvas, TextPart) draw, double height}) _textPlan(EditorElement e, String? assetsDir) {
  var tp = buildText(e);
  final off = Offset(-e.w / 2, -tp.height / 2);
  final textRect = Rect.fromLTWH(off.dx, off.dy, e.w, tp.height);
  final bgGrad = e.gradients['bg'];
  final hasBg = e.bgColor != 0 || bgGrad != null;
  final bgRect = textBgRect(e, textRect);
  final bgPaint = hasBg ? fillPaint(e.bgColor, bgGrad, bgRect) : null;
  // A style of the whole-text box (Brush Stroke, Watercolor ...); 'solid' = plain box.
  final boxStyle = e.ext['bgStyle'];
  final BgDraw? boxStyled =
      (bgPaint != null && boxStyle is String && boxStyle != kBgSolid && isTextBgStyle(boxStyle))
          ? buildTextBgStyle(boxStyle, bgRect, bgPaint)
          : null;
  // Backgrounds of picked letters / words: one shape per line, behind those letters only.
  final runDraws = <BgDraw>[];
  for (final run in TextBgRuns.read(e)) {
    final boxes = tp.getBoxesForSelection(TextSelection(baseOffset: run.start, extentOffset: run.end));
    final lines = <Rect>[];
    for (final b in boxes) {
      final rc = b.toRect().shift(off);
      if (rc.width <= 0 || rc.height <= 0) continue;
      var merged = false;
      for (var i = 0; i < lines.length; i++) {
        final o = lines[i];
        final overlap = math.min(o.bottom, rc.bottom) - math.max(o.top, rc.top);
        if (overlap > 0.5 * math.min(o.height, rc.height)) {
          lines[i] = o.expandToInclude(rc);
          merged = true;
          break;
        }
      }
      if (!merged) lines.add(rc);
    }
    final paint = Paint()
      ..isAntiAlias = true
      ..color = Color(run.color);
    final padX = e.fontSize * 0.12;
    for (final ln in lines) {
      final rr = Rect.fromLTRB(ln.left - padX, ln.top, ln.right + padX, ln.bottom);
      runDraws.add(buildTextBgStyle(run.style, rr, paint, seed: run.start));
    }
  }

  final runShader = TextRunStyles.hasAny(e) ? (Map<String, dynamic> t) => _runTextureShader(t, textRect, assetsDir) : null;
  final tg = e.gradients['text'];
  final Shader? gradShader = (tg != null && tg.stops.length >= 2) ? gradientShader(tg, textRect) : null;

  TextPainter? outline;
  if (e.strokeW > 0) {
    final sg = e.gradients['stroke'];
    final sShader = (sg != null && sg.stops.length >= 2) ? gradientShader(sg, textRect) : null;
    outline = buildText(e, stroke: true, shader: sShader);
  }

  // Texture (a picture inside the letters) replaces the colour / gradient of the
  // letters. Letters with their own colour from a long-press selection keep it.
  final texture = textureShader(e, textRect, assetsDir);
  TextPainter? textured;
  var texAlpha = 1.0;
  if (texture != null) {
    texAlpha = TextureSpec.of(e)?.alpha ?? 1.0;
    textured = buildText(e, shader: texture, plainShader: gradShader, runShader: runShader);
  } else if (gradShader != null || runShader != null) {
    tp = buildText(e, shader: gradShader, plainShader: gradShader, runShader: runShader);
  }

  void draw(Canvas c, TextPart part) {
    if (part == TextPart.mask) {
      if (hasBg) {
        c.drawRRect(
          RRect.fromRectAndRadius(bgRect, Radius.circular(e.radius)),
          Paint()..color = AppColors.white,
        );
      }
      return;
    }
    if (part == TextPart.all || part == TextPart.backing) {
      if (bgPaint != null) {
        if (boxStyled != null) {
          boxStyled(c);
        } else {
          c.drawRRect(RRect.fromRectAndRadius(bgRect, Radius.circular(e.radius)), bgPaint);
        }
      }
      for (final d in runDraws) {
        d(c);
      }
    }
    if (part == TextPart.backing) return;
    outline?.paint(c, off);
    if (textured != null) {
      final layer = texAlpha < 1;
      if (layer) {
        c.saveLayer(
          textRect.inflate(e.shadowBlur * 3 + 8),
          Paint()..color = Color.fromRGBO(255, 255, 255, texAlpha),
        );
      }
      textured.paint(c, off);
      if (layer) c.restore();
      return;
    }
    tp.paint(c, off);
  }

  return (draw: draw, height: textRect.height);
}
