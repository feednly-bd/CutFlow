import 'dart:convert';
import 'dart:math' as math;
import 'dart:ui' show Color, Offset;

enum GradientKind { linear, radial }

/// One colour stop. Colour (opaque RGB), position (0..1) and opacity (0..1)
/// are stored separately.
class GradientStop {
  GradientStop({required this.color, required this.pos, this.opacity = 1});

  /// Opaque `0xFFRRGGBB`.
  int color;
  double pos;
  double opacity;

  factory GradientStop.fromArgb(int argb, double pos) => GradientStop(
        color: 0xFF000000 | (argb & 0xFFFFFF),
        pos: pos,
        opacity: ((argb >> 24) & 0xFF) / 255.0,
      );

  /// Colour including opacity as ARGB int.
  int get argb {
    final a = (opacity.clamp(0.0, 1.0) * 255).round();
    return ((a << 24) | (color & 0xFFFFFF)) & 0xFFFFFFFF;
  }

  Color get flutterColor => Color(argb);

  GradientStop copy() => GradientStop(color: color, pos: pos, opacity: opacity);

  Map<String, dynamic> toJson() => {'color': color, 'pos': pos, 'opacity': opacity};

  factory GradientStop.fromJson(Map<String, dynamic> j) => GradientStop(
        color: 0xFF000000 | (((j['color'] as num?)?.toInt() ?? 0xFFFFFF) & 0xFFFFFF),
        pos: ((j['pos'] as num?)?.toDouble() ?? 0).clamp(0.0, 1.0).toDouble(),
        opacity: ((j['opacity'] as num?)?.toDouble() ?? 1).clamp(0.0, 1.0).toDouble(),
      );
}

/// A linear or radial gradient. [start] / [end] are normalised (0..1) inside
/// the bounds of the painted object, so the gradient scales with it.
///
/// Linear: start → end is the gradient line.
/// Radial: [start] is the centre, the distance to [end] is the radius.
class GradientSpec {
  GradientSpec({
    this.kind = GradientKind.linear,
    required this.stops,
    this.start = const Offset(0.5, 0),
    this.end = const Offset(0.5, 1),
  }) {
    sortStops();
  }

  GradientKind kind;
  List<GradientStop> stops;
  Offset start;
  Offset end;

  /// Evenly spaced stops from [colors] (ARGB ints).
  factory GradientSpec.fromColors(
    List<int> colors, {
    GradientKind kind = GradientKind.linear,
    Offset start = const Offset(0, 0.5),
    Offset end = const Offset(1, 0.5),
  }) {
    final n = colors.length;
    return GradientSpec(
      kind: kind,
      start: start,
      end: end,
      stops: [
        for (var i = 0; i < n; i++) GradientStop.fromArgb(colors[i], n == 1 ? 0 : i / (n - 1)),
      ],
    );
  }

  void sortStops() => stops.sort((a, b) => a.pos.compareTo(b.pos));

  GradientSpec copy() => GradientSpec(
        kind: kind,
        stops: [for (final s in stops) s.copy()],
        start: start,
        end: end,
      );

  /// Reverses the colour order (positions are mirrored, objects are kept).
  void reverse() {
    for (final s in stops) {
      s.pos = 1 - s.pos;
    }
    sortStops();
  }

  /// Interpolated ARGB colour at [t] (0..1).
  int colorAt(double t) {
    if (stops.isEmpty) return 0xFF000000;
    if (t <= stops.first.pos) return stops.first.argb;
    if (t >= stops.last.pos) return stops.last.argb;
    for (var i = 0; i < stops.length - 1; i++) {
      final a = stops[i], b = stops[i + 1];
      if (t >= a.pos && t <= b.pos) {
        final span = b.pos - a.pos;
        final k = span <= 0 ? 0.0 : (t - a.pos) / span;
        final c = Color.lerp(a.flutterColor, b.flutterColor, k)!;
        return c.toARGB32();
      }
    }
    return stops.last.argb;
  }

  double get angleDeg {
    final d = end - start;
    final a = math.atan2(d.dy, d.dx) * 180 / math.pi;
    return (a % 360 + 360) % 360;
  }

  bool sameAs(GradientSpec o) => jsonEncode(toJson()) == jsonEncode(o.toJson());

  Map<String, dynamic> toJson() => {
        'kind': kind.name,
        'sx': start.dx,
        'sy': start.dy,
        'ex': end.dx,
        'ey': end.dy,
        'stops': [for (final s in stops) s.toJson()],
      };

  factory GradientSpec.fromJson(Map<String, dynamic> j) {
    double d(String k, double def) => (j[k] as num?)?.toDouble() ?? def;
    final stops = ((j['stops'] as List?) ?? [])
        .map((e) => GradientStop.fromJson(e as Map<String, dynamic>))
        .toList();
    while (stops.length < 2) {
      stops.add(GradientStop(color: 0xFFFFFFFF, pos: stops.isEmpty ? 0 : 1));
    }
    return GradientSpec(
      kind: (j['kind'] as String?) == 'radial' ? GradientKind.radial : GradientKind.linear,
      stops: stops,
      start: Offset(d('sx', 0.5), d('sy', 0)),
      end: Offset(d('ex', 0.5), d('ey', 1)),
    );
  }
}
