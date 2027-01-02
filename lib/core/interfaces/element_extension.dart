import 'dart:ui';
import '../models/editor_element_model.dart';

/// A pluggable add-on that changes HOW an existing layer is drawn without the
/// renderer of that layer knowing about it (the Mask tool is one).
///
/// The extension keeps its own data in [EditorElement.ext] (saved with the
/// layer, so Undo / Redo, Duplicate, auto-save and Export keep it), and the
/// render pipeline (`render_service.dart`) asks `ElementExtensionRegistry`
/// instead of a concrete feature. Core therefore never imports a feature.
abstract class ElementExtension {
  const ElementExtension();

  /// Unique id (also the key this extension should use inside `ext`).
  String get id;

  /// Files (relative to the project's assets folder) that [e] needs from this
  /// extension. They are pre-loaded and kept in the image cache.
  Iterable<String> files(EditorElement e) => const [];

  /// Temporary visibility override while the extension is being edited, or
  /// null for "no opinion" (the layer's own `visible` flag decides).
  /// Never saved: the layer's real flag is not touched.
  bool? visibilityOverride(EditorElement e) => null;

  /// How far this extension draws OUTSIDE the layer's own box (shadow, 3D ...),
  /// in the layer's units. Layer thumbnails, Merge and the Mask use it so
  /// nothing is cut off.
  double margin(EditorElement e) => 0;

  /// Draws [e] (local coordinates: origin = element centre, translate / rotate
  /// / scale already applied). Call [paint] to draw the plain layer, any
  /// number of times. Return false to leave the layer completely untouched
  /// (then the registry draws it normally).
  bool paintElement(
    Canvas canvas,
    EditorElement e, {
    required String assetsDir,
    required bool original,
    required VoidCallback paint,
  }) =>
      false;
}

/// All registered [ElementExtension]s (feature modules register theirs at
/// start-up, see `FeatureRegistry`).
class ElementExtensionRegistry {
  ElementExtensionRegistry._();

  static final List<ElementExtension> _all = [];

  static void register(ElementExtension x) {
    _all.removeWhere((o) => o.id == x.id);
    _all.add(x);
  }

  /// Whether [e] is drawn right now: the layer's own flag unless an extension
  /// overrides it temporarily.
  static bool isVisible(EditorElement e) {
    for (final x in _all) {
      final v = x.visibilityOverride(e);
      if (v != null) return v;
    }
    return e.visible;
  }

  /// Extra room around [e] that its extensions need when drawing.
  static double marginFor(EditorElement e) {
    var m = 0.0;
    for (final x in _all) {
      m += x.margin(e);
    }
    return m;
  }

  /// Extra files [e] needs (relative to the assets folder).
  static Iterable<String> filesFor(EditorElement e) sync* {
    for (final x in _all) {
      yield* x.files(e);
    }
  }

  /// Draws [e] through every extension; [inner] draws the plain layer.
  static void paint(
    Canvas canvas,
    EditorElement e, {
    required String assetsDir,
    required bool original,
    required VoidCallback inner,
  }) {
    VoidCallback run = inner;
    for (final x in _all.reversed) {
      final next = run;
      run = () {
        final handled = x.paintElement(canvas, e, assetsDir: assetsDir, original: original, paint: next);
        if (!handled) next();
      };
    }
    run();
  }
}
