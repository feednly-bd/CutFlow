import 'dart:math' as math;
import 'dart:ui';
import '../../core/models/editor_element_model.dart';
import 'bezier_path.dart';

/// All the bezier maths in one place: curve evaluation, bounds, hit tests,
/// anchor edits, the layer transform and the re-centring of a layer.
/// Pure Dart (no widgets), so it is covered by `test/bezier_test.dart`.
class BezierGeometry {
  BezierGeometry._();

  static const int _samples = 24;

  static Offset _lerp(Offset a, Offset b, double t) => a + (b - a) * t;

  static Offset cubicAt(Offset a, Offset c1, Offset c2, Offset b, double t) {
    final u = 1 - t;
    final w0 = u * u * u, w1 = 3 * u * u * t, w2 = 3 * u * t * t, w3 = t * t * t;
    return Offset(
      w0 * a.dx + w1 * c1.dx + w2 * c2.dx + w3 * b.dx,
      w0 * a.dy + w1 * c1.dy + w2 * c2.dy + w3 * b.dy,
    );
  }

  /// The path as a Flutter `Path` in the path's own coordinates.
  static Path toPath(BezierPath bp) {
    final path = Path();
    final n = bp.nodes;
    if (n.isEmpty) return path;
    path.moveTo(n[0].p.dx, n[0].p.dy);
    for (var k = 0; k < bp.segmentCount; k++) {
      final (a, b) = bp.segment(k);
      path.cubicTo(a.outH.dx, a.outH.dy, b.inH.dx, b.inH.dy, b.p.dx, b.p.dy);
    }
    if (bp.closed && n.length >= 2) path.close();
    return path;
  }

  /// Points along the drawn curve (anchors and the curve between them).
  static List<Offset> sample(BezierPath bp) {
    final out = <Offset>[];
    if (bp.nodes.isEmpty) return out;
    out.add(bp.nodes.first.p);
    for (var k = 0; k < bp.segmentCount; k++) {
      final (a, b) = bp.segment(k);
      for (var i = 1; i <= _samples; i++) {
        out.add(cubicAt(a.p, a.outH, b.inH, b.p, i / _samples));
      }
    }
    return out;
  }

  /// Box of the drawn curve. Handles are not part of it.
  static Rect curveBounds(BezierPath bp) {
    final pts = sample(bp);
    if (pts.isEmpty) return Rect.zero;
    var minX = pts.first.dx, maxX = pts.first.dx;
    var minY = pts.first.dy, maxY = pts.first.dy;
    for (final p in pts) {
      minX = math.min(minX, p.dx);
      maxX = math.max(maxX, p.dx);
      minY = math.min(minY, p.dy);
      maxY = math.max(maxY, p.dy);
    }
    return Rect.fromLTRB(minX, minY, maxX, maxY);
  }

  /// The point of the curve closest to [local]; null when there is no piece.
  static ({int seg, double t, double dist})? nearest(BezierPath bp, Offset local) {
    ({int seg, double t, double dist})? best;
    for (var k = 0; k < bp.segmentCount; k++) {
      final (a, b) = bp.segment(k);
      for (var i = 0; i <= 48; i++) {
        final t = i / 48;
        final d = (cubicAt(a.p, a.outH, b.inH, b.p, t) - local).distance;
        if (best == null || d < best.dist) best = (seg: k, t: t, dist: d);
      }
    }
    return best;
  }

  /// Inserts an anchor on piece [k] at parameter [t], keeping the curve's
  /// shape exactly (de Casteljau split). Returns the new anchor's index.
  static int splitSegment(BezierPath bp, int k, double t) {
    final a = bp.nodes[k];
    final b = bp.nodes[(k + 1) % bp.nodes.length];
    final p01 = _lerp(a.p, a.outH, t);
    final p12 = _lerp(a.outH, b.inH, t);
    final p23 = _lerp(b.inH, b.p, t);
    final p012 = _lerp(p01, p12, t);
    final p123 = _lerp(p12, p23, t);
    final m = _lerp(p012, p123, t);
    a.outH = p01;
    b.inH = p23;
    bp.nodes.insert(k + 1, BezierNode(m, inH: p012, outH: p123, smooth: true));
    return k + 1;
  }

  static BezierNode? _neighbour(BezierPath bp, int i, int d) {
    final n = bp.nodes.length;
    final j = i + d;
    if (bp.closed) return bp.nodes[((j % n) + n) % n];
    if (j < 0 || j >= n) return null;
    return bp.nodes[j];
  }

  /// Makes anchor [i] smooth. Handles it already has are mirrored; an anchor
  /// without handles gets them along the direction of its neighbours.
  static void makeSmooth(BezierPath bp, int i) {
    final node = bp.nodes[i];
    node.smooth = true;
    if (node.hasOut && node.hasIn) return;
    if (node.hasOut) {
      node.inH = node.p * 2.0 - node.outH;
      return;
    }
    if (node.hasIn) {
      node.outH = node.p * 2.0 - node.inH;
      return;
    }
    final prev = _neighbour(bp, i, -1);
    final next = _neighbour(bp, i, 1);
    final from = prev?.p ?? node.p;
    final to = next?.p ?? node.p;
    final dir = to - from;
    final len = dir.distance;
    if (len < 1e-6) return;
    final u = dir / len;
    final outLen = next == null ? 0.0 : (next.p - node.p).distance / 3;
    final inLen = prev == null ? 0.0 : (node.p - prev.p).distance / 3;
    node.outH = node.p + u * outLen;
    node.inH = node.p - u * inLen;
  }

  /// Corner anchor: its handles move independently from now on.
  static void makeCorner(BezierPath bp, int i) => bp.nodes[i].smooth = false;

  /// Removes both handles of anchor [i] (the segments next to it become straight).
  static void retract(BezierPath bp, int i) {
    final n = bp.nodes[i];
    n.inH = n.p;
    n.outH = n.p;
    n.smooth = false;
  }

  /// Removes anchor [i]. Keeps at least two anchors; false when refused.
  static bool deleteNode(BezierPath bp, int i) {
    if (bp.nodes.length <= 2) return false;
    bp.nodes.removeAt(i);
    if (bp.nodes.length < 3) bp.closed = false;
    return true;
  }

  // ----- layer transform: local point <-> canvas point -----
  //
  // Renderers draw in local coordinates: translate to the centre, rotate,
  // scale, then flip. These two functions apply the same chain.

  static Offset _flip(EditorElement e, Offset p) =>
      Offset(e.flipH ? -p.dx : p.dx, e.flipV ? -p.dy : p.dy);

  static Offset toCanvas(EditorElement e, Offset local) {
    final q = _flip(e, local) * e.scale;
    final ca = math.cos(e.rotation), sa = math.sin(e.rotation);
    return Offset(e.x + q.dx * ca - q.dy * sa, e.y + q.dx * sa + q.dy * ca);
  }

  static Offset toLocal(EditorElement e, Offset canvas) {
    final d = canvas - Offset(e.x, e.y);
    final ca = math.cos(e.rotation), sa = math.sin(e.rotation);
    final sc = e.scale == 0 ? 1.0 : e.scale;
    final q = Offset(d.dx * ca + d.dy * sa, -d.dx * sa + d.dy * ca) / sc;
    return _flip(e, q);
  }

  /// Re-centres the path on its box and sizes the layer to it, keeping every
  /// anchor exactly where it is on the canvas. Then stores the path.
  /// Call after any edit that changes the shape.
  static void fit(EditorElement e, BezierPath bp) {
    if (bp.nodes.isEmpty) {
      BezierData.store(e, bp);
      return;
    }
    final r = curveBounds(bp);
    final c = r.center;
    if (c != Offset.zero) {
      for (final n in bp.nodes) {
        n.p -= c;
        n.inH -= c;
        n.outH -= c;
      }
      final shift = toCanvas(e, c) - toCanvas(e, Offset.zero);
      e.x += shift.dx;
      e.y += shift.dy;
    }
    final pad = math.max(0.0, e.strokeW);
    e.w = math.max(r.width + pad, 2.0);
    e.h = math.max(r.height + pad, 2.0);
    BezierData.store(e, bp);
  }
}
