import 'dart:math' as math;
import 'dart:ui';

/// One finger stroke of the Eraser. Coordinates are normalised to the WHOLE
/// source picture (0..1), so a stroke survives crop, resize, rotate and flip.
class EraseStroke {
  EraseStroke({required this.w, required this.aspect, required this.soft});

  /// Brush diameter as a fraction of the picture's DISPLAYED width.
  final double w;

  /// Displayed picture height / width when the stroke was drawn. A picture can
  /// be stretched (free resize), so the brush is circular in the displayed
  /// picture, not in the source pixels; this ratio lets the brush stay a true
  /// circle on screen when it is drawn / baked in source pixels.
  final double aspect;

  /// Edge softness 0..1.
  final double soft;
  final List<Offset> pts = [];
}

/// User-chosen brush settings (kept while the app runs).
class EraserSettings {
  EraserSettings._();

  /// Brush diameter in canvas pixels.
  static double size = 48;

  /// 0 = hard edge, 1 = very soft.
  static double softness = 0.25;
}

/// Strokes the user has drawn but that are not yet baked into the picture.
/// The renderer shows them live; `ImageController.flushErase` bakes them.
class EraserSession {
  final List<EraseStroke> pending = [];
  EraseStroke? live;
  Offset? cursor; // canvas coords
  double cursorR = 0; // canvas units
  bool baking = false;

  bool get isIdle => pending.isEmpty && live == null && cursor == null && !baking;
}

class EraserSessions {
  EraserSessions._();
  static final Map<String, EraserSession> _m = {};

  static EraserSession of(String id) => _m.putIfAbsent(id, EraserSession.new);
  static EraserSession? peek(String id) => _m[id];
  static Iterable<MapEntry<String, EraserSession>> get all => _m.entries;
  static void drop(String id) => _m.remove(id);

  /// Pending + live strokes for [id] (empty when nothing is being erased).
  static List<EraseStroke> strokesFor(String id) {
    final s = _m[id];
    if (s == null) return const [];
    final live = s.live;
    if (live == null) return s.pending;
    return [...s.pending, live];
  }

  static void cleanup(String id) {
    final s = _m[id];
    if (s != null && s.isIdle) _m.remove(id);
  }
}

/// How much of the brush radius a soft edge may use. The feather (a Gaussian
/// blur) is sized so that it has faded out completely at the brush rim, so
/// nothing is ever erased outside the brush circle shown on screen.
const double _kFeatherSigma = 0.1; // of the brush diameter, at softness 1
const double _kFeatherReach = 3; // a Gaussian is gone after 3 sigma

/// Paints [strokes] as transparent "holes". Must run inside a `saveLayer`
/// that already contains the picture; [full] is the rect the whole picture
/// occupies in the current coordinate space.
///
/// Every stroke is drawn in a space where the brush is a true circle and then
/// mapped onto [full]; the brush diameter (feather included) never exceeds the
/// cursor circle.
void paintEraseStrokes(Canvas c, List<EraseStroke> strokes, Rect full) {
  for (final s in strokes) {
    if (s.pts.isEmpty) continue;
    final a = s.aspect > 0 ? s.aspect : 1.0;
    final d = math.max(s.w, 1e-6); // brush diameter, unit = picture width
    final soft = s.soft.clamp(0.0, 1.0).toDouble();
    final sigma = d * _kFeatherSigma * soft;
    // Opaque core + feather ring together fit inside the diameter [d].
    final core = math.max(d - 2 * _kFeatherReach * sigma, d * 0.05);
    final paint = Paint()
      ..blendMode = BlendMode.clear
      ..isAntiAlias = true;
    if (sigma > 0) paint.maskFilter = MaskFilter.blur(BlurStyle.normal, sigma);
    // Brush space: x = n.dx, y = n.dy * a (both in units of the picture width).
    Offset map(Offset n) => Offset(n.dx, n.dy * a);

    c.save();
    c.translate(full.left, full.top);
    c.scale(full.width, full.height / a);
    final first = map(s.pts.first);
    if (s.pts.length == 1) {
      c.drawCircle(first, core / 2, paint);
    } else {
      paint
        ..style = PaintingStyle.stroke
        ..strokeCap = StrokeCap.round
        ..strokeJoin = StrokeJoin.round
        ..strokeWidth = core;
      final path = Path()..moveTo(first.dx, first.dy);
      for (var i = 1; i < s.pts.length; i++) {
        final o = map(s.pts[i]);
        path.lineTo(o.dx, o.dy);
      }
      c.drawPath(path, paint);
    }
    c.restore();
  }
}

/// Returns a copy of [img] (same pixel size) with [strokes] cut out.
Future<Image> bakeErase(Image img, List<EraseStroke> strokes) async {
  final w = img.width.toDouble(), h = img.height.toDouble();
  final area = Rect.fromLTWH(0, 0, w, h);
  final rec = PictureRecorder();
  final c = Canvas(rec, area);
  c.saveLayer(area, Paint());
  c.drawImage(img, Offset.zero, Paint());
  paintEraseStrokes(c, strokes, area);
  c.restore();
  final pic = rec.endRecording();
  final out = await pic.toImage(img.width, img.height);
  pic.dispose();
  return out;
}
