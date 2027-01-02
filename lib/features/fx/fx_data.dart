import 'dart:convert';
import 'dart:math' as math;
import 'dart:typed_data';
import 'dart:ui' show Offset, Rect;
import '../../core/models/editor_element_model.dart';
import 'fx_math.dart';

/// Where the effects of a layer live: `EditorElement.ext['fx']` =
/// `{ shadow: {...}, inner: {...}, emboss: {...}, persp: {...}, rot3d: {...},
/// t3d: {...}, s3d: {...} }`. Every effect keeps its own values even while it
/// is switched off (`on: false`), so toggling never loses the settings.
///
/// The map is always REPLACED, never edited in place, so Undo snapshots stay
/// independent. Layers without effects have no `fx` key at all.
class FxStore {
  FxStore._();

  static const String key = 'fx';

  static Map<String, dynamic> _all(EditorElement e) {
    final v = e.ext[key];
    return v is Map ? Map<String, dynamic>.from(v) : <String, dynamic>{};
  }

  static Map<String, dynamic>? section(EditorElement e, String k) {
    final v = _all(e)[k];
    return v is Map ? Map<String, dynamic>.from(v) : null;
  }

  static void put(EditorElement e, String k, Map<String, dynamic> m) {
    final all = _all(e);
    all[k] = m;
    e.ext[key] = all;
  }

  static void remove(EditorElement e, String k) {
    final all = _all(e);
    all.remove(k);
    if (all.isEmpty) {
      e.ext.remove(key);
    } else {
      e.ext[key] = all;
    }
  }

  /// Independent copy of everything stored (for Cancel / restore).
  static Map<String, dynamic>? snapshot(EditorElement e) {
    final v = e.ext[key];
    if (v is! Map) return null;
    return Map<String, dynamic>.from(jsonDecode(jsonEncode(v)) as Map);
  }

  static void restore(EditorElement e, Map<String, dynamic>? snap) {
    if (snap == null || snap.isEmpty) {
      e.ext.remove(key);
    } else {
      e.ext[key] = Map<String, dynamic>.from(jsonDecode(jsonEncode(snap)) as Map);
    }
  }
}

double _d(Map<String, dynamic>? m, String k, double def) => (m?[k] as num?)?.toDouble() ?? def;
int _i(Map<String, dynamic>? m, String k, int def) => (m?[k] as num?)?.toInt() ?? def;
bool _b(Map<String, dynamic>? m, String k, bool def) => (m?[k] as bool?) ?? def;

/// ARGB colour -> its alpha (0..1).
double colorAlpha(int argb) => ((argb >> 24) & 0xFF) / 255;

/// One effect of a layer.
abstract class FxEffect {
  FxEffect({this.on = false});

  /// Switched on = it is drawn.
  bool on;

  /// Key inside `ext['fx']`.
  String get key;

  Map<String, dynamic> toMap();

  /// Saves this effect into [e].
  void write(EditorElement e) => FxStore.put(e, key, toMap());

  /// Removes this effect from [e] (back to its defaults).
  void clear(EditorElement e) => FxStore.remove(e, key);
}

/// Shadow (drop shadow). Angle / distance are the LIGHT angle like in
/// Photoshop (the shadow falls on the opposite side).
class ShadowFx extends FxEffect {
  ShadowFx({
    super.on,
    this.color = 0xFF000000,
    this.opacity = 0.6,
    this.blur = 12,
    this.angle = 135,
    this.dist = 8,
    this.spread = 0,
  });

  int color;
  double opacity, blur, angle, dist, spread;

  /// true while the values come from the old single-slider shadow
  /// (`EditorElement.shadowBlur`). The first edit moves them here.
  bool legacy = false;

  @override
  String get key => 'shadow';

  factory ShadowFx.of(EditorElement e) {
    final m = FxStore.section(e, 'shadow');
    if (m == null && e.shadowBlur > 0) {
      // Old projects: blur only, falling straight down.
      return ShadowFx(
        on: true,
        color: 0xFF000000 | (e.shadowColor & 0xFFFFFF),
        opacity: colorAlpha(e.shadowColor),
        blur: e.shadowBlur,
        angle: 90,
        dist: e.type == ElementType.shape ? e.shadowBlur / 2 : e.shadowBlur / 3,
      )..legacy = true;
    }
    return ShadowFx(
      on: _b(m, 'on', false),
      color: _i(m, 'color', 0xFF000000),
      opacity: _d(m, 'op', 0.6),
      blur: _d(m, 'blur', 12),
      angle: _d(m, 'ang', 135),
      dist: _d(m, 'dist', 8),
      spread: _d(m, 'spread', 0),
    );
  }

  @override
  Map<String, dynamic> toMap() => {
        'on': on,
        'color': color,
        'op': opacity,
        'blur': blur,
        'ang': angle,
        'dist': dist,
        'spread': spread,
      };

  @override
  void write(EditorElement e) {
    e.shadowBlur = 0; // the old slider is replaced by this effect
    legacy = false;
    super.write(e);
  }

  @override
  void clear(EditorElement e) {
    e.shadowBlur = 0;
    super.clear(e);
  }
}

/// Inner Shadow: a shadow cast inside the layer's own shape.
class InnerShadowFx extends FxEffect {
  InnerShadowFx({
    super.on,
    this.color = 0xFF000000,
    this.opacity = 0.6,
    this.blur = 10,
    this.angle = 135,
    this.dist = 5,
    this.choke = 0,
  });

  int color;
  double opacity, blur, angle, dist, choke;

  @override
  String get key => 'inner';

  factory InnerShadowFx.of(EditorElement e) {
    final m = FxStore.section(e, 'inner');
    return InnerShadowFx(
      on: _b(m, 'on', false),
      color: _i(m, 'color', 0xFF000000),
      opacity: _d(m, 'op', 0.6),
      blur: _d(m, 'blur', 10),
      angle: _d(m, 'ang', 135),
      dist: _d(m, 'dist', 5),
      choke: _d(m, 'choke', 0),
    );
  }

  @override
  Map<String, dynamic> toMap() => {
        'on': on,
        'color': color,
        'op': opacity,
        'blur': blur,
        'ang': angle,
        'dist': dist,
        'choke': choke,
      };
}

/// Emboss / Deboss: a lit edge on the light side and a dark edge opposite.
class EmbossFx extends FxEffect {
  EmbossFx({
    super.on,
    this.deboss = false,
    this.depth = 3,
    this.soften = 2,
    this.angle = 135,
    this.hiColor = 0xFFFFFFFF,
    this.hiOpacity = 0.75,
    this.shColor = 0xFF000000,
    this.shOpacity = 0.6,
  });

  bool deboss;
  double depth, soften, angle, hiOpacity, shOpacity;
  int hiColor, shColor;

  @override
  String get key => 'emboss';

  factory EmbossFx.of(EditorElement e) {
    final m = FxStore.section(e, 'emboss');
    return EmbossFx(
      on: _b(m, 'on', false),
      deboss: _b(m, 'deboss', false),
      depth: _d(m, 'depth', 3),
      soften: _d(m, 'soft', 2),
      angle: _d(m, 'ang', 135),
      hiColor: _i(m, 'hi', 0xFFFFFFFF),
      hiOpacity: _d(m, 'hiOp', 0.75),
      shColor: _i(m, 'sh', 0xFF000000),
      shOpacity: _d(m, 'shOp', 0.6),
    );
  }

  @override
  Map<String, dynamic> toMap() => {
        'on': on,
        'deboss': deboss,
        'depth': depth,
        'soft': soften,
        'ang': angle,
        'hi': hiColor,
        'hiOp': hiOpacity,
        'sh': shColor,
        'shOp': shOpacity,
      };
}

/// Perspective: free 4-corner pin (dragged on the canvas) plus keystone /
/// skew / zoom sliders. When [pts] is set it wins over the sliders.
class PerspectiveFx extends FxEffect {
  PerspectiveFx(
      {super.on, this.h = 0, this.v = 0, this.skewX = 0, this.skewY = 0, this.zoom = 100, this.pts});

  double h, v, skewX, skewY, zoom;

  /// Free corners TL, TR, BR, BL as 8 numbers: each corner's offset from the
  /// box centre in units of the box half-width / half-height (so the plain
  /// box is [-1,-1, 1,-1, 1,1, -1,1]). Null = use the sliders.
  List<double>? pts;

  @override
  String get key => 'persp';

  factory PerspectiveFx.of(EditorElement e) {
    final m = FxStore.section(e, 'persp');
    final raw = m?['pts'];
    return PerspectiveFx(
      on: _b(m, 'on', false),
      h: _d(m, 'h', 0),
      v: _d(m, 'v', 0),
      skewX: _d(m, 'skx', 0),
      skewY: _d(m, 'sky', 0),
      zoom: _d(m, 'zoom', 100),
      pts: raw is List && raw.length == 8
          ? [for (final v in raw) (v as num).toDouble()]
          : null,
    );
  }

  /// Where the 4 corners (TL, TR, BR, BL) of [box] land, in local coords.
  List<Offset> cornersFor(Rect box) {
    final p = pts;
    if (p == null) {
      return perspectiveCorners(box, h: h, v: v, skewX: skewX, skewY: skewY, zoom: zoom);
    }
    final hw = box.width / 2, hh = box.height / 2, c = box.center;
    return [
      for (var i = 0; i < 4; i++) Offset(c.dx + p[i * 2] * hw, c.dy + p[i * 2 + 1] * hh),
    ];
  }

  /// Moves corner [i] to the local point [local] (free corner pin).
  void setCorner(Rect box, int i, Offset local) {
    final cur = cornersFor(box);
    final hw = box.width / 2, hh = box.height / 2, c = box.center;
    if (hw <= 0 || hh <= 0) return;
    pts = [
      for (var j = 0; j < 4; j++) ...[
        ((j == i ? local.dx : cur[j].dx) - c.dx) / hw,
        ((j == i ? local.dy : cur[j].dy) - c.dy) / hh,
      ],
    ];
  }

  @override
  Map<String, dynamic> toMap() => {
        'on': on,
        'h': h,
        'v': v,
        'skx': skewX,
        'sky': skewY,
        'zoom': zoom,
        if (pts != null) 'pts': pts,
      };
}

/// 3D Rotate around X / Y / Z with a perspective camera.
class Rotate3dFx extends FxEffect {
  Rotate3dFx({super.on, this.rx = 0, this.ry = 0, this.rz = 0, this.depth = 50});

  double rx, ry, rz, depth;

  @override
  String get key => 'rot3d';

  factory Rotate3dFx.of(EditorElement e) {
    final m = FxStore.section(e, 'rot3d');
    return Rotate3dFx(
      on: _b(m, 'on', false),
      rx: _d(m, 'rx', 0),
      ry: _d(m, 'ry', 0),
      rz: _d(m, 'rz', 0),
      depth: _d(m, 'depth', 50),
    );
  }

  @override
  Map<String, dynamic> toMap() => {'on': on, 'rx': rx, 'ry': ry, 'rz': rz, 'depth': depth};
}

/// 3D Text: the layer extruded backwards in a direction.
class Text3dFx extends FxEffect {
  Text3dFx({
    super.on,
    this.depth = 20,
    this.angle = 315,
    this.color = 0xFF555555,
    this.shade = 0.3,
    this.sideOpacity = 1,
  });

  double depth, angle, shade, sideOpacity;
  int color;

  @override
  String get key => 't3d';

  factory Text3dFx.of(EditorElement e) {
    final m = FxStore.section(e, 't3d');
    return Text3dFx(
      on: _b(m, 'on', false),
      depth: _d(m, 'depth', 20),
      angle: _d(m, 'ang', 315),
      color: _i(m, 'color', 0xFF555555),
      shade: _d(m, 'shade', 0.3),
      sideOpacity: _d(m, 'sideOp', 1),
    );
  }

  @override
  Map<String, dynamic> toMap() =>
      {'on': on, 'depth': depth, 'ang': angle, 'color': color, 'shade': shade, 'sideOp': sideOpacity};
}

/// 3D Shadow: a long shadow (style 0) or a floor shadow (style 1).
class Shadow3dFx extends FxEffect {
  Shadow3dFx({
    super.on,
    this.style = 0,
    this.angle = 315,
    this.length = 80,
    this.lean = 0,
    this.height = 50,
    this.gap = 0,
    this.blur = 4,
    this.opacity = 0.5,
    this.fade = 0.7,
    this.color = 0xFF000000,
  });

  /// 0 = Long shadow, 1 = Floor shadow.
  int style;
  double angle, length, lean, height, gap, blur, opacity, fade;
  int color;

  @override
  String get key => 's3d';

  factory Shadow3dFx.of(EditorElement e) {
    final m = FxStore.section(e, 's3d');
    return Shadow3dFx(
      on: _b(m, 'on', false),
      style: _i(m, 'style', 0).clamp(0, 1).toInt(),
      angle: _d(m, 'ang', 315),
      length: _d(m, 'len', 80),
      lean: _d(m, 'lean', 0),
      height: _d(m, 'hgt', 50),
      gap: _d(m, 'gap', 0),
      blur: _d(m, 'blur', 4),
      opacity: _d(m, 'op', 0.5),
      fade: _d(m, 'fade', 0.7),
      color: _i(m, 'color', 0xFF000000),
    );
  }

  @override
  Map<String, dynamic> toMap() => {
        'on': on,
        'style': style,
        'ang': angle,
        'len': length,
        'lean': lean,
        'hgt': height,
        'gap': gap,
        'blur': blur,
        'op': opacity,
        'fade': fade,
        'color': color,
      };
}

/// Every effect of one layer that is currently switched on.
class FxSet {
  FxSet({this.shadow, this.inner, this.emboss, this.persp, this.rot3d, this.t3d, this.s3d});

  final ShadowFx? shadow;
  final InnerShadowFx? inner;
  final EmbossFx? emboss;
  final PerspectiveFx? persp;
  final Rotate3dFx? rot3d;
  final Text3dFx? t3d;
  final Shadow3dFx? s3d;

  factory FxSet.of(EditorElement e) {
    final raw = e.ext[FxStore.key];
    final sh = ShadowFx.of(e);
    // Fast exit: no fx data and no old-style shadow.
    if (raw is! Map && !sh.on) return FxSet();
    final inner = InnerShadowFx.of(e);
    final emb = EmbossFx.of(e);
    final per = PerspectiveFx.of(e);
    final rot = Rotate3dFx.of(e);
    final t3 = Text3dFx.of(e);
    final s3 = Shadow3dFx.of(e);
    return FxSet(
      // The old-style shadow is still drawn by the renderer itself.
      shadow: (sh.on && !sh.legacy) ? sh : null,
      inner: inner.on ? inner : null,
      emboss: emb.on ? emb : null,
      persp: per.on ? per : null,
      rot3d: rot.on ? rot : null,
      t3d: (t3.on && t3.depth > 0) ? t3 : null,
      s3d: s3.on ? s3 : null,
    );
  }

  bool get any =>
      shadow != null || inner != null || emboss != null || persp != null || rot3d != null || t3d != null || s3d != null;

  /// Combined 3D Rotate + Perspective matrix about the centre of [box], or null.
  Float64List? matrix(Rect box) {
    List<double>? m;
    final r = rot3d;
    if (r != null) {
      m = aboutPoint(
        rotate3dMatrix(
          rxDeg: r.rx,
          ryDeg: r.ry,
          rzDeg: r.rz,
          depth: r.depth,
          maxDim: math.max(box.width, box.height),
        ),
        box.center.dx,
        box.center.dy,
      );
    }
    final p = persp;
    if (p != null) {
      final src = [box.topLeft, box.topRight, box.bottomRight, box.bottomLeft];
      final pm = homography(src, p.cornersFor(box)) ?? identity4();
      m = m == null ? pm : mmul(pm, m);
    }
    return m == null ? null : Float64List.fromList(m);
  }

  /// How far the effects draw outside [box] (used for layer bounds).
  double margin(Rect box) {
    final big = math.max(box.width, box.height);
    var m = 0.0;
    if (shadow != null) m += shadow!.dist + shadow!.blur * 3 + shadow!.spread + 8;
    if (inner != null || emboss != null) m += 8;
    if (t3d != null) m += t3d!.depth + 8;
    final s = s3d;
    if (s != null) m += (s.style == 0 ? s.length : big * 2 + s.gap.abs()) + s.blur * 3 + 8;
    if (rot3d != null || persp != null) m += big * 4; // free corners can go far out
    return m;
  }
}
