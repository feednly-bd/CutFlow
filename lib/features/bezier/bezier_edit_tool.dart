import 'dart:ui';
import '../../core/interfaces/canvas_tool.dart';
import '../../core/interfaces/editor_host.dart';
import '../../core/models/editor_element_model.dart';
import 'bezier_geometry.dart';
import 'bezier_paint.dart';
import 'bezier_path.dart';

/// State shared by the open path panel and the edit tools: which bezier layer
/// is being edited, which anchor is selected, and whether the handles show.
class BezierEditState {
  BezierEditState._();

  static EditorHost? host;
  static String? targetId;
  static int anchor = -1;
  static bool showHandles = true;
  static bool panelOpen = false;
  static int _token = 0;

  /// Called when a path panel opens. Returns the token its close must pass,
  /// so a panel that is replaced cannot close the one that replaced it.
  static int open(EditorHost h, String id) {
    if (targetId != id) anchor = -1;
    host = h;
    targetId = id;
    panelOpen = true;
    return ++_token;
  }

  static void close(int token) {
    if (token != _token) return;
    panelOpen = false;
    anchor = -1;
  }

  static EditorElement? find(EditorHost h, String id) {
    for (final e in h.project.elements) {
      if (e.id == id) return e;
    }
    return null;
  }

  /// The layer being edited while its panel is open, or null.
  static EditorElement? target() {
    final h = host;
    final id = targetId;
    if (h == null || id == null || !panelOpen) return null;
    return find(h, id);
  }
}

enum _Grab { none, anchor, handle }

/// Canvas touch for a selected bezier layer while one of its path panels is open.
///
/// - Path Editing / Anchor Point / Control Handle all share the same gestures:
///   drag an anchor (its handles come along), drag a handle (a smooth anchor
///   mirrors it), tap an anchor to select it.
/// - Anchor Point also adds an anchor when you tap a line.
/// - One drag = one Undo step (checkpoint at the first real movement).
class BezierEditTool extends CanvasTool {
  BezierEditTool(this._mode, {this.paintsOverlay = false});

  /// 'path_editing' | 'anchor' | 'control_handle'
  final String _mode;

  /// Only one instance draws the overlay (they all share the same state).
  final bool paintsOverlay;

  _Grab _grab = _Grab.none;
  int _index = -1;
  bool _outHandle = true;
  bool _moved = false;
  Offset _downCanvas = Offset.zero;
  Offset _startLocal = Offset.zero;
  List<BezierNode> _orig = const <BezierNode>[];

  @override
  String get toolId => _mode;

  @override
  String? get tabId => null;

  @override
  bool isActive(EditorElement e) => e.type == ElementType.bezier;

  @override
  void onStart(EditorHost host, EditorElement e, Offset point, double viewScale) {
    _grab = _Grab.none;
    _index = -1;
    _moved = false;
    _downCanvas = point;
    _orig = const <BezierNode>[];
    final vs = viewScale <= 0 ? 1.0 : viewScale;
    final sc = e.scale <= 0 ? 1.0 : e.scale;
    final bp = BezierData.pathOf(e);
    final local = BezierGeometry.toLocal(e, point);
    final tol = 16 / vs / sc; // 16 screen pixels, in the layer's units
    final sel = BezierEditState.anchor;

    // 1. Handles of the selected anchor.
    if (BezierEditState.showHandles && sel >= 0 && sel < bp.nodes.length) {
      final n = bp.nodes[sel];
      if (n.hasOut && (local - n.outH).distance <= tol) {
        _grab = _Grab.handle;
        _index = sel;
        _outHandle = true;
      } else if (n.hasIn && (local - n.inH).distance <= tol) {
        _grab = _Grab.handle;
        _index = sel;
        _outHandle = false;
      }
    }

    // 2. The nearest anchor within reach.
    if (_grab == _Grab.none) {
      var best = double.infinity;
      for (var i = 0; i < bp.nodes.length; i++) {
        final d = (bp.nodes[i].p - local).distance;
        if (d <= tol && d < best) {
          best = d;
          _index = i;
        }
      }
      if (_index >= 0) {
        _grab = _Grab.anchor;
        BezierEditState.anchor = _index;
      }
    }

    // 3. Anchor Point mode: tapping a line adds an anchor there.
    if (_grab == _Grab.none && _mode == 'anchor') {
      final hit = BezierGeometry.nearest(bp, local);
      if (hit != null && hit.dist <= tol) {
        host.checkpoint();
        final at = BezierGeometry.splitSegment(bp, hit.seg, hit.t);
        BezierData.store(e, bp);
        BezierEditState.anchor = at;
        _grab = _Grab.anchor;
        _index = at;
        _moved = true; // the insertion is already its own Undo step
        _startLocal = bp.nodes[at].p;
        host.changed();
      }
    }

    if (_grab == _Grab.none) {
      BezierEditState.anchor = -1; // tapped empty space
      return;
    }
    if (!_moved) _startLocal = local;
    _orig = [for (final n in bp.nodes) n.copy()];
  }

  @override
  void onUpdate(EditorHost host, EditorElement e, Offset point, double viewScale) {
    if (_grab == _Grab.none) return;
    if (!_moved) {
      final vs = viewScale <= 0 ? 1.0 : viewScale;
      if ((point - _downCanvas).distance < 3 / vs) return; // not a drag yet
      _moved = true;
      host.checkpoint();
    }
    final bp = BezierData.pathOf(e);
    if (_index < 0 || _index >= bp.nodes.length || _index >= _orig.length) return;
    final local = BezierGeometry.toLocal(e, point);
    final n = bp.nodes[_index];
    final o = _orig[_index];
    if (_grab == _Grab.anchor) {
      final d = local - _startLocal;
      n.p = o.p + d;
      n.inH = o.inH + d;
      n.outH = o.outH + d;
    } else if (_outHandle) {
      n.outH = local;
      if (n.smooth) n.inH = n.p * 2.0 - local;
    } else {
      n.inH = local;
      if (n.smooth) n.outH = n.p * 2.0 - local;
    }
    BezierData.store(e, bp);
    host.changed();
  }

  @override
  void onEnd(EditorHost host, EditorElement e) {
    if (_moved) {
      // Re-centre the box on the new shape (anchors stay where they are).
      BezierGeometry.fit(e, BezierData.pathOf(e));
      host.changed();
    }
    _grab = _Grab.none;
    _index = -1;
    _moved = false;
    _orig = const <BezierNode>[];
  }

  @override
  void paintOverlay(Canvas canvas, double scale) {
    if (!paintsOverlay) return;
    final e = BezierEditState.target();
    if (e == null) return;
    final bp = BezierData.pathOf(e);
    if (bp.nodes.isEmpty) return;
    paintPathOverlay(
      canvas,
      bp,
      (p) => BezierGeometry.toCanvas(e, p) * scale,
      selected: BezierEditState.anchor,
      handles: BezierEditState.showHandles,
    );
  }
}

/// Panel buttons that change the path (each is one Undo step).
class BezierEditActions {
  BezierEditActions._();

  static void setSmooth(EditorHost host, EditorElement e, int i, bool smooth) {
    final bp = BezierData.pathOf(e);
    if (i < 0 || i >= bp.nodes.length) return;
    host.checkpoint();
    if (smooth) {
      BezierGeometry.makeSmooth(bp, i);
    } else {
      BezierGeometry.makeCorner(bp, i);
    }
    BezierGeometry.fit(e, bp);
    host.changed();
  }

  static void retract(EditorHost host, EditorElement e, int i) {
    final bp = BezierData.pathOf(e);
    if (i < 0 || i >= bp.nodes.length) return;
    host.checkpoint();
    BezierGeometry.retract(bp, i);
    BezierGeometry.fit(e, bp);
    host.changed();
  }

  static bool canDelete(EditorElement e) => BezierData.pathOf(e).nodes.length > 2;

  static void deleteAnchor(EditorHost host, EditorElement e, int i) {
    if (!canDelete(e)) return;
    final bp = BezierData.pathOf(e);
    if (i < 0 || i >= bp.nodes.length) return;
    host.checkpoint();
    BezierGeometry.deleteNode(bp, i);
    BezierEditState.anchor = -1;
    BezierGeometry.fit(e, bp);
    host.changed();
  }

  static void setClosed(EditorHost host, EditorElement e, bool closed) {
    final bp = BezierData.pathOf(e);
    if (bp.closed == closed) return;
    if (closed && bp.nodes.length < 3) return;
    host.checkpoint();
    bp.closed = closed;
    BezierGeometry.fit(e, bp);
    host.changed();
  }
}
