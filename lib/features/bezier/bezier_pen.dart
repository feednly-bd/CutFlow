import 'dart:ui';
import '../../core/interfaces/canvas_tool.dart';
import '../../core/interfaces/editor_host.dart';
import '../../core/models/editor_element_model.dart';
import '../../core/utils/id_generator.dart';
import '../draw/draw_settings.dart';
import 'bezier_geometry.dart';
import 'bezier_paint.dart';
import 'bezier_path.dart';

/// The path being drawn with the pen. It is NOT in the project until Done,
/// so Close leaves nothing behind.
class BezierDraft {
  BezierDraft._();

  /// Anchors in project (canvas) coordinates.
  static final List<BezierNode> nodes = <BezierNode>[];
  static bool closed = false;

  static void clear() {
    nodes.clear();
    closed = false;
  }

  static BezierPath toPath() => BezierPath(nodes: [for (final n in nodes) n.copy()], closed: closed);

  /// The new layer for the draft, or null when there is not a line yet.
  static EditorElement? buildLayer() {
    if (nodes.length < 2) return null;
    final e = EditorElement(
      id: uid(),
      type: ElementType.bezier,
      name: 'Bezier',
      color: DrawSettings.color,
      strokeW: BezierSettings.thickness,
      w: 1,
      h: 1,
    );
    e.strokeColor = DrawSettings.color;
    e.strokeOp = 1;
    e.fill = 0xFFFFFFFF;
    e.fillOp = 0; // no fill until the user picks one
    // The draft is in canvas coordinates. With an identity transform fit()
    // turns it into the layer's own coordinates and centre.
    e.x = 0.0;
    e.y = 0.0;
    BezierGeometry.fit(e, toPath());
    return e;
  }
}

/// Elements > Bezier: the pen. Tap = corner anchor. Press and drag = smooth
/// anchor whose handles follow the finger. Tap the first anchor = close the
/// shape. Nothing is added to the project until Done (see BezierPenBody).
class BezierPenTool extends CanvasTool {
  BezierPenTool();

  /// The pen works on the draft, not on a layer; the gestures still need an element.
  static final EditorElement _placeholder = EditorElement(id: 'bezier-draft', type: ElementType.bezier);

  int _index = -1; // anchor placed by the running touch
  bool _dragged = false; // the touch has dragged out handles
  bool _closing = false; // the touch closes the shape
  Offset _down = Offset.zero;

  @override
  String get toolId => 'bezier';

  @override
  String? get tabId => 'elements';

  @override
  bool get needsSelection => false;

  @override
  bool isActive(EditorElement e) => true;

  @override
  EditorElement? resolveTarget(EditorHost host, EditorElement? selected) => _placeholder;

  @override
  void onStart(EditorHost host, EditorElement e, Offset point, double viewScale) {
    _dragged = false;
    _closing = false;
    _index = -1;
    _down = point;
    final vs = viewScale <= 0 ? 1.0 : viewScale;
    if (!BezierDraft.closed && BezierDraft.nodes.length >= 3 &&
        (point - BezierDraft.nodes.first.p).distance <= 14 / vs) {
      BezierDraft.closed = true;
      _closing = true;
      host.changed();
      return;
    }
    if (BezierDraft.closed) return; // a closed shape takes no more anchors (Undo anchor reopens it)
    BezierDraft.nodes.add(BezierNode(point));
    _index = BezierDraft.nodes.length - 1;
    host.changed();
  }

  @override
  void onUpdate(EditorHost host, EditorElement e, Offset point, double viewScale) {
    if (_index < 0 || _closing) return;
    final n = BezierDraft.nodes[_index];
    if (!_dragged) {
      final vs = viewScale <= 0 ? 1.0 : viewScale;
      if ((point - _down).distance < 4 / vs) return; // a tap, not a drag
      _dragged = true;
    }
    n.outH = point;
    n.inH = n.p * 2.0 - point; // mirrored: the curve is smooth through this anchor
    n.smooth = true;
    host.changed();
  }

  @override
  void onEnd(EditorHost host, EditorElement e) {
    _index = -1;
    _dragged = false;
    _closing = false;
  }

  @override
  void paintOverlay(Canvas canvas, double scale) {
    if (BezierDraft.nodes.isEmpty) return;
    paintPathOverlay(
      canvas,
      BezierDraft.toPath(),
      (p) => p * scale,
      selected: BezierDraft.nodes.length - 1,
    );
  }
}
