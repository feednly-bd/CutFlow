import 'dart:math' as math;
import 'dart:ui' show Offset, Rect;

/// Pure maths of the layer effects (no drawing, unit-tested in `test/fx_test.dart`).
///
/// 4x4 matrices are plain `List<double>` of 16 numbers, COLUMN-major, exactly
/// the layout `Canvas.transform` expects (index = column * 4 + row).

const double _deg = math.pi / 180;

List<double> identity4() => <double>[1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1];

/// a * b (b is applied first).
List<double> mmul(List<double> a, List<double> b) {
  final r = List<double>.filled(16, 0);
  for (var c = 0; c < 4; c++) {
    for (var row = 0; row < 4; row++) {
      var s = 0.0;
      for (var k = 0; k < 4; k++) {
        s += a[k * 4 + row] * b[c * 4 + k];
      }
      r[c * 4 + row] = s;
    }
  }
  return r;
}

List<double> translate4(double x, double y) {
  final m = identity4();
  m[12] = x;
  m[13] = y;
  return m;
}

List<double> rotX4(double a) {
  final c = math.cos(a), s = math.sin(a);
  return <double>[1, 0, 0, 0, 0, c, s, 0, 0, -s, c, 0, 0, 0, 0, 1];
}

List<double> rotY4(double a) {
  final c = math.cos(a), s = math.sin(a);
  return <double>[c, 0, -s, 0, 0, 1, 0, 0, s, 0, c, 0, 0, 0, 0, 1];
}

List<double> rotZ4(double a) {
  final c = math.cos(a), s = math.sin(a);
  return <double>[c, s, 0, 0, -s, c, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1];
}

/// Maps the 2-D point ([x], [y]) through [m] (including the perspective divide).
Offset apply4(List<double> m, double x, double y) {
  final w = m[3] * x + m[7] * y + m[15];
  final d = w == 0 ? 1e-9 : w;
  return Offset((m[0] * x + m[4] * y + m[12]) / d, (m[1] * x + m[5] * y + m[13]) / d);
}

/// Runs [m] around the point ([cx], [cy]) instead of the origin.
List<double> aboutPoint(List<double> m, double cx, double cy) =>
    mmul(translate4(cx, cy), mmul(m, translate4(-cx, -cy)));

/// 3D Rotate: turns the layer around X, Y and Z (degrees) seen through a
/// camera. [depth] 0..100 = strength of the perspective (0 = flat / isometric).
/// The perspective is scaled by the layer's size and capped so no corner can
/// ever cross the camera plane (w stays > 0).
List<double> rotate3dMatrix({
  required double rxDeg,
  required double ryDeg,
  required double rzDeg,
  required double depth,
  required double maxDim,
}) {
  final p = (depth.clamp(0.0, 100.0) / 100) * 1.0 / math.max(1.0, maxDim);
  final persp = identity4();
  persp[11] = p;
  var m = persp;
  m = mmul(m, rotX4(rxDeg * _deg));
  m = mmul(m, rotY4(ryDeg * _deg));
  m = mmul(m, rotZ4(rzDeg * _deg));
  return m;
}

/// Solves the 8x8 system [a] (augmented, 8 rows x 9 columns) by Gauss
/// elimination with partial pivoting. Returns null for a degenerate system.
List<double>? solve8(List<List<double>> a) {
  const n = 8;
  for (var col = 0; col < n; col++) {
    var piv = col;
    for (var r = col + 1; r < n; r++) {
      if (a[r][col].abs() > a[piv][col].abs()) piv = r;
    }
    if (a[piv][col].abs() < 1e-12) return null;
    final t = a[col];
    a[col] = a[piv];
    a[piv] = t;
    for (var r = 0; r < n; r++) {
      if (r == col) continue;
      final f = a[r][col] / a[col][col];
      if (f == 0) continue;
      for (var c = col; c <= n; c++) {
        a[r][c] -= f * a[col][c];
      }
    }
  }
  return [for (var i = 0; i < n; i++) a[i][n] / a[i][i]];
}

/// 4x4 matrix that moves the 4 points [src] onto the 4 points [dst]
/// (projective / "corner pin" transform). Null when the quad is degenerate.
List<double>? homography(List<Offset> src, List<Offset> dst) {
  final rows = <List<double>>[];
  for (var i = 0; i < 4; i++) {
    final x = src[i].dx, y = src[i].dy, u = dst[i].dx, v = dst[i].dy;
    rows.add([x, y, 1, 0, 0, 0, -u * x, -u * y, u]);
    rows.add([0, 0, 0, x, y, 1, -v * x, -v * y, v]);
  }
  final h = solve8(rows);
  if (h == null) return null;
  final m = identity4();
  m[0] = h[0];
  m[4] = h[1];
  m[12] = h[2];
  m[1] = h[3];
  m[5] = h[4];
  m[13] = h[5];
  m[3] = h[6];
  m[7] = h[7];
  m[15] = 1;
  return m;
}

/// Where the 4 corners (TL, TR, BR, BL) of [box] go for the Perspective sliders.
/// [h] / [v] -100..100 = keystone (one side smaller), [skewX] / [skewY]
/// -100..100 = lean up to 45 degrees, [zoom] = percent.
List<Offset> perspectiveCorners(
  Rect box, {
  double h = 0,
  double v = 0,
  double skewX = 0,
  double skewY = 0,
  double zoom = 100,
}) {
  final hw = box.width / 2, hh = box.height / 2;
  final sH = h.clamp(-100.0, 100.0) / 100 * 0.5;
  final sV = v.clamp(-100.0, 100.0) / 100 * 0.5;
  final leftS = 1 + sH, rightS = 1 - sH, topS = 1 + sV, bottomS = 1 - sV;
  final tx = math.tan(skewX.clamp(-100.0, 100.0) / 100 * 45 * _deg);
  final ty = math.tan(skewY.clamp(-100.0, 100.0) / 100 * 45 * _deg);
  final z = zoom.clamp(10.0, 400.0) / 100;
  final base = <Offset>[
    Offset(-hw * topS, -hh * leftS),
    Offset(hw * topS, -hh * rightS),
    Offset(hw * bottomS, hh * rightS),
    Offset(-hw * bottomS, hh * leftS),
  ];
  final c = box.center;
  return [
    for (final p in base) Offset(c.dx + (p.dx + p.dy * tx) * z, c.dy + (p.dy + p.dx * ty) * z),
  ];
}

/// The Perspective matrix for [box] (identity-like when every slider is 0).
List<double> perspectiveMatrix(
  Rect box, {
  double h = 0,
  double v = 0,
  double skewX = 0,
  double skewY = 0,
  double zoom = 100,
}) {
  final src = <Offset>[box.topLeft, box.topRight, box.bottomRight, box.bottomLeft];
  final dst = perspectiveCorners(box, h: h, v: v, skewX: skewX, skewY: skewY, zoom: zoom);
  return homography(src, dst) ?? identity4();
}

/// Unit vector for an angle in degrees, MATH convention (0 = right, 90 = up),
/// returned in screen coordinates (y points down).
Offset dirVector(double angleDeg) => Offset(math.cos(angleDeg * _deg), -math.sin(angleDeg * _deg));

/// Offset of a shadow whose LIGHT comes from [angleDeg] (same convention as
/// [dirVector]): the shadow falls on the opposite side, [dist] away.
Offset lightOffset(double angleDeg, double dist) {
  final d = dirVector(angleDeg);
  return Offset(-d.dx * dist, -d.dy * dist);
}

/// Copies used to "grow" a silhouette by [r] pixels (spread / choke): rings of
/// offsets, at most 3 rings x 16 directions so it stays cheap.
List<Offset> ringOffsets(double r) {
  if (r <= 0.5) return const [];
  final rings = math.min(3, math.max(1, (r / 6).ceil()));
  final out = <Offset>[];
  for (var k = 1; k <= rings; k++) {
    final rr = r * k / rings;
    final dirs = math.min(16, math.max(8, (2 * math.pi * rr / 4).ceil()));
    final phase = k.isOdd ? 0.0 : math.pi / dirs;
    for (var i = 0; i < dirs; i++) {
      final a = phase + 2 * math.pi * i / dirs;
      out.add(Offset(math.cos(a) * rr, math.sin(a) * rr));
    }
  }
  return out;
}

/// Number of stacked copies for an extrusion / long shadow of [length] pixels.
int extrudeSteps(double length, {int maxSteps = 100}) =>
    length <= 0 ? 0 : length.ceil().clamp(1, maxSteps).toInt();
