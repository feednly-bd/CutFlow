import 'dart:ui';
import '../../core/models/editor_element_model.dart';

/// One anchor of a bezier path, with its two control handles.
///
/// Positions are in the layer's own coordinates: unscaled, unrotated, not
/// flipped, origin = the layer's centre (`EditorElement.x / y`).
class BezierNode {
  BezierNode(this.p, {Offset? inH, Offset? outH, this.smooth = false})
      : inH = inH ?? p,
        outH = outH ?? p;

  /// The anchor point.
  Offset p;

  /// Handle that shapes the curve coming INTO this anchor.
  Offset inH;

  /// Handle that shapes the curve going OUT of this anchor.
  Offset outH;

  /// true = smooth: the two handles stay on one line and have equal length.
  /// false = corner: each handle moves on its own.
  bool smooth;

  bool get hasIn => (inH - p).distance > _eps;
  bool get hasOut => (outH - p).distance > _eps;

  BezierNode copy() => BezierNode(p, inH: inH, outH: outH, smooth: smooth);

  static const double _eps = 1e-3;
}

/// A chain of anchors. Piece k of the path runs from anchor k to anchor k+1;
/// a closed path also has the piece from the last anchor back to the first.
class BezierPath {
  BezierPath({List<BezierNode>? nodes, this.closed = false}) : nodes = nodes ?? <BezierNode>[];

  List<BezierNode> nodes;
  bool closed;

  int get segmentCount {
    final n = nodes.length;
    if (n < 2) return 0;
    return closed ? n : n - 1;
  }

  /// Piece [k] as (from, to); wraps around for the closing piece.
  (BezierNode, BezierNode) segment(int k) => (nodes[k], nodes[(k + 1) % nodes.length]);

  BezierPath copy() => BezierPath(nodes: [for (final n in nodes) n.copy()], closed: closed);

  Map<String, dynamic> toJson() => {
        'closed': closed,
        'nodes': [
          for (final n in nodes)
            {
              'p': [n.p.dx, n.p.dy],
              'i': [n.inH.dx, n.inH.dy],
              'o': [n.outH.dx, n.outH.dy],
              's': n.smooth,
            },
        ],
      };

  factory BezierPath.fromJson(Map m) {
    Offset pt(Object? v, Offset fallback) {
      if (v is List && v.length >= 2 && v[0] is num && v[1] is num) {
        return Offset((v[0] as num).toDouble(), (v[1] as num).toDouble());
      }
      return fallback;
    }

    final list = <BezierNode>[];
    final raw = m['nodes'];
    if (raw is List) {
      for (final r in raw) {
        if (r is! Map) continue;
        final p = pt(r['p'], Offset.zero);
        list.add(BezierNode(p, inH: pt(r['i'], p), outH: pt(r['o'], p), smooth: r['s'] == true));
      }
    }
    return BezierPath(nodes: list, closed: m['closed'] == true);
  }
}

/// Storage of a bezier layer's path in `EditorElement.ext['bezier']`.
/// Always store the path again after changing it (`store`), because
/// `pathOf` returns a fresh copy.
class BezierData {
  BezierData._();

  static const String key = 'bezier';

  static BezierPath pathOf(EditorElement e) {
    final m = e.ext[key];
    return m is Map ? BezierPath.fromJson(m) : BezierPath();
  }

  static void store(EditorElement e, BezierPath path) => e.ext[key] = path.toJson();
}

/// Stroke width of the next bezier path the pen draws (canvas pixels).
class BezierSettings {
  BezierSettings._();

  static double thickness = 6;
  static const double minThickness = 1;
  static const double maxThickness = 60;

  static void setThickness(double v) => thickness = v.clamp(minThickness, maxThickness).toDouble();
}
