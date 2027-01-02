import 'dart:ui';
import '../models/editor_element_model.dart';
import 'editor_host.dart';

/// A tool that takes over touch on the canvas while its option panel is open
/// (Eraser brush, Erase Color eyedropper, ...).
///
/// Features expose these through `EditorFeature.canvasTools`; the editor's
/// gesture layer asks `FeatureRegistry` for a tool matching the open panel, so
/// the editor never imports feature internals.
abstract class CanvasTool {
  const CanvasTool();

  /// Toolbar id whose panel this tool belongs to.
  String get toolId;

  /// null = the tool belongs to a layer's selection toolbar (Eraser, Erase
  /// Color). Otherwise the name of the bottom-navigation tab (`NavTab.name`,
  /// e.g. 'brush') whose tool panel [toolId] opens: the tool then works on the
  /// layer that is selected while that panel is open (Mask).
  String? get tabId => null;

  /// false = let the normal move / scale gestures run instead.
  bool isActive(EditorElement e) => true;

  /// true (default) = the tool only works while a layer is selected (Eraser,
  /// Mask ...). false = it also works with nothing selected and chooses or
  /// creates its own layer in [resolveTarget] (the drawing tools).
  bool get needsSelection => true;

  /// The layer the touch works on. Default: the selected layer. A tool may
  /// return another (or a newly created) layer; null = ignore this touch.
  EditorElement? resolveTarget(EditorHost host, EditorElement? selected) => selected;

  /// true = while this tool is active the whole canvas is temporarily locked:
  /// nothing can be selected, moved or resized, and the editor disables its
  /// other buttons. The lock lives only as long as the tool's panel is open,
  /// so nothing can stay locked after the tool ends.
  bool get locksCanvas => false;

  /// The tool gets the RAW pointer: [onStart] runs the moment a finger touches
  /// down (no touch-slop delay), [onUpdate] on every move of that same finger
  /// and [onEnd] when it lifts or is cancelled. [point] is in canvas (project)
  /// coordinates.
  void onStart(EditorHost host, EditorElement e, Offset point, double viewScale);
  void onUpdate(EditorHost host, EditorElement e, Offset point, double viewScale);
  void onEnd(EditorHost host, EditorElement e);

  /// Extra drawing on top of the canvas (brush cursor, ...). [scale] converts
  /// canvas coordinates to screen pixels.
  void paintOverlay(Canvas canvas, double scale) {}
}
