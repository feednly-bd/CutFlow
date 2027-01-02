import 'dart:ui' as ui;
import '../models/gradient_model.dart';

/// Builds the Flutter shader for [g] inside [r] (the painted object's bounds).
ui.Shader gradientShader(GradientSpec g, ui.Rect r) {
  final st = g.stops.toList()..sort((a, b) => a.pos.compareTo(b.pos));
  final colors = [for (final s in st) s.flutterColor];
  final stops = [for (final s in st) s.pos.clamp(0.0, 1.0).toDouble()];
  ui.Offset p(ui.Offset n) => ui.Offset(r.left + n.dx * r.width, r.top + n.dy * r.height);
  final a = p(g.start), b = p(g.end);
  if (g.kind == GradientKind.radial) {
    final radius = (b - a).distance;
    return ui.Gradient.radial(a, radius < 1 ? 1 : radius, colors, stops);
  }
  if ((b - a).distance < 0.001) {
    return ui.Gradient.linear(a, a + const ui.Offset(1, 0), colors, stops);
  }
  return ui.Gradient.linear(a, b, colors, stops);
}

/// Fill paint: gradient when [g] is usable, otherwise the solid [argb].
ui.Paint fillPaint(int argb, GradientSpec? g, ui.Rect bounds) {
  final p = ui.Paint()..isAntiAlias = true;
  if (g != null && g.stops.length >= 2) {
    p.shader = gradientShader(g, bounds);
  } else {
    p.color = ui.Color(argb);
  }
  return p;
}
