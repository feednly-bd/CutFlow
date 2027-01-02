import 'dart:ui' show Offset;
import '../../core/models/editor_element_model.dart';
import '../../core/utils/id_generator.dart';

/// The four drawing tools of the Brush tab. Each one has its OWN look and its
/// own settings (see `draw_render.dart` and `draw_settings.dart`):
///
/// | Tool | What it draws |
/// |---|---|
/// | [brush]  | soft, round, feathered edge |
/// | [pencil] | thin, crisp, hard-edged line |
/// | [marker] | flat, square-tipped, see-through ink that builds up where strokes cross |
/// | [eraser] | removes what was drawn (never touches photos, text or shapes) |
///
/// New values are only ever appended: the index is saved in project files.
enum DrawTool { brush, pencil, marker, eraser }

/// One finger stroke on a drawing layer. Points and [size] are in the LAYER's
/// own units (origin = layer centre), so a stroke follows the layer when it is
/// moved, scaled or rotated.
class DrawStroke {
  DrawStroke({
    required this.tool,
    required this.color,
    required this.size,
    required this.opacity,
    List<Offset>? pts,
  }) : pts = pts ?? [];

  final DrawTool tool;

  /// ARGB. Only the RGB part is used: transparency is the [opacity].
  final int color;

  /// Brush diameter (layer units).
  final double size;

  /// 0..1: strength of the stroke (for the Eraser: how much it removes).
  final double opacity;
  final List<Offset> pts;

  static double _r1(double v) => (v * 10).round() / 10;

  Map<String, dynamic> toJson() {
    final flat = <double>[];
    for (final p in pts) {
      flat
        ..add(_r1(p.dx))
        ..add(_r1(p.dy));
    }
    return {
      't': tool.index,
      'c': color,
      's': _r1(size),
      'o': (opacity * 100).round() / 100,
      'p': flat,
    };
  }

  factory DrawStroke.fromJson(Map<String, dynamic> j) {
    final ti = (j['t'] as num?)?.toInt() ?? 0;
    final flat = (j['p'] as List?) ?? const [];
    final pts = <Offset>[];
    for (var i = 0; i + 1 < flat.length; i += 2) {
      pts.add(Offset((flat[i] as num).toDouble(), (flat[i + 1] as num).toDouble()));
    }
    return DrawStroke(
      tool: DrawTool.values[ti.clamp(0, DrawTool.values.length - 1).toInt()],
      color: (j['c'] as num?)?.toInt() ?? 0xFF000000,
      size: ((j['s'] as num?)?.toDouble() ?? 10).clamp(0.1, 100000.0).toDouble(),
      opacity: ((j['o'] as num?)?.toDouble() ?? 1).clamp(0.0, 1.0).toDouble(),
      pts: pts,
    );
  }
}

/// Everything drawn on ONE drawing layer, stored inside
/// `EditorElement.ext['draw']`:
///
///     {'rev': '<changes on every edit>', 'strokes': [ {t, c, s, o, p}, ... ]}
///
/// Strokes are vectors (points + settings), so drawings are non-destructive:
/// Undo / Redo, Duplicate, auto-save, Save / Re-open and Export keep them
/// automatically, and old projects (no `draw` key) load unchanged.
class DrawData {
  DrawData._();

  /// Key inside `EditorElement.ext`.
  static const String key = 'draw';

  static Map<String, dynamic>? _raw(EditorElement e) {
    final m = e.ext[key];
    return m is Map<String, dynamic> ? m : null;
  }

  static Map<String, dynamic> _ensure(EditorElement e) {
    final m = _raw(e);
    if (m != null) return m;
    final n = <String, dynamic>{'rev': uid(), 'strokes': <dynamic>[]};
    e.ext[key] = n;
    return n;
  }

  /// Changes whenever the drawing changes (the render cache is keyed on it).
  static String rev(EditorElement e) => (_raw(e)?['rev'] as String?) ?? '';

  static int strokeCount(EditorElement e) {
    final s = _raw(e)?['strokes'];
    return s is List ? s.length : 0;
  }

  /// All strokes of [e] (parsed; use `DrawCache` when drawing every frame).
  static List<DrawStroke> strokes(EditorElement e) {
    final s = _raw(e)?['strokes'];
    if (s is! List) return const [];
    return [
      for (final x in s)
        if (x is Map) DrawStroke.fromJson(Map<String, dynamic>.from(x)),
    ];
  }

  /// Adds one finished stroke.
  static void append(EditorElement e, DrawStroke s) {
    final m = _ensure(e);
    var list = m['strokes'];
    if (list is! List) {
      list = <dynamic>[];
      m['strokes'] = list;
    }
    list.add(s.toJson());
    m['rev'] = uid();
  }

  /// Removes every stroke (Clear).
  static void clear(EditorElement e) {
    final m = _ensure(e);
    m['strokes'] = <dynamic>[];
    m['rev'] = uid();
  }
}
