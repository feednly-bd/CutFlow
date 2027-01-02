import 'dart:collection';
import 'dart:math' as math;
import 'dart:ui' as ui;

/// A pre-rendered piece of a layer (the Outline of a picture, curved text ...).
class RasterEntry {
  RasterEntry(this.image, this.bounds, this.meta);

  /// The finished pixels.
  final ui.Image image;

  /// Where the pixels belong, in the layer's own units.
  final ui.Rect bounds;

  /// Anything the renderer wants to remember with the picture (e.g. the text height).
  final double meta;

  int get bytes => image.width * image.height * 4;
}

/// Small least-recently-used cache of pre-rendered layer parts.
///
/// The canvas repaints the WHOLE project on every frame (dragging, a slider, a zoom ...).
/// Parts that are expensive to draw but do not change while the layer only moves
/// (a picture's Outline = the picture drawn dozens of times, curved text = the text drawn in
/// 100+ strips) are drawn ONCE into an image; later frames only copy that image.
///
/// The [key] must contain EVERYTHING the drawing depends on, except position / rotation / scale
/// (those are applied by the canvas around it). A wrong key would show a stale picture.
class RasterCache {
  RasterCache._();

  static const int _maxEntries = 18;
  static const int _maxBytes = 96 * 1024 * 1024;
  static const int _maxSide = 3072;

  /// Only the live canvas uses cached pictures. Export / thumbnails (see `paintProject`) draw
  /// everything directly, so a saved picture keeps full vector sharpness at any size.
  static bool enabled = true;

  static final LinkedHashMap<String, RasterEntry> _map = LinkedHashMap();
  static int _bytes = 0;

  /// How many canvas pixels one unit of the current drawing covers (view zoom x layer scale),
  /// rounded UP to a quarter so a slow pinch does not re-render at every step.
  static double scaleOf(ui.Canvas c) {
    try {
      final m = c.getTransform();
      final s = math.sqrt(m[0] * m[0] + m[1] * m[1]);
      if (s.isNaN || s <= 0) return 1;
      return ((s * 4).ceil() / 4).clamp(0.25, 4.0).toDouble();
    } catch (_) {
      return 1;
    }
  }

  /// The cached image for [key] (rendered with [paint] on a miss), or null when it could not
  /// be made (the caller then draws the plain way).
  ///
  /// [paint] draws in the layer's own units; [boundsOf] gives the area that is kept (called only on a miss, BEFORE [paint]). It may return
  /// a number that is stored in [RasterEntry.meta].
  static RasterEntry? get(
    String key,
    ui.Rect Function() boundsOf,
    double scale,
    double Function(ui.Canvas canvas) paint,
  ) {
    if (!enabled) return null;
    final k = '$key|s$scale';
    final hit = _map.remove(k);
    if (hit != null) {
      _map[k] = hit; // most recently used goes last
      return hit;
    }
    // The bounds are only worked out on a miss (for text that needs a layout).
    final bounds = boundsOf();
    if (bounds.isEmpty || bounds.width.isNaN || bounds.height.isNaN) return null;
    final s = math.min(scale, _maxSide / math.max(bounds.width, bounds.height));
    final w = (bounds.width * s).ceil();
    final h = (bounds.height * s).ceil();
    if (w < 1 || h < 1) return null;
    try {
      final rec = ui.PictureRecorder();
      final cv = ui.Canvas(rec, ui.Rect.fromLTWH(0, 0, w.toDouble(), h.toDouble()));
      cv.scale(w / bounds.width, h / bounds.height);
      cv.translate(-bounds.left, -bounds.top);
      final meta = paint(cv);
      final pic = rec.endRecording();
      final img = pic.toImageSync(w, h);
      pic.dispose();
      final entry = RasterEntry(img, bounds, meta);
      _map[k] = entry;
      _bytes += entry.bytes;
      _trim();
      return entry;
    } catch (_) {
      return null; // e.g. no GPU in a unit test: draw directly instead
    }
  }

  static void _trim() {
    while (_map.length > _maxEntries || (_bytes > _maxBytes && _map.length > 1)) {
      final oldest = _map.keys.first;
      final e = _map.remove(oldest)!;
      _bytes -= e.bytes;
      e.image.dispose();
    }
  }

  /// Drops everything (e.g. when a project is closed).
  static void clear() {
    for (final e in _map.values) {
      e.image.dispose();
    }
    _map.clear();
    _bytes = 0;
  }
}
