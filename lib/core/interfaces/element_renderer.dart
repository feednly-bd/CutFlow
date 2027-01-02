import 'dart:ui';
import '../models/editor_element_model.dart';

/// Paints one kind of element (image / text / shape) in local coordinates
/// (origin = element centre; translate/rotate/scale are applied by the caller).
abstract class ElementRenderer {
  const ElementRenderer();

  /// Unscaled size of the element, used for hit-testing and layers.
  Size measure(EditorElement e);

  void paint(Canvas canvas, EditorElement e, {required String assetsDir, required bool original});

  /// The box of what is actually visible, relative to the element's origin.
  /// Null = the box from [measure] around the centre. A drawing layer returns
  /// the area its strokes cover, so the selection and touch area fit the
  /// drawing and not the whole canvas.
  Rect? contentRect(EditorElement e) => null;

  // ----- Backing plate (text background) -----
  //
  // A layer that has a plate behind its content (a text background box) can
  // draw the plate and the content separately. The Shadow effect uses this so
  // the shadow of the content falls ON the plate (above it), never behind it.

  /// true when [e] has a plate behind its content.
  bool hasBacking(EditorElement e) => false;

  /// Draws only the plate (same position / bend as [paint]).
  void paintBacking(Canvas canvas, EditorElement e, {required String assetsDir}) {}

  /// Draws the shape of the plate in solid white (used to cut a shadow to it).
  void paintBackingMask(Canvas canvas, EditorElement e, {required String assetsDir}) {}

  /// Draws everything except the plate.
  void paintContent(Canvas canvas, EditorElement e, {required String assetsDir}) {}

  // ----- Object Transform Handles -----
  //
  // Every element type gets Select / Move / Rotate / proportional Resize for
  // free (they only use x, y, rotation, scale and [measure]). A type may also
  // allow FREE resize (width and height independently) by overriding the two
  // methods below; without it the side handles scale the object proportionally.

  /// true when dragging the handle at ([hx], [hy]) (-1 / 0 / 1 = left-top /
  /// middle / right-bottom) may change width and height independently.
  bool supportsFreeResize(EditorElement e, int hx, int hy) => false;

  /// Applies a free resize to [e]. Always compute from [start] (the element as
  /// it was when the drag began), never from [e], so repeated updates do not
  /// pile up. Only change size fields (w, h, fontSize ...), never x / y.
  void applyFreeResize(EditorElement e, EditorElement start, FreeResize r) {}
}

/// One free-resize step: how the dragged handle changed the object's box.
class FreeResize {
  const FreeResize({
    required this.hx,
    required this.hy,
    required this.sx,
    required this.sy,
    required this.localW,
    required this.localH,
  });

  /// Which edges the handle drags (see [ElementRenderer.supportsFreeResize]).
  final int hx, hy;

  /// New box size divided by the size at the start of the drag.
  final double sx, sy;

  /// New box size in the element's own (unscaled) units, including anything the
  /// box adds around the content (text background padding).
  final double localW, localH;
}

/// Lookup table from [ElementType] to its renderer. Feature modules register
/// themselves at start-up (see `FeatureRegistry`).
class ElementRendererRegistry {
  ElementRendererRegistry._();

  static final Map<ElementType, ElementRenderer> _renderers = {};

  static void register(ElementType type, ElementRenderer renderer) {
    _renderers[type] = renderer;
  }

  /// The renderer of [type], or null when none is registered.
  static ElementRenderer? maybeOf(ElementType type) => _renderers[type];

  static ElementRenderer of(ElementType type) {
    final r = _renderers[type];
    if (r == null) {
      throw StateError('No renderer registered for $type. Did you call FeatureRegistry.registerAll()?');
    }
    return r;
  }
}
