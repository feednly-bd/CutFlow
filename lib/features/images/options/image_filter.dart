import 'dart:ui' as ui;
import '../../../core/models/editor_element_model.dart';

/// Blur applied to an image layer (the blur slider lives in the filter panel).
/// Returns null when there is no blur.
ui.ImageFilter? blurImageFilter(EditorElement e) {
  if (e.blur <= 0) return null;
  return ui.ImageFilter.blur(sigmaX: e.blur, sigmaY: e.blur);
}
