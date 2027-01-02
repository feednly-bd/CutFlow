import '../models/editor_element_model.dart';
import '../models/project_model.dart';
import '../utils/snap_guides.dart';

/// The small slice of the editor that feature modules may use.
///
/// Features depend on this interface instead of the concrete editor
/// controller, so they never import the Editor module.
abstract class EditorHost {
  Project get project;

  /// Folder holding the project's copied source images.
  String get assets;

  /// Call BEFORE mutating, so Undo returns to the state before the change.
  void checkpoint();

  /// Call AFTER mutating: repaints and schedules an auto-save.
  void changed();

  /// Show / hide the "original image" comparison.
  void setCompare(bool v);

  /// Adds a new layer on top and selects it.
  void add(EditorElement e);

  /// Closes the open option panel (e.g. after Apply / Cancel). Optional.
  void closePanel() {}

  /// Shows alignment & positioning guides on the canvas (e.g. while the
  /// Position panel moves a picture); pass [SnapGuides.none] to hide them.
  void showGuides(SnapGuides g) {}
}
