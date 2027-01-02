import 'dart:async';
import 'dart:math' as math;
import 'dart:typed_data';
import 'dart:ui' as ui;
import '../models/noise_model.dart';

/// Side (px) of the square noise pictures. 240 divides evenly by the grain
/// cell sizes used below, so a tile always repeats without a seam.
const int kNoiseTile = 240;

/// A canvas whose longer side is this many units gets grain cells of exactly
/// 1 unit. Longer canvases get proportionally bigger grain, so the noise looks
/// the same in the small editor preview and in a large export.
const double kNoiseRefSide = 720;

/// Longer side of the canvas that is being painted right now (set by
/// `paintProject`). The grain size of every layer and of the background
/// follows it.
double noiseCanvasSide = 1080;

/// Grain size in canvas units for a canvas whose longer side is [side].
double noiseUnitFor(double side) => math.max(1.0, side / kNoiseRefSide);

/// How strong the coloured grain is at its own alpha (0..1). The Intensity
/// slider scales it by up to 2x, the fixed noise opacity on top of that.
const double kNoiseStrength = 0.30;

/// Pixels of the noise tile (PREMULTIPLIED RGBA, what `decodeImageFromPixels`
/// expects). Coloured grain: every pixel gets a random colour with a random
/// alpha, so it can be mixed over any layer. Pure Dart and deterministic: the
/// same picture every time, so preview and export agree.
Uint8List buildNoisePixels() {
  final n = kNoiseTile;
  final rnd = math.Random(7919 + 3 * 104729); // the seed the "Color" type always used
  final px = Uint8List(n * n * 4);
  for (var i = 0; i < n * n; i++) {
    final al = (0.3 + 0.7 * rnd.nextDouble()) * kNoiseStrength;
    px[i * 4] = (rnd.nextDouble() * al * 255).round();
    px[i * 4 + 1] = (rnd.nextDouble() * al * 255).round();
    px[i * 4 + 2] = (rnd.nextDouble() * al * 255).round();
    px[i * 4 + 3] = (al * 255).round();
  }
  return px;
}

/// The noise picture, made once at start-up (`main()` awaits [load]) and read
/// synchronously while painting.
class NoiseTiles {
  NoiseTiles._();
  static final NoiseTiles instance = NoiseTiles._();

  ui.Image? _tile;

  /// true when the noise picture is ready.
  bool get ready => _tile != null;

  /// The noise picture, or null before [load] has finished.
  ui.Image? get image => _tile;

  Future<void> load() async {
    if (_tile != null) return;
    final done = Completer<ui.Image>();
    ui.decodeImageFromPixels(buildNoisePixels(), kNoiseTile, kNoiseTile, ui.PixelFormat.rgba8888, done.complete);
    _tile = await done.future;
  }
}

/// Draws [paint] (a layer or the background) and puts the noise [n] over it.
///
/// The noise covers EVERYTHING [paint] drew inside [region] - the whole layer,
/// not a part of it - and only where [paint] drew something (transparent parts
/// of a layer stay transparent). The shader works in the current canvas units,
/// scaled by [unit] (grain size) divided by [localScale] (the layer's own
/// scale, so grain does not grow with the layer; 1 for the background).
///
/// Returns false (and draws nothing) when there is no noise to show, so the
/// caller draws the plain thing.
bool paintWithNoise(
  ui.Canvas canvas,
  ui.Rect region,
  NoiseSpec n, {
  required double unit,
  double localScale = 1,
  required void Function() paint,
}) {
  if (!n.active) return false;
  final tile = NoiseTiles.instance.image;
  if (tile == null) return false;

  final s = unit / (localScale <= 0.0001 ? 1 : localScale);
  final ox = (n.seed * 37 % kNoiseTile) * s;
  final oy = (n.seed * 91 % kNoiseTile) * s;
  final shader = ui.ImageShader(
    tile,
    ui.TileMode.repeated,
    ui.TileMode.repeated,
    Float64List.fromList([s, 0, 0, 0, 0, s, 0, 0, 0, 0, 1, 0, ox, oy, 0, 1]),
  );

  canvas.saveLayer(region, ui.Paint()); // the layer / background alone
  paint();
  // The noise is composited with srcATop: it only lands where there already
  // are pixels. Intensity = gain on the grain's alpha (before clamping),
  // the fixed opacity = how visible the whole noise layer is.
  final g = n.gain;
  canvas.saveLayer(
    region,
    ui.Paint()
      ..blendMode = ui.BlendMode.srcATop
      ..color = ui.Color.fromRGBO(255, 255, 255, n.alpha)
      ..colorFilter = ui.ColorFilter.matrix(<double>[
        1, 0, 0, 0, 0, //
        0, 1, 0, 0, 0, //
        0, 0, 1, 0, 0, //
        0, 0, 0, g, 0,
      ]),
  );
  canvas.drawRect(region, ui.Paint()..shader = shader..filterQuality = ui.FilterQuality.low);
  canvas.restore();
  canvas.restore();
  return true;
}
