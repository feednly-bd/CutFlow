import '../../core/interfaces/editor_host.dart';
import 'setup/shape_setup_session.dart';
import 'shape_model.dart';

/// Shape-specific operations. Apply (in the editor) turns the set-up shape into a
/// picture layer, see `layers/vector_to_image.dart`.
class ShapeController {
  ShapeController._();

  /// Setup screen for a shape that has not been added yet.
  static ShapeSetupSession beginSetup(EditorHost host, ShapeChoice s) =>
      ShapeSetupSession.forNew(host.project, s);
}
