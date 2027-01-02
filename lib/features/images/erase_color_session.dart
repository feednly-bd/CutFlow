import 'dart:async';
import 'dart:math' as math;
import 'dart:typed_data';
import 'dart:ui' as ui;
import 'dart:ui' show Offset;
import 'package:flutter/foundation.dart';
import '../../core/models/editor_element_model.dart';
import 'image_geometry.dart';

/// Colours whose pixels become transparent. Runs on straight-alpha RGBA bytes
/// and returns PREMULTIPLIED RGBA (what `decodeImageFromPixels` expects).
///
/// A pixel within [tol]% of the maximum RGB distance of any listed colour is
/// erased; the outer quarter of that range fades out for soft edges.
/// Top-level so it can run in an isolate via `compute`.
Uint8List eraseColorPixels(Map<String, Object> args) {
  final src = args['px'] as Uint8List;
  final colors = (args['colors'] as List).cast<int>();
  final tol = args['tol'] as double;
  final out = Uint8List(src.length);
  final n = colors.length;
  final cr = Int32List(n), cg = Int32List(n), cb = Int32List(n);
  for (var k = 0; k < n; k++) {
    cr[k] = (colors[k] >> 16) & 0xFF;
    cg[k] = (colors[k] >> 8) & 0xFF;
    cb[k] = colors[k] & 0xFF;
  }
  const maxDist = 441.6729559300637; // sqrt(3 * 255^2)
  final thr = tol.clamp(0.0, 100.0) / 100.0 * maxDist;
  final lo = thr * 0.75;
  final thr2 = thr * thr, lo2 = lo * lo;
  for (var i = 0; i < src.length; i += 4) {
    final a = src[i + 3];
    if (a == 0) continue; // already transparent (out stays 0)
    final r = src[i], g = src[i + 1], b = src[i + 2];
    var keep = 1.0;
    for (var k = 0; k < n; k++) {
      final dr = r - cr[k], dg = g - cg[k], db = b - cb[k];
      final d2 = (dr * dr + dg * dg + db * db).toDouble();
      double f;
      if (d2 <= lo2) {
        f = 0;
      } else if (d2 >= thr2) {
        f = 1;
      } else {
        f = (math.sqrt(d2) - lo) / (thr - lo);
      }
      if (f < keep) keep = f;
      if (keep == 0) break;
    }
    final na = (a * keep).round();
    out[i] = (r * na / 255).round();
    out[i + 1] = (g * na / 255).round();
    out[i + 2] = (b * na / 255).round();
    out[i + 3] = na;
  }
  return out;
}

/// Live state of the Selective Color Eraser for one image layer: the ONE
/// colour the user tapped, the tolerance and the preview. Nothing touches the
/// project until Remove.
class ColorEraseSession extends ChangeNotifier {
  ColorEraseSession(this.id);

  static final Map<String, ColorEraseSession> _m = {};
  static ColorEraseSession of(String id) => _m.putIfAbsent(id, () => ColorEraseSession(id));
  static ColorEraseSession? peek(String id) => _m[id];
  static Iterable<MapEntry<String, ColorEraseSession>> get all => _m.entries;

  static void discard(String id) {
    final s = _m.remove(id);
    s?.dispose();
  }

  /// Preview picture the renderer should show instead of the layer's file.
  static ui.Image? previewFor(String id) => _m[id]?.previewImage;

  final String id;

  /// Default colour-match tolerance (percent of the largest RGB distance).
  static const double kDefaultTolerance = 10;

  double tolerance = kDefaultTolerance;

  /// The colour that will be removed (ARGB), or null until the user taps the picture.
  int? color;
  Offset? pickCursor; // canvas coords while a finger is down

  /// Where the on-canvas Color Picker sits (canvas coords). It is shown from
  /// the moment the mode opens (layer centre) and stays where the finger left
  /// it. Showing it does NOT pick anything: [color] stays null (and so nothing
  /// is removed) until the finger actually touches the picture.
  Offset? marker;
  ui.Image? previewImage;
  bool computing = false;

  Uint8List? _px;
  int _w = 0, _h = 0;
  Object? _srcKey;
  int _gen = 0;
  Timer? _debounce;
  bool _closed = false;

  bool get ready => _px != null;
  bool get canRemove => color != null && ready;

  void _notify() {
    if (!_closed) notifyListeners();
  }

  /// Reads the layer's pixels once (needed to tell which colour was tapped).
  Future<void> loadSource(ui.Image img) async {
    if (_px != null && identical(_srcKey, img)) return;
    _srcKey = img;
    final bd = await img.toByteData(format: ui.ImageByteFormat.rawStraightRgba);
    if (_closed || bd == null) return;
    _px = Uint8List.view(bd.buffer, bd.offsetInBytes, bd.lengthInBytes);
    _w = img.width;
    _h = img.height;
    _notify();
    schedule();
  }

  /// Colour of the pixel at normalised position [n], or null if transparent / outside.
  int? colorAt(Offset n) {
    final px = _px;
    if (px == null || n.dx < 0 || n.dy < 0 || n.dx >= 1 || n.dy >= 1) return null;
    final x = (n.dx * _w).floor().clamp(0, _w - 1);
    final y = (n.dy * _h).floor().clamp(0, _h - 1);
    final i = (y * _w + x) * 4;
    if (px[i + 3] < 8) return null;
    return 0xFF000000 | (px[i] << 16) | (px[i + 1] << 8) | px[i + 2];
  }

  /// A finger is on the picture at [canvasPoint]: the colour there becomes THE
  /// colour to remove (dragging keeps updating it until the finger lifts).
  void pickFrom(EditorElement e, Offset canvasPoint) {
    pickCursor = canvasPoint;
    marker = canvasPoint;
    final c = colorAt(canvasToImageNorm(e, canvasPoint));
    if (c != null && c != color) {
      color = c;
      schedule();
    }
    _notify();
  }

  /// Finger lifted.
  void endPick() {
    pickCursor = null;
    _notify();
  }

  void setTolerance(double v) {
    tolerance = v.clamp(0.0, 100.0).toDouble();
    schedule();
    _notify();
  }

  /// Back to a clean state (Cancel and after Remove).
  void reset() {
    color = null;
    pickCursor = null;
    marker = null;
    tolerance = kDefaultTolerance;
    _gen++;
    _debounce?.cancel();
    computing = false;
    _setPreview(null);
    _notify();
  }

  // ---- preview ----

  void schedule() {
    _debounce?.cancel();
    _debounce = Timer(const Duration(milliseconds: 140), () => recompute());
  }

  void _setPreview(ui.Image? img, {bool disposeOld = true}) {
    final old = previewImage;
    previewImage = img;
    if (disposeOld && old != null && !identical(old, img)) old.dispose();
  }

  /// Recomputes the preview now. Resolves when the newest request finished.
  Future<void> recompute() async {
    _debounce?.cancel();
    final px = _px;
    final col = color;
    if (px == null || _closed) return;
    if (col == null) {
      _gen++;
      computing = false;
      _setPreview(null);
      _notify();
      return;
    }
    final gen = ++_gen;
    computing = true;
    _notify();
    final res = await compute(eraseColorPixels, <String, Object>{
      'px': px,
      'colors': <int>[col],
      'tol': tolerance,
    });
    if (_closed || gen != _gen) return;
    final img = await _decode(res, _w, _h);
    if (_closed || gen != _gen) {
      img.dispose();
      return;
    }
    _setPreview(img);
    computing = false;
    _notify();
  }

  /// Hands the preview picture over (Remove); the session no longer owns it.
  ui.Image? takePreview() {
    final img = previewImage;
    previewImage = null;
    return img;
  }

  static Future<ui.Image> _decode(Uint8List px, int w, int h) {
    final done = Completer<ui.Image>();
    ui.decodeImageFromPixels(px, w, h, ui.PixelFormat.rgba8888, done.complete);
    return done.future;
  }

  @override
  void dispose() {
    // Owners call ColorEraseSession.discard(id).
    if (_closed) return;
    _closed = true;
    _debounce?.cancel();
    _gen++;
    previewImage?.dispose();
    previewImage = null;
    _px = null;
    super.dispose();
  }
}
