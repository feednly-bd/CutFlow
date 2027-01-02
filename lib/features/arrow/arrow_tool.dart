import 'dart:ui';
import '../../core/interfaces/canvas_tool.dart';
import '../../core/interfaces/editor_host.dart';
import '../../core/models/editor_element_model.dart';
import '../../core/utils/id_generator.dart';
import '../draw/draw_settings.dart';
import 'arrow_geometry.dart';
import 'arrow_kind.dart';
import 'arrow_paint.dart';
import 'arrow_settings.dart';

/// Finger drawing of arrows and shapes: while Elements > Arrow is open, dragging
/// on the canvas sets the chosen arrow / shape from where the finger went down
/// to where it is now. A new drag moves / redraws the same arrow.
///
/// The arrow is only a DRAFT ([ArrowSettings.draft], drawn as an overlay) until
/// the user taps Apply; then it becomes a normal picture layer (see
/// `layers/vector_to_image.dart`) with the same editing options as any picture.
///
/// The tool owns the whole canvas while the panel is open (nothing can be
/// selected, moved or resized by accident); closing the panel gives it back.
class ArrowCanvasTool extends CanvasTool {
  ArrowCanvasTool();

  EditorElement? _pending; // the arrow of the running drag
  bool _moved = false; // the finger moved enough to be a drag
  Offset _start = Offset.zero;

  @override
  String get toolId => 'arrow';

  @override
  String? get tabId => 'elements';

  // Works with nothing selected.
  @override
  bool get needsSelection => false;

  @override
  bool isActive(EditorElement e) => true;

  @override
  EditorElement? resolveTarget(EditorHost host, EditorElement? selected) {
    final existing = ArrowSettings.draft;
    if (existing != null) {
      _pending = existing;
      _moved = false;
      return existing;
    }
    final e = EditorElement(
      id: uid(),
      type: ElementType.arrow,
      name: 'Arrow',
      color: DrawSettings.color,
      strokeW: ArrowSettings.thickness,
      w: 1,
      h: 1,
    );
    ArrowData.setKind(e, ArrowSettings.kind);
    _pending = e;
    _moved = false;
    return e;
  }

  @override
  void onStart(EditorHost host, EditorElement e, Offset point, double viewScale) {
    _start = point;
  }

  @override
  void onUpdate(EditorHost host, EditorElement e, Offset point, double viewScale) {
    if (!identical(e, _pending)) return;
    if (!_moved) {
      // A tiny wobble of the finger is a tap, not an arrow.
      final slop = 6 / (viewScale <= 0 ? 1 : viewScale);
      if ((point - _start).distance < slop) return;
      _moved = true;
    }
    ArrowSettings.draft = e;
    ArrowGeometry.applyDrag(e, ArrowData.kindOf(e), _start, point);
    host.changed();
  }

  @override
  void onEnd(EditorHost host, EditorElement e) {
    if (_moved) host.changed();
    _pending = null;
    _moved = false;
  }

  /// The draft arrow, drawn above the canvas exactly like a layer would be.
  @override
  void paintOverlay(Canvas canvas, double scale) {
    final d = ArrowSettings.draft;
    if (d == null) return;
    canvas.save();
    canvas.scale(scale);
    canvas.translate(d.x, d.y);
    canvas.rotate(d.rotation);
    canvas.scale(d.scale);
    paintArrow(canvas, d);
    canvas.restore();
  }
}
