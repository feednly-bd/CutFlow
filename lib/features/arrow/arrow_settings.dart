import '../../core/models/editor_element_model.dart';
import 'arrow_kind.dart';

/// What the next arrow will look like (kept while the app runs). The colour is
/// the Brush > Color setting, so there is only one drawing colour in the app.
class ArrowSettings {
  ArrowSettings._();

  static ArrowKind kind = ArrowKind.straight;

  /// The arrow that is being set on the canvas (not a layer yet). It lives only
  /// until Apply (it then becomes a normal picture layer) or Close (thrown away).
  static EditorElement? draft;

  /// Line thickness in canvas pixels.
  static double thickness = 10;

  static const double minThickness = 2;
  static const double maxThickness = 60;

  static void setThickness(double v) => thickness = v.clamp(minThickness, maxThickness).toDouble();
}
