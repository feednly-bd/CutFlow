import 'dart:math' as math;
import 'dart:typed_data';
import 'dart:ui' as ui;
import '../../core/models/editor_element_model.dart';
import '../../core/services/image_service.dart';

/// A picture used as the TEXTURE of a layer (Text, Import / PIP picture, Shape).
///
/// Stored in `EditorElement.ext['texture']`, so it is saved with the layer and
/// kept by Undo / Redo, Duplicate and Export. Its file is kept loaded through
/// `TextureExtension`. Nothing else about the layer changes.
///
/// * spread = true  : the cropped picture covers the whole box of the layer
///                    once, centred (the "Spread" toggle is ON).
/// * spread = false : the cropped picture is repeated as tiles from the top-left.
/// * scale          : 10..300 %. Zoom when spread, tile size when tiled.
/// * opacity        : 0..100 %. How strongly the texture replaces the colour.
class TextureSpec {
  TextureSpec({
    required this.file,
    this.cropL = 0,
    this.cropT = 0,
    this.cropR = 0,
    this.cropB = 0,
    this.flipH = false,
    this.flipV = false,
    this.turns = 0,
    this.spread = true,
    this.scale = 100,
    this.opacity = 100,
  });

  /// Key inside `EditorElement.ext`.
  static const String key = 'texture';

  /// File name inside the project's assets folder.
  String file;

  /// Fractions of the picture cut off each side (same meaning as picture layers).
  double cropL, cropT, cropR, cropB;
  bool flipH, flipV;

  /// Clockwise quarter turns (0..3).
  int turns;
  bool spread;
  double scale;
  double opacity;

  /// Opacity as 0..1.
  double get alpha => opacity.clamp(0, 100).toDouble() / 100;

  /// The texture of [e], or null when it has none.
  static TextureSpec? of(EditorElement e) {
    final raw = e.ext[key];
    if (raw is! Map) return null;
    final j = Map<String, dynamic>.from(raw);
    final file = j['file'];
    if (file is! String || file.isEmpty) return null;
    double d(String k, double def) => (j[k] as num?)?.toDouble() ?? def;
    return TextureSpec(
      file: file,
      cropL: d('cropL', 0),
      cropT: d('cropT', 0),
      cropR: d('cropR', 0),
      cropB: d('cropB', 0),
      flipH: j['flipH'] as bool? ?? false,
      flipV: j['flipV'] as bool? ?? false,
      turns: (j['turns'] as num?)?.toInt() ?? 0,
      spread: j['spread'] as bool? ?? true,
      scale: d('scale', 100),
      opacity: d('opacity', 100),
    );
  }

  /// Writes this texture into [e]. The caller records the Undo step.
  void commit(EditorElement e) => e.ext[key] = toJson();

  /// Removes the texture from [e]. The caller records the Undo step.
  static void clear(EditorElement e) => e.ext.remove(key);

  Map<String, dynamic> toJson() => {
        'file': file,
        'cropL': cropL,
        'cropT': cropT,
        'cropR': cropR,
        'cropB': cropB,
        'flipH': flipH,
        'flipV': flipV,
        'turns': turns,
        'spread': spread,
        'scale': scale,
        'opacity': opacity,
      };

  /// Matrix (column-major 4x4) that maps picture pixels to the local
  /// coordinates of [dst] (the layer's box, centred on the origin).
  Float64List matrixFor(ui.Image img, ui.Rect dst) {
    final iw = img.width.toDouble(), ih = img.height.toDouble();
    // 1. picture pixels -> the cut-out part
    var m = _Affine(1, 0, 0, 1, -iw * cropL, -ih * cropT);
    var w = iw * (1 - cropL - cropR);
    var h = ih * (1 - cropT - cropB);
    // 2. flips
    if (flipH) m = m.then(_Affine(-1, 0, 0, 1, w, 0));
    if (flipV) m = m.then(_Affine(1, 0, 0, -1, 0, h));
    // 3. quarter turns (clockwise)
    switch (turns % 4) {
      case 1:
        {
          m = m.then(_Affine(0, 1, -1, 0, h, 0));
          final t = w;
          w = h;
          h = t;
        }
        break;
      case 2:
        m = m.then(_Affine(-1, 0, 0, -1, w, h));
        break;
      case 3:
        {
          m = m.then(_Affine(0, -1, 1, 0, 0, w));
          final t = w;
          w = h;
          h = t;
        }
        break;
    }
    final zoom = scale.clamp(1, 1000).toDouble() / 100;
    w = math.max(w, 1);
    h = math.max(h, 1);
    if (spread) {
      // cover the box once, then zoom, centred
      final s = math.max(dst.width / w, dst.height / h) * zoom;
      final ox = dst.center.dx - w * s / 2;
      final oy = dst.center.dy - h * s / 2;
      m = m.then(_Affine(s, 0, 0, s, ox, oy));
    } else {
      // repeated tiles, first tile at the box's top-left corner
      final tile = math.max(1.0, math.min(dst.width, dst.height) * 0.5 * zoom);
      final s = tile / w;
      m = m.then(_Affine(s, 0, 0, s, dst.left, dst.top));
    }
    return m.toMatrix4();
  }
}

/// Shader that paints the texture of [e] over [bounds] (in the layer's local
/// coordinates). Null when [e] has no texture or its picture is not loaded.
ui.Shader? textureShader(EditorElement e, ui.Rect bounds, String? dir) {
  if (dir == null) return null;
  final t = TextureSpec.of(e);
  if (t == null) return null;
  final img = ImageStore.get('$dir/${t.file}');
  if (img == null || img.width <= 0 || img.height <= 0) return null;
  return ui.ImageShader(img, ui.TileMode.repeated, ui.TileMode.repeated, t.matrixFor(img, bounds));
}

/// 2D affine transform: x' = a*x + c*y + e, y' = b*x + d*y + f.
class _Affine {
  const _Affine(this.a, this.b, this.c, this.d, this.e, this.f);

  final double a, b, c, d, e, f;

  /// This transform first, then [o].
  _Affine then(_Affine o) => _Affine(
        o.a * a + o.c * b,
        o.b * a + o.d * b,
        o.a * c + o.c * d,
        o.b * c + o.d * d,
        o.a * e + o.c * f + o.e,
        o.b * e + o.d * f + o.f,
      );

  Float64List toMatrix4() => Float64List.fromList([a, b, 0, 0, c, d, 0, 0, 0, 0, 1, 0, e, f, 0, 1]);
}
