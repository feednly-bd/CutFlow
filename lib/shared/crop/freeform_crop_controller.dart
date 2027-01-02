import 'dart:math' as math;
import 'dart:ui';
import 'package:flutter/foundation.dart';
import 'freeform_crop_geometry.dart';

/// State + maths of the freeform crop editor (no widgets here, so it can be
/// unit-tested).
///
/// The crop box lives in the DISPLAY frame (the picture as the user sees it
/// while editing: flips, then quarter turns) and is stored normalised 0..1.
/// [result] converts it back to the SOURCE frame ([CropResult]); the caller
/// decides where to store it (an image layer, a photo background, ...).
class FreeformCropController extends ChangeNotifier {
  FreeformCropController({
    required this.srcW,
    required this.srcH,
    bool flipH = false,
    bool flipV = false,
    Rect? sourceCrop,
  })  : flipH = flipH,
        flipV = flipV {
    final s = sourceCrop;
    final src = (s != null && s.width > 0 && s.height > 0) ? s : const Rect.fromLTRB(0, 0, 1, 1);
    crop = sourceToDisplay(src, flipH, flipV, 0);
  }

  /// Source picture size in pixels (original resolution).
  final int srcW;
  final int srcH;

  /// Flips of the layer as edited here (local frame, same meaning as
  /// `EditorElement.flipH / flipV`).
  bool flipH;
  bool flipV;

  /// Extra clockwise quarter turns made in this session (0..3).
  int turns = 0;

  /// Crop box, normalised, display frame.
  late Rect crop;

  /// Locked width / height of the box (display pixels), null = freeform.
  double? lockRatio;

  /// Corner radius of the cropped picture as a percentage (0 = sharp corners,
  /// 100 = the largest rounding the box allows). Only shown / returned when
  /// [radiusSupported] (the caller passed a starting value).
  bool radiusSupported = false;
  double radiusPct = 0;

  void setRadiusPct(double v) {
    radiusPct = v.clamp(0.0, 100.0).toDouble();
    notifyListeners();
  }

  /// Selected preset: 'free', 'original', a ratio label (e.g. '16:9') or null
  /// for a custom locked ratio.
  String? preset = 'free';

  // ───────────── view (zoom / pan) ─────────────

  static const double kMaxZoom = 6;
  static const double pad = 28;

  Size viewport = Size.zero;
  double zoom = 1;
  Offset pan = Offset.zero;

  // ───────────── sizes ─────────────

  /// Picture size as displayed (swapped after a quarter turn).
  Size get displaySize =>
      turns.isOdd ? Size(srcH.toDouble(), srcW.toDouble()) : Size(srcW.toDouble(), srcH.toDouble());

  Rect get cropPx {
    final s = displaySize;
    return Rect.fromLTRB(crop.left * s.width, crop.top * s.height, crop.right * s.width, crop.bottom * s.height);
  }

  /// Pixel size the cropped picture will have (source resolution).
  Size get outputSize => cropPx.size;

  bool get isLocked => lockRatio != null;

  // ───────────── layout ─────────────

  double get fitScale {
    final s = displaySize;
    final aw = math.max(1.0, viewport.width - 2 * pad);
    final ah = math.max(1.0, viewport.height - 2 * pad);
    return math.min(aw / s.width, ah / s.height);
  }

  double get scale => fitScale * zoom;

  Rect get imageRect {
    final s = displaySize;
    return Rect.fromCenter(
      center: Offset(viewport.width / 2, viewport.height / 2) + pan,
      width: s.width * scale,
      height: s.height * scale,
    );
  }

  Offset toScreen(Offset imgPx) => imageRect.topLeft + imgPx * scale;
  Offset toImage(Offset screen) => (screen - imageRect.topLeft) / scale;

  Rect get cropScreen {
    final r = cropPx;
    return Rect.fromPoints(toScreen(r.topLeft), toScreen(r.bottomRight));
  }

  /// Called by the view on every layout; does not notify.
  void setViewport(Size s) {
    if (s == viewport) return;
    viewport = s;
    _clampPan();
  }

  void _clampPan() {
    final s = displaySize;
    final aw = math.max(1.0, viewport.width - 2 * pad);
    final ah = math.max(1.0, viewport.height - 2 * pad);
    final mx = math.max(0.0, (s.width * scale - aw) / 2);
    final my = math.max(0.0, (s.height * scale - ah) / 2);
    pan = Offset(pan.dx.clamp(-mx, mx).toDouble(), pan.dy.clamp(-my, my).toDouble());
  }

  void panBy(Offset d) {
    if (zoom <= 1.0001) return;
    pan += d;
    _clampPan();
    notifyListeners();
  }

  /// Zooms by [factor], keeping the picture point under [focal] (screen
  /// position; default = centre of the crop box) fixed.
  void zoomBy(double factor, {Offset? focal}) {
    final nz = (zoom * factor).clamp(1.0, kMaxZoom).toDouble();
    if (nz == zoom) return;
    final fp = focal ?? cropScreen.center;
    final imgPt = toImage(fp);
    zoom = nz;
    final s = displaySize;
    final size = Size(s.width * scale, s.height * scale);
    final center = fp - imgPt * scale + Offset(size.width / 2, size.height / 2);
    pan = center - Offset(viewport.width / 2, viewport.height / 2);
    _clampPan();
    notifyListeners();
  }

  void zoomIn() => zoomBy(1.25);
  void zoomOut() => zoomBy(1 / 1.25);

  void _resetView() {
    zoom = 1;
    pan = Offset.zero;
  }

  // ───────────── box editing ─────────────

  Rect _toNorm(Rect px) {
    final s = displaySize;
    return Rect.fromLTRB(px.left / s.width, px.top / s.height, px.right / s.width, px.bottom / s.height);
  }

  /// Drag [h]; [start] is the normalised box when the drag began and [delta]
  /// the finger movement in picture pixels.
  void resizeFrom(Rect start, CropHandle h, Offset delta) {
    final s = displaySize;
    final startPx = Rect.fromLTRB(start.left * s.width, start.top * s.height, start.right * s.width, start.bottom * s.height);
    crop = _toNorm(resizeCrop(startPx, h, delta, s, ratio: lockRatio));
    notifyListeners();
  }

  /// Move the whole box (size unchanged, stays inside the picture).
  void moveFrom(Rect start, Offset delta) {
    final s = displaySize;
    final startPx = Rect.fromLTRB(start.left * s.width, start.top * s.height, start.right * s.width, start.bottom * s.height);
    crop = _toNorm(moveCrop(startPx, delta, s));
    notifyListeners();
  }

  // ───────────── aspect ratio ─────────────

  /// Freeform: no ratio.
  void setFree() {
    lockRatio = null;
    preset = 'free';
    notifyListeners();
  }

  /// Locks the box to [ratio] (width / height) and fits it to the picture.
  void setRatio(double ratio, String id) {
    lockRatio = ratio;
    preset = id;
    final px = cropPx;
    crop = _toNorm(fitRatio(displaySize, ratio, center: px.center));
    notifyListeners();
  }

  /// The picture's own ratio, box = whole picture.
  void setOriginal() {
    final s = displaySize;
    lockRatio = s.width / s.height;
    preset = 'original';
    crop = const Rect.fromLTRB(0, 0, 1, 1);
    notifyListeners();
  }

  /// Lock / unlock the CURRENT box ratio.
  void toggleLock() {
    if (lockRatio == null) {
      final r = cropPx;
      lockRatio = r.width / r.height;
      preset = null;
    } else {
      lockRatio = null;
      preset = 'free';
    }
    notifyListeners();
  }

  // ───────────── rotate / flip / reset ─────────────

  void rotate({required bool clockwise}) {
    crop = clockwise ? turnRectCw(crop) : turnRectCcw(crop);
    turns = (turns + (clockwise ? 1 : 3)) % 4;
    if (lockRatio != null) {
      lockRatio = 1 / lockRatio!;
      if (preset != 'original') preset = null;
    }
    _resetView();
    notifyListeners();
  }

  /// Mirrors the picture left <-> right AS SEEN (the box follows the content).
  void flipHorizontal() {
    crop = flipRectH(crop);
    if (turns.isEven) {
      flipH = !flipH;
    } else {
      flipV = !flipV;
    }
    notifyListeners();
  }

  /// Mirrors the picture top <-> bottom AS SEEN.
  void flipVertical() {
    crop = flipRectV(crop);
    if (turns.isEven) {
      flipV = !flipV;
    } else {
      flipH = !flipH;
    }
    notifyListeners();
  }

  /// Box = whole picture, ratio unlocked, view reset (rotation / flips stay).
  void reset() {
    crop = const Rect.fromLTRB(0, 0, 1, 1);
    lockRatio = null;
    preset = 'free';
    _resetView();
    notifyListeners();
  }

  // ───────────── result ─────────────

  /// The finished crop in the SOURCE frame: fractions of the untouched
  /// picture, the flips as edited and the extra clockwise quarter turns.
  CropResult get result {
    final src = displayToSource(crop, flipH, flipV, turns);
    double f(double v) => v.clamp(0.0, 1.0).toDouble();
    return CropResult(
      left: f(src.left),
      top: f(src.top),
      right: f(1 - src.right),
      bottom: f(1 - src.bottom),
      flipH: flipH,
      flipV: flipV,
      turns: turns,
      radiusPct: radiusSupported ? radiusPct : null,
    );
  }
}

/// What the global crop editor hands back. `left/top/right/bottom` are the
/// fractions CUT OFF each side of the source picture (same meaning as
/// `EditorElement.cropL/T/R/B`); [turns] are extra clockwise quarter turns.
class CropResult {
  const CropResult({
    required this.left,
    required this.top,
    required this.right,
    required this.bottom,
    required this.flipH,
    required this.flipV,
    required this.turns,
    this.radiusPct,
  });

  final double left, top, right, bottom;
  final bool flipH, flipV;
  final int turns;

  /// Corner radius (0..100 %) when the caller asked for it, else null.
  final double? radiusPct;
}
