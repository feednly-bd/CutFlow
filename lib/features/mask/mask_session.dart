import 'dart:ui' show Offset;
import 'mask_brush.dart';

/// Strokes the user has drawn but that are not yet baked into the mask picture
/// (shown live; `MaskController.flush` bakes them).
class MaskSession {
  final List<MaskStroke> pending = [];
  MaskStroke? live;
  Offset? cursor; // canvas coords
  double cursorR = 0; // canvas units
  double cursorHardness = 0;
  bool baking = false;

  bool get isIdle => pending.isEmpty && live == null && cursor == null && !baking;
}

class MaskSessions {
  MaskSessions._();
  static final Map<String, MaskSession> _m = {};

  static MaskSession of(String id) => _m.putIfAbsent(id, MaskSession.new);
  static MaskSession? peek(String id) => _m[id];
  static Iterable<MapEntry<String, MaskSession>> get all => _m.entries;
  static void drop(String id) => _m.remove(id);

  /// Pending + live strokes of layer [id] (empty when nothing is being painted).
  static List<MaskStroke> strokesFor(String id) {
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

/// Temporary state of the Mask editing mode (never saved).
///
/// It exists only while the Mask panel is open. Closing the panel calls
/// [end], which forgets everything here, so the Lock / Visibility situation
/// of every layer is exactly what it was before the tool was opened: the
/// layers' real `visible` / `locked` flags are never changed by the tool.
class MaskEditState {
  MaskEditState._();

  /// true while the Mask panel is open.
  static bool open = false;

  /// Layers whose eye icon was toggled while editing (id -> shown).
  static final Map<String, bool> visibility = {};

  /// Layer shown as its Black / White mask (Mask Preview), or null.
  static String? previewId;

  /// true while the Size slider is being dragged: the canvas then shows the
  /// brush circle (at its real size) in the middle of the canvas.
  static bool sizePreview = false;

  /// Canvas coordinates of the middle of the canvas (centre of the preview).
  static Offset sizePreviewCenter = Offset.zero;

  static void begin() {
    open = true;
  }

  static void end() {
    open = false;
    visibility.clear();
    previewId = null;
    sizePreview = false;
  }
}
